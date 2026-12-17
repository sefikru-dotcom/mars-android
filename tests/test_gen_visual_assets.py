#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Юнит-тесты scripts/gen-visual-assets.py — ассеты заставки и иконки.

Проверяется контракт, на который опирается клиент, а не «красивость» картинки:
  * mars_splash_planet.webp — квадрат в НАТИВНОМ разрешении кропа (никакого
    апскейла выше источника), RGBA, углы прозрачны, центр непрозрачен,
    ореол полупрозрачный, заметно крупнее логотипа шапки;
  * растровый фон окна (mars_bg) БОЛЬШЕ НЕ ГЕНЕРИРУЕТСЯ: окно залито цветом
    палитры, а живую сцену рисует шейдер (MarsSpaceBackgroundView); под сценой
    не должно возвращаться второго неподвижного Марса;
  * силуэты monochrome (themed icons) и ic_mars (шторка/виджеты) — белые
    (RGB 255) с альфой, взятые из альфа-канала рендера, без ручного кольца;
  * ассеты есть там, где используются (app-mobile и app-tv);
  * --write идемпотентен (повторные байты те же), --verify ловит подмену.

Часть тестов герметична: источник рисуется тут же (диск на обсидиане), потому
что assets-src/ лежит вне git. Тесты на уже сгенерированные файлы читают
ресурсы репозитория и в сети/источниках не нуждаются.

Запуск:  python3 tests/test_gen_visual_assets.py
"""

import hashlib
import importlib.util
import io
import os
import sys
import tempfile
import unittest
from pathlib import Path

from PIL import Image, ImageDraw

REPO = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SCRIPT = os.path.join(REPO, "scripts", "gen-visual-assets.py")

_spec = importlib.util.spec_from_file_location("gen_visual_assets", SCRIPT)
assert _spec is not None and _spec.loader is not None, "не нашёл %s" % SCRIPT
gen = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(gen)

MODULES = ("app-mobile", "app-tv")
NODPI = os.path.join("src", "main", "res", "drawable-nodpi")
SPLASH_PLANET = "mars_splash_planet.webp"
REMOVED_BG = "mars_bg.webp"


def asset_size(data):
    """Размер растра из байтов: PNG читаем по IHDR, остальное — через PIL."""
    if data[:8] == b"\x89PNG\r\n\x1a\n":
        return gen.ihdr_size(data)
    with Image.open(io.BytesIO(data)) as im:
        return im.size


def module_path(root, module, name):
    return os.path.join(root, module, NODPI, name)


def synthetic_src(dirpath, *, size=256, radius=90):
    """Источник-заглушка: яркий диск на обсидиане, как рендер планеты.

    Радиус 90 при кадре 256 держит кроп 2*1.22*r = 220px внутри источника —
    ровно та же геометрия, что у favicon-512.png (r=179, кроп 436 при 512).
    """
    img = Image.new("RGB", (size, size), (7, 8, 11))
    cx = cy = size // 2
    draw = ImageDraw.Draw(img)
    draw.ellipse(
        (cx - radius, cy - radius, cx + radius, cy + radius), fill=(181, 50, 28)
    )
    # Ореол снаружи лимба: без него альфа-рампа keyed_planet не проверится —
    # в реальном рендере вокруг диска есть затухающее свечение.
    for rr in range(radius + 1, int(radius * gen.HALO_SPAN) + 1):
        v = 30.0 * (1.0 - (rr - radius) / (radius * (gen.HALO_SPAN - 1.0)))
        v = max(v, 9.0)
        draw.ellipse((cx - rr, cy - rr, cx + rr, cy + rr),
                     outline=(int(v), int(v * 0.45), int(v * 0.30)))
    os.makedirs(dirpath, exist_ok=True)
    png = os.path.join(dirpath, gen.PLANET_SRC)
    img.save(png, format="PNG")
    return dirpath


def plan_item(plan, module, name):
    """Элемент плана по модулю и имени файла; падает, если его нет."""
    for item in plan:
        if item["module"] == module and item["path"].name == name:
            return item
    raise AssertionError("в плане нет %s/%s" % (module, name))


def file_hashes(root):
    out = {}
    for base, _dirs, files in os.walk(root):
        for f in files:
            p = os.path.join(base, f)
            with open(p, "rb") as fh:
                out[os.path.relpath(p, root)] = hashlib.sha256(fh.read()).hexdigest()
    return out


class TestSplashPlanHermetic(unittest.TestCase):
    """План генерации на синтетическом источнике: геометрия и байты."""

    @classmethod
    def setUpClass(cls):
        cls.tmp = tempfile.TemporaryDirectory()
        cls.src = synthetic_src(cls.tmp.name)
        cls.plan = gen.build_plan(Path(cls.src), Path(cls.tmp.name) / "repo")

    @classmethod
    def tearDownClass(cls):
        cls.tmp.cleanup()

    def test_splash_assets_where_they_are_used(self):
        """Растры шапки/заставки — только в app-mobile: в TV их никто не рисует.

        В TV нет SplashActivity и шапки с планетой, а shrinkResources срезал
        mars_planet до 0-байтовой заглушки — то есть файл был мёртвым.
        """
        for name in (SPLASH_PLANET, "mars_planet.webp"):
            self.assertEqual(plan_item(self.plan, "app-mobile", name)["module"],
                             "app-mobile")
            self.assertNotIn(os.path.join("app-tv", NODPI, name),
                             [os.path.relpath(i["path"], Path(self.src) / "repo")
                              for i in self.plan])

    def test_no_bitmap_window_background_in_plan(self):
        """Растрового фона окна в плане нет: окно — цвет, сцену рисует шейдер.

        Возврат mars_bg вернул бы на старте вторую, неподвижную планету под
        живым шейдером (дефект, ради которого фон убран).
        """
        names = [i["path"].name for i in self.plan]
        self.assertNotIn(REMOVED_BG, names, "mars_bg вернулся в план генерации")
        self.assertNotIn("mars_bg.jpg", names)
        self.assertFalse(any(n.startswith("mars_bg") for n in names),
                         "фон окна снова генерируется: %s" % names)

    def test_planet_is_native_crop_not_upscaled(self):
        """Планета заставки = 2*HALO_SPAN*r (нативный кроп), не больше источника."""
        with Image.open(os.path.join(self.src, gen.PLANET_SRC)) as src:
            r = gen.detect_geometry(src)[2]
            src_size = src.size
        item = plan_item(self.plan, "app-mobile", SPLASH_PLANET)
        w, h = asset_size(item["data"])
        self.assertEqual(w, h, "планета заставки обязана быть квадратной")
        self.assertEqual(w, 2 * round(gen.HALO_SPAN * r),
                         "размер должен быть нативным кропом, а не выдуманным числом")
        self.assertLessEqual(w, min(src_size), "апскейл выше источника запрещён")

    def test_planet_rgba_transparent_corners_opaque_center(self):
        """PNG с альфой: углы прозрачны, центр непрозрачен, ореол полупрозрачный."""
        item = plan_item(self.plan, "app-mobile", SPLASH_PLANET)
        with Image.open(io.BytesIO(item["data"])) as im:
            self.assertEqual(im.mode, "RGBA")
            w, h = im.size
            for xy in ((0, 0), (w - 1, 0), (0, h - 1), (w - 1, h - 1)):
                self.assertEqual(im.getpixel(xy)[3], 0, "угол %s не прозрачен" % (xy,))
            self.assertEqual(im.getpixel((w // 2, h // 2))[3], 255,
                             "центр планеты должен быть непрозрачным")
            alphas = im.getchannel("A").histogram()
        halo = sum(alphas[1:255])
        self.assertGreater(halo, 0, "нет полупрозрачного ореола вокруг лимба")
        self.assertGreater(alphas[0], 0, "нет прозрачной зоны вокруг лимба")

    def test_silhouettes_are_white_with_alpha_for_both_modules(self):
        """Silhouette-plan для monochrome и ic_mars: белый цвет, альфа-силуэт.

        Цвет — один белый (система перекрашивает monochrome под тему, шторка —
        под акцент), форма — из альфа-канала рендера: внутри лимба непрозрачно,
        по краям прозрачно. Никакого нарисованного «кольца».
        """
        for module in MODULES:
            mono = plan_item(self.plan, module, "ic_launcher_monochrome.png")
            with Image.open(io.BytesIO(mono["data"])) as im:
                self.assertEqual(im.mode, "RGBA")
                w, h = im.size
                self.assertEqual(w, h)
                rgba = im.load()
                for xy in ((0, 0), (w - 1, 0), (0, h - 1), (w - 1, h - 1)):
                    self.assertEqual(rgba[xy][3], 0, "угол %s не прозрачен" % (xy,))
                cx, cy = w // 2, h // 2
                self.assertEqual(rgba[cx, cy][3], 255, "центр monochrome не непрозрачен")
                self.assertEqual(rgba[cx, cy][:3], (255, 255, 255),
                                 "monochrome обязан быть белым силуэтом")
                # Ореол полупрозрачен по краю (альфа-рампа рендера), а не жёсткий круг.
                alphas = im.getchannel("A").histogram()
                self.assertGreater(sum(alphas[1:255]), 0, "у monochrome нет полупрозрачного края")

            icon = plan_item(self.plan, module, "ic_mars.png")
            with Image.open(io.BytesIO(icon["data"])) as im:
                self.assertEqual(im.mode, "RGBA")
                w, h = im.size
                self.assertEqual(w, h)
                rgba = im.load()
                self.assertEqual(rgba[w // 2, h // 2][3], 255, "центр ic_mars не непрозрачен")
                self.assertEqual(rgba[w // 2, h // 2][:3], (255, 255, 255),
                                 "ic_mars обязан быть белым силуэтом")
                self.assertEqual(rgba[0, 0][3], 0, "угол ic_mars обязан быть прозрачным")


class TestCommittedSplashAssets(unittest.TestCase):
    """Уже сгенерированные и закоммиченные ассеты в обоих модулях."""

    def test_files_exist_where_used(self):
        for name in ("mars_planet.webp", SPLASH_PLANET):
            p = module_path(REPO, "app-mobile", name)
            self.assertTrue(os.path.isfile(p), "нет файла %s" % p)
            self.assertFalse(os.path.isfile(module_path(REPO, "app-tv", name)),
                             "TV не рисует %s — файл там мёртвый" % name)
        self.assertTrue(os.path.isfile(os.path.join(
            REPO, "app-mobile/src/main/res/mipmap-xxxhdpi/ic_launcher_monochrome.png")))
        self.assertTrue(os.path.isfile(os.path.join(
            REPO, "app-mobile/src/main/res/drawable-xxxhdpi/ic_mars.png")))

    def test_planet_larger_than_header_logo(self):
        """Планета заставки заметно крупнее логотипа шапки (192px)."""
        with Image.open(module_path(REPO, "app-mobile", SPLASH_PLANET)) as splash:
            with Image.open(module_path(REPO, "app-mobile", "mars_planet.webp")) as logo:
                self.assertGreater(splash.size[0], logo.size[0] * 2)
                self.assertEqual(splash.size[0], splash.size[1])
                self.assertEqual(splash.mode, "RGBA")
                w, h = splash.size
                for xy in ((0, 0), (w - 1, 0), (0, h - 1), (w - 1, h - 1)):
                    self.assertEqual(splash.getpixel(xy)[3], 0, "угол %s не прозрачен" % (xy,))
                self.assertEqual(splash.getpixel((w // 2, h // 2))[3], 255)

    def test_no_bitmap_background_or_vector_icons_left(self):
        """Растровый фон окна и ручные векторные иконки удалены без остатка.

        - mars_bg.webp не лежит в drawable-nodpi;
        - mars_window_bg.xml отсутствует (окно AppTheme = @color/mars_background);
        - ic_mars.xml / ic_launcher_monochrome.xml не вернулись (их заменили
          сгенерированные PNG-силуэты той же планеты).
        """
        res = os.path.join(REPO, "app-mobile", "src", "main", "res")
        nodpi = os.path.join(res, "drawable-nodpi")
        self.assertNotIn(REMOVED_BG, os.listdir(nodpi),
                         "mars_bg.webp вернулся: окно снова несёт растровый Марс")
        self.assertFalse(os.path.exists(os.path.join(res, "drawable", "mars_window_bg.xml")),
                         "mars_window_bg.xml вернулся: окно снова тянет растровый кадр")
        for module in MODULES:
            base = os.path.join(REPO, module, "src", "main", "res")
            self.assertFalse(os.path.exists(os.path.join(base, "drawable", "ic_mars.xml")),
                             "%s: векторный ic_mars.xml вернулся мимо генератора" % module)
        self.assertFalse(os.path.exists(
            os.path.join(res, "drawable", "ic_launcher_monochrome.xml")),
            "векторный ic_launcher_monochrome.xml вернулся мимо генератора")

    def test_window_background_is_plain_obsidian_color(self):
        """AppTheme: windowBackground = @color/mars_background, без drawable-кадра."""
        styles = os.path.join(REPO, "app-mobile/src/main/res/values/styles.xml")
        with open(styles, encoding="utf-8") as fh:
            body = fh.read()
        app_block = body.split('<style name="AppTheme"')[1].split("</style>")[0]
        self.assertIn('<item name="android:windowBackground">@color/mars_background</item>',
                      app_block, "AppTheme.windowBackground обязан быть обсидианом палитры")
        self.assertNotIn("mars_window_bg", app_block)

    def test_nodpi_holds_only_webp(self):
        """В drawable-nodpi не осталось .jpg/.png: крупные растры уехали в WebP."""
        nodpi = os.path.join(REPO, "app-mobile", "src", "main", "res", "drawable-nodpi")
        for name in sorted(os.listdir(nodpi)):
            self.assertTrue(name.endswith(".webp"),
                            "не WebP в drawable-nodpi: %s" % name)

    def test_silhouettes_committed_white(self):
        """Закоммиченные monochrome/ic_mars — белые силуэты с прозрачными углами."""
        for rel in ("app-mobile/src/main/res/mipmap-xxxhdpi/ic_launcher_monochrome.png",
                    "app-mobile/src/main/res/drawable-xxxhdpi/ic_mars.png"):
            with Image.open(os.path.join(REPO, rel)) as im:
                self.assertEqual(im.mode, "RGBA", rel)
                w, h = im.size
                rgba = im.load()
                self.assertEqual(rgba[w // 2, h // 2][3], 255, "%s: центр не непрозрачен" % rel)
                self.assertEqual(rgba[w // 2, h // 2][:3], (255, 255, 255),
                                 "%s: цвет не белый" % rel)
                self.assertEqual(rgba[0, 0][3], 0, "%s: угол не прозрачен" % rel)


class TestWriteVerifyIdempotency(unittest.TestCase):
    """--write дважды даёт те же байты, --verify пересчитывает и ловит подмену."""

    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = os.path.join(self.tmp.name, "repo")
        self.src = synthetic_src(os.path.join(self.tmp.name, "assets"))

    def run_main(self, *args):
        argv = ["gen-visual-assets.py", "--src", self.src, "--root", self.root]
        argv.extend(args)
        return gen.main(argv)

    def test_write_is_idempotent(self):
        self.assertEqual(self.run_main("--write"), 0)
        first = file_hashes(self.root)
        self.assertIn(os.path.join("app-mobile", NODPI, SPLASH_PLANET), first)
        self.assertNotIn(os.path.join("app-mobile", NODPI, REMOVED_BG), first)
        self.assertEqual(self.run_main("--write"), 0)
        self.assertEqual(first, file_hashes(self.root), "повторный --write изменил байты")
        self.assertEqual(self.run_main("--verify"), 0)

    def test_verify_detects_tampered_splash_asset(self):
        self.assertEqual(self.run_main("--write"), 0)
        target = module_path(self.root, "app-mobile", SPLASH_PLANET)
        with open(target, "ab") as fh:
            fh.write(b"\x00")
        self.assertEqual(self.run_main("--verify"), 1, "--verify не заметил подмену")


if __name__ == "__main__":
    unittest.main(verbosity=2)
