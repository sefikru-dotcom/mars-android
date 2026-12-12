package ru.mars.mobile

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Контракт брендового экрана запуска: системный сплэш и окно заставки обязаны
 * быть ЧИСТЫМ обсидианом, без подложки под иконкой и без растровой планеты.
 *
 * Зачем это закреплено тестом:
 * - `windowSplashScreenIconBackgroundColor` рисует под иконкой системного
 *   сплэша (API 31+) светлый круг/квадрат `#161B28` на фоне `#07080B`. На
 *   HyperOS это читается как «квадрат с планетой» перед запуском — ровно та
 *   жалоба, из-за которой контракт и появился. Подложка не нужна: иконка
 *   лежит на том же обсидиане, что и первый кадр 3D-сцены;
 * - `windowBackground` заставки держал РАСТРОВЫЙ кадр планеты
 *   (`splash_window_bg` → `mars_bg`). При этом контент заставки уже обёрнут в
 *   `MarsSpaceBackgroundView` (живой GPU-шейдер). До первого кадра GL
 *   пользователь видел растровую планету, после — 3D-сцену с ВТОРОЙ планетой
 *   на том же месте: два разных Марса подряд. Фон окна обязан быть цветом.
 *
 * Проверка читает исходники ресурсов: Android-ресурсы в JVM-тесте не
 * разворачиваются, а именно текст `values/styles.xml`, `values-v31/styles.xml`
 * и `values-v33/styles.xml` и есть носитель контракта.
 */
class SplashBrandContractTest {

    private fun source(relative: String): String {
        val file = File(relative)
        assertTrue("не найден исходник ресурса: $relative", file.isFile)
        return file.readText()
    }

    /** Конфигурации темы заставки: базовая, API 31+ и API 33+. */
    private val splashThemes: Map<String, String> by lazy {
        mapOf(
            "values" to source("src/main/res/values/styles.xml"),
            "values-v31" to source("src/main/res/values-v31/styles.xml"),
            "values-v33" to source("src/main/res/values-v33/styles.xml"),
        )
    }

    @Test
    fun `системный сплэш не рисует подложку под иконкой`() {
        // Дефект: светлый квадрат/круг #161B28 вокруг планеты на старте.
        splashThemes.forEach { (config, text) ->
            assertFalse(
                "$config: windowSplashScreenIconBackgroundColor вернёт квадрат под иконкой",
                text.contains("windowSplashScreenIconBackgroundColor")
            )
        }
    }

    @Test
    fun `фон окна заставки не содержит растровой планеты`() {
        // Дефект: под 3D-сценой лежит второй, растровый Марс из splash_window_bg.
        splashThemes.forEach { (config, text) ->
            val splashBlock = text.substringAfter("<style name=\"SplashTheme\"")
                .substringBefore("</style>")
            assertTrue("$config: тема SplashTheme не найдена", splashBlock.isNotEmpty())
            val windowBackground = splashBlock
                .substringAfter("<item name=\"android:windowBackground\">", "")
                .substringBefore("</item>")
            assertTrue(
                "$config: у SplashTheme нет windowBackground — окно мигнёт дефолтом",
                windowBackground.isNotEmpty()
            )
            assertFalse(
                "$config: windowBackground=$windowBackground тянет растровый кадр; ожидается цвет",
                windowBackground.contains("splash_window_bg")
            )
            assertTrue(
                "$config: windowBackground=$windowBackground обязан быть обсидианом палитры",
                windowBackground.contains("@color/mars_background")
            )
        }
    }

    @Test
    fun `фон системного сплэша остаётся обсидианом палитры`() {
        // Дефект: сплэш с другим фоном даёт шов на стыке с первым кадром 3D-сцены.
        listOf("values-v31", "values-v33").forEach { config ->
            val text = splashThemes.getValue(config)
            assertTrue(
                "$config: windowSplashScreenBackground обязан ссылаться на @color/mars_background",
                text.contains(
                    "<item name=\"android:windowSplashScreenBackground\">@color/mars_background</item>"
                )
            )
        }
    }

    @Test
    fun `токен подложки сплэша удалён из палитры`() {
        // Мёртвый токен в палитре рано или поздно вернут обратно в тему.
        val colors = source("src/main/res/values/colors.xml")
        assertFalse(
            "mars_splash_icon_bg остался в палитре — удали токен вместе с подложкой",
            colors.contains("mars_splash_icon_bg")
        )
    }
}
