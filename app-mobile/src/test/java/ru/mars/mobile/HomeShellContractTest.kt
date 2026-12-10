package ru.mars.mobile

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Контракт вёрстки хаба (`HomeActivity`).
 *
 * Тест читает production-исходник, потому что дефекты этого экрана — не в
 * расчётах, а в разметке: поля, которые «забыли применить», и высота плитки,
 * на которую не сослались. Unit-тест политики (`HomeHubPolicyTest`) такое
 * поймать не может по определению: данные были верные, вёрстка — нет.
 *
 * Каждая проверка соответствует факту, снятому с живого экрана:
 *  - поля 0 dp вместо 16 (uiautomator: «МАРС» x=0…353.9 при ширине 411 dp);
 *  - плитка с подписью выше соседки на 17 dp (87.2 против 70.1);
 *  - подпись обрывалась без многоточия вплотную к краю.
 */
class HomeShellContractTest {

    private val home by lazy { source("src/main/java/ru/mars/mobile/HomeActivity.kt") }

    private fun source(relative: String): String {
        var dir: File? = File(".").absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.isFile) return candidate.readText()
            val nested = File(dir, "app-mobile/$relative")
            if (nested.isFile) return nested.readText()
            dir = dir.parentFile
        }
        throw AssertionError("Не найден исходник: $relative")
    }

    @Test
    fun `поля экрана применяются сразу, а не только по insets`() {
        // Слушатель insets — единственный путь, который оставлял нулевые поля,
        // если система не присылала кадр до первого layout-прохода.
        assertTrue(
            "хаб обязан ставить padding до ожидания insets",
            home.contains("root.setPadding("),
        )
        assertTrue(
            "поля обязаны браться из шкалы, а не литералом",
            home.contains("MarsTheme.GUTTER_DP"),
        )
        assertTrue(
            "insets обязаны быть запрошены явно",
            home.contains("requestApplyInsets"),
        )
    }

    @Test
    fun `плитки сетки имеют фиксированную высоту`() {
        // Ряд «Чат / Локально» расходился на 17 dp из-за wrap_content.
        assertTrue(
            "высота плитки должна быть константой",
            home.contains("TILE_HEIGHT_DP"),
        )
        assertTrue(
            "layoutParams плитки обязан задавать высоту, а не wrap_content",
            home.contains("LinearLayout.LayoutParams(0, dp(TILE_HEIGHT_DP), 1f)"),
        )
        // Проверяем именно укладку плиток: wrap_content в шапке и карточке
        // «Сейчас» законен — там высота по контенту и есть правильное поведение.
        val grid = home.substringAfter("private fun renderSections()").substringBefore("private fun buildSectionTile")
        assertFalse(
            "wrap_content в ряд плиток снова сделает ряд косым",
            grid.contains("LayoutParams(0, -2, 1f)"),
        )
    }

    @Test
    fun `подписи плиток обрезаются многоточием`() {
        assertTrue(
            "подпись без ellipsize обрывается посреди слова",
            home.contains("TruncateAt.END"),
        )
    }

    @Test
    fun `кегли плитки берутся из шкалы`() {
        assertTrue(home.contains("MarsTheme.TEXT_LABEL_SP"))
        assertTrue(home.contains("MarsTheme.TEXT_CAPTION_SP"))
        // Дробные кегли — источник 19 размеров вместо шести.
        assertFalse("12.5f вне шкалы", home.contains("textSize = 12.5f"))
        assertFalse("10.5f вне шкалы", home.contains("textSize = 10.5f"))
    }

    @Test
    fun `шапка и сетка стоят на одном поле`() {
        // «МАРС» и «Разделы» упирались в край, пока карточки имели 16 dp.
        val gutterUses = Regex("MarsTheme\\.GUTTER_DP").findAll(home).count()
        assertTrue(
            "поле экрана должно применяться и к корню, и к insets-ветке (нашли $gutterUses)",
            gutterUses >= 2,
        )
    }

    @Test
    fun `кликабельные элементы имеют отклик на нажатие`() {
        // `card()` — обычный GradientDrawable без состояния нажатия. Плитка и
        // карточка «Сейчас» были кликабельны, но не подсвечивались: элемент
        // выглядел мёртвым. Отклик даёт только RippleDrawable.
        val clickableBlocks = home.split("isClickable = true").drop(1)
        assertTrue("в хабе должны быть кликабельные элементы", clickableBlocks.isNotEmpty())
        for (block in clickableBlocks) {
            val before = home.substring(0, home.indexOf(block)).takeLast(400)
            assertTrue(
                "кликабельный элемент обязан рисоваться clickableCard/button с ripple",
                before.contains("MarsTheme.clickableCard(") || before.contains("MarsTheme.button("),
            )
        }
    }
}
