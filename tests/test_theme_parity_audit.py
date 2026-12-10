#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
Юнит-тесты scripts/theme-parity-audit.py — чистый stdlib, БЕЗ android-sdk.

Фиксируют бан-листы дизайн-системы: хардкод-цвета, именованные цвета Android
(`Color.WHITE`/`Color.BLACK`), запрещённые глифы и декоративную позицию
разделителя `·`. Легальный инлайн-разделитель («42% · 84k/200k») не должен
считаться находкой — иначе гейт превращается в шум и его отключают.

Запуск:  python3 tests/test_theme_parity_audit.py
"""

import importlib.util
import os
import shutil
import tempfile
import unittest
from contextlib import redirect_stdout
from io import StringIO

REPO = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SCRIPT = os.path.join(REPO, "scripts", "theme-parity-audit.py")

_spec = importlib.util.spec_from_file_location("theme_parity_audit", SCRIPT)
assert _spec is not None and _spec.loader is not None, "не нашёл %s" % SCRIPT
tpa = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(tpa)


class GateTest(unittest.TestCase):
    def setUp(self):
        self.root = tempfile.mkdtemp(prefix="theme-parity-")

    def tearDown(self):
        shutil.rmtree(self.root, ignore_errors=True)

    def write(self, name, body):
        path = os.path.join(self.root, name)
        with open(path, "w", encoding="utf-8") as fh:
            fh.write(body)

    def run_gate(self):
        out = StringIO()
        with redirect_stdout(out):
            code = tpa.main(["theme-parity-audit.py", self.root])
        return code, out.getvalue()

    # --- цвета -------------------------------------------------------------

    def test_hex_hardcode_outside_palette_fails(self):
        self.write("Screen.kt", 'val c = 0xff10131b\n')
        code, out = self.run_gate()
        self.assertEqual(1, code)
        self.assertIn("[цвет]", out)

    def test_named_white_is_banned_outside_palette(self):
        self.write("Screen.kt", "view.setTextColor(Color.WHITE)\n")
        code, out = self.run_gate()
        self.assertEqual(1, code)
        self.assertIn("Color.WHITE", out)

    def test_palette_file_may_declare_colors(self):
        self.write("MarsTheme.kt", "const val TEXT_STRONG = 0xffffffff\nval m = Color.WHITE\n")
        code, out = self.run_gate()
        self.assertEqual(0, code, out)

    def test_transparent_is_not_a_hardcoded_shade(self):
        self.write("Screen.kt", "val bg = Color.TRANSPARENT\n")
        code, _ = self.run_gate()
        self.assertEqual(0, code)

    def test_platform_input_masks_are_not_colors(self):
        # InputType/IME — битовые маски, а не оттенки палитры. Гейт узнаёт их по имени
        # константы: иначе любая политика ввода (autocapitalize/multi-line) валит CI.
        self.write(
            "ComposerInputTypePolicy.kt",
            "const val TYPE_CLASS_TEXT = 0x00000001\n"
            "const val TYPE_TEXT_FLAG_CAP_SENTENCES = 0x00004000\n"
            "const val IME_ACTION_SEND = 0x00000004\n",
        )
        code, out = self.run_gate()
        self.assertEqual(0, code, out)

    def test_named_value_colour_next_to_a_mask_is_still_banned(self):
        # Соседняя строка с настоящим цветом не должна спасаться именем маски выше:
        # пропуск действует ПОСТРОЧНО, а не на весь файл.
        self.write(
            "Mixed.kt",
            "const val TYPE_MASK_CLASS = 0x0000000F\n"
            "val accent = 0xff5ad2a0\n",
        )
        code, out = self.run_gate()
        self.assertEqual(1, code)
        self.assertIn("0xff5ad2a0", out)

    # --- глифы -------------------------------------------------------------

    def test_bullet_glyph_is_banned(self):
        self.write("Screen.kt", 'ssb.append("•  ")\n')
        code, out = self.run_gate()
        self.assertEqual(1, code)
        self.assertIn("[глиф", out)

    def test_leading_separator_is_decoration(self):
        self.write("Screen.kt", 'btn.text = "· Авто"\n')
        code, out = self.run_gate()
        self.assertEqual(1, code)
        self.assertIn("[глиф-декорация]", out)

    def test_trailing_separator_is_decoration(self):
        self.write("Screen.kt", 'label.text = "Авто ·"\n')
        code, out = self.run_gate()
        self.assertEqual(1, code)
        self.assertIn("[глиф-декорация]", out)

    def test_inline_separator_stays_legal(self):
        self.write("Screen.kt", 'val s = "42% · 84k/200k"\nval d = " · поток остановлен"\n')
        code, out = self.run_gate()
        self.assertEqual(0, code, out)

    def test_pure_separator_literal_stays_legal(self):
        self.write("Screen.kt", 'val sep = " · "\nval j = list.joinToString("  ·  ")\n')
        code, out = self.run_gate()
        self.assertEqual(0, code, out)

    def test_comment_explaining_the_glyph_is_not_a_finding(self):
        self.write("Screen.kt", '// было: "· Авто" — потерянная иконка\nval x = 1\n')
        code, out = self.run_gate()
        self.assertEqual(0, code, out)


class PaletteParityTest(unittest.TestCase):
    """`--parity`: одноимённые токены двух палитр обязаны совпадать по hex.

    Дефект, который ловит гейт: в mobile и TV разъехались user_border
    (2A354D / 2B374E) и bot_border (1A2130 / 1B2230) — один и тот же пузырь
    чата на телефоне и на телевизоре имел разную рамку. Глазами это видно
    только на двух скриншотах рядом, поэтому проверка живёт в скрипте.
    """

    def setUp(self):
        self.root = tempfile.mkdtemp(prefix="palette-parity-")
        self.addCleanup(shutil.rmtree, self.root, True)

    def write_palette(self, module, body):
        path = os.path.join(self.root, module, "src", "main", "res", "values")
        os.makedirs(path, exist_ok=True)
        with open(os.path.join(path, "colors.xml"), "w", encoding="utf-8") as fh:
            fh.write("<resources>\n%s\n</resources>\n" % body)

    def run_parity(self):
        out = StringIO()
        with redirect_stdout(out):
            code = tpa.main(["theme-parity-audit.py", "--parity", self.root])
        return code, out.getvalue()

    def test_matching_tokens_pass(self):
        for module in ("app-mobile", "app-tv"):
            self.write_palette(module, '<color name="mars_accent">#EF4444</color>')
        code, out = self.run_parity()
        self.assertEqual(0, code, out)
        self.assertIn("Паритет", out)

    def test_diverged_hex_fails(self):
        self.write_palette("app-mobile", '<color name="mars_user_border">#2B374E</color>')
        self.write_palette("app-tv", '<color name="mars_user_border">#2A354D</color>')
        code, out = self.run_parity()
        self.assertEqual(1, code, out)
        self.assertIn("mars_user_border", out)

    def test_hex_case_is_not_a_divergence(self):
        self.write_palette("app-mobile", '<color name="mars_accent">#ef4444</color>')
        self.write_palette("app-tv", '<color name="mars_accent">#EF4444</color>')
        code, out = self.run_parity()
        self.assertEqual(0, code, out)

    def test_module_only_token_is_legal_but_reported(self):
        self.write_palette(
            "app-mobile",
            '<color name="mars_accent">#EF4444</color>\n'
            '<color name="mars_code_bg">#090B10</color>',
        )
        self.write_palette("app-tv", '<color name="mars_accent">#EF4444</color>')
        code, out = self.run_parity()
        self.assertEqual(0, code, out)
        self.assertIn("mars_code_bg", out)

    def test_missing_module_palette_is_an_error(self):
        self.write_palette("app-mobile", '<color name="mars_accent">#EF4444</color>')
        code, _ = self.run_parity()
        self.assertEqual(2, code)

    def test_repo_palettes_are_in_parity(self):
        """Реальный репозиторий: гейт обязан быть зелёным на текущем дереве."""
        out = StringIO()
        with redirect_stdout(out):
            code = tpa.main(["theme-parity-audit.py", "--parity", REPO])
        self.assertEqual(0, code, out.getvalue())


class DesignScaleGateTest(unittest.TestCase):
    """Шкалы дизайн-системы: дробные кегли и гарантия тач-цели.

    Дефект, который эти тесты закрепляют: в экранах жило 19 кеглей
    (11 / 11.5 / 12 / 12.5 / 13 …) — каждый по отдельности выглядит нормально,
    а вместе иерархия разъезжается между экранами.
    """

    def setUp(self):
        self.root = tempfile.mkdtemp(prefix="theme-scale-")
        os.makedirs(os.path.join(self.root, "java", "ru", "mars", "mobile"), exist_ok=True)

    def tearDown(self):
        shutil.rmtree(self.root, ignore_errors=True)

    def write(self, name, body):
        with open(os.path.join(self.root, name), "w", encoding="utf-8") as fh:
            fh.write(body)

    def write_theme(self, body):
        with open(
            os.path.join(self.root, "java", "ru", "mars", "mobile", "MarsTheme.kt"),
            "w",
            encoding="utf-8",
        ) as fh:
            fh.write(body)

    def run_gate(self):
        out = StringIO()
        with redirect_stdout(out):
            code = tpa.main(["theme-parity-audit.py", self.root])
        return code, out.getvalue()

    def test_fractional_text_size_fails(self):
        self.write("Screen.kt", "label.textSize = 12.5f\n")
        code, out = self.run_gate()
        self.assertEqual(1, code, out)
        self.assertIn("[кегль]", out)

    def test_whole_text_size_passes(self):
        self.write("Screen.kt", "label.textSize = 13f\n")
        code, out = self.run_gate()
        self.assertEqual(0, code, out)

    def test_scale_helpers_pass(self):
        self.write("Screen.kt", "label.textSize = MarsTheme.TEXT_LABEL_SP\n")
        code, out = self.run_gate()
        self.assertEqual(0, code, out)

    def test_icon_factory_must_expand_touch_target(self):
        # `sizeDp = 34` САМО ПО СЕБЕ не дефект: это визуальный размер иконки.
        # Дефект — фабрика без расширения зоны нажатия.
        self.write_theme(
            "object MarsTheme {\n"
            "    fun circleIconButton(): Unit = Unit\n"
            "}\n"
        )
        code, out = self.run_gate()
        self.assertEqual(1, code, out)
        self.assertIn("[тач-цель]", out)

    def test_icon_factory_with_expansion_passes(self):
        self.write_theme(
            "object MarsTheme {\n"
            "    fun circleIconButton() {\n"
            "        expandTouchTarget(this)\n"
            "    }\n"
            "}\n"
        )
        code, out = self.run_gate()
        self.assertEqual(0, code, out)

    def test_literal_radius_fails(self):
        # Радиус литералом ломается при смене высоты: «22» перестаёт быть
        # половиной после fontScale, и «пилюля» становится скруглённым углом.
        self.write("Chip.kt", "background = MarsTheme.button(ctx, bg, radiusDp = 22)\n")
        code, out = self.run_gate()
        self.assertEqual(1, code, out)
        self.assertIn("[радиус]", out)

    def test_scale_radius_passes(self):
        self.write("Chip.kt", "background = MarsTheme.button(ctx, bg, radiusDp = MarsTheme.RADIUS_PILL_DP)\n")
        code, out = self.run_gate()
        self.assertEqual(0, code, out)


if __name__ == "__main__":
    unittest.main(verbosity=2)
