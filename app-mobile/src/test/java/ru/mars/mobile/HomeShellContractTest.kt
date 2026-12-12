package ru.mars.mobile

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Контракт вёрстки главной (`HomeActivity`, волна 38 — «презентабельная главная»).
 *
 * Тест читает production-исходник, потому что дефекты этого экрана — не в
 * расчётах, а в разметке: поля, которые «забыли применить», и блоки, которые
 * должны стоять в итоговом порядке владельца.
 *
 * Проверяемый контракт:
 *  - поля экрана применяются сразу, а не только по insets;
 *  - сетка «Разделы» удалена целиком (нет ни заголовка, ни renderSections);
 *  - порядок блоков сверху вниз: Чат → Проекты → Музыка → Хост;
 *  - блоков «Сервер»/«Бэкапы» и карточки «Сейчас» на главной нет;
 *  - нижний бар ставится через единый [NavBarNavigation.attach].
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
        // Волна 39: поля контента переехали с корня на промежуточную колонку —
        // корень обязан остаться БЕЗ полей, иначе нижний бар становится на 32dp
        // уже экрана. Требование «поля ставятся сразу, а не только по insets»
        // сохранено и проверяется на блоке колонки: внутри `apply` вызова
        // `column.setPadding(...)` нет, есть `setPadding(...)`.
        val columnBlock = home.substringAfter("val column = LinearLayout(this).apply {")
            .substringBefore("ViewCompat.setOnApplyWindowInsetsListener")
        assertTrue(
            "колонка контента обязана ставить padding до ожидания insets",
            columnBlock.contains("setPadding("),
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
    fun `корень главной не отдаёт боковые поля — бар во всю ширину`() {
        val rootBlock = home.substringAfter("val root = LinearLayout(this).apply {")
            .substringBefore("}")
        assertFalse(
            "корень с боковыми полями делал нижний бар уже контента",
            rootBlock.contains("setPadding"),
        )
    }

    @Test
    fun `шапка и контент стоят на одном поле`() {
        val gutterUses = Regex("MarsTheme\\.GUTTER_DP").findAll(home).count()
        assertTrue(
            "поле экрана должно применяться и к корню, и к insets-ветке (нашли $gutterUses)",
            gutterUses >= 2,
        )
    }

    @Test
    fun `сетки разделов на главной нет`() {
        assertFalse("заголовок «Разделы» удалён вместе с сеткой", home.contains("\"Разделы\""))
        assertFalse("renderSections удалён", home.contains("renderSections"))
        assertFalse("плитки TILE_HEIGHT_DP удалены", home.contains("TILE_HEIGHT_DP"))
        assertFalse("AppSectionsPolicy не строит сетку на главной", home.contains("AppSectionsPolicy.sections"))
    }

    @Test
    fun `мусорные блоки убраны с главной`() {
        assertFalse("блока «Сервер» нет", home.contains("buildServerBlock"))
        assertFalse("блока «Бэкапы» нет", home.contains("buildBackupBlock"))
        // Именно ВЫЗОВЫ карточки «Сейчас»: KDoc объясняет, почему дубль удалён,
        // и упоминание класса в комментарии — не использование.
        assertFalse("карточки «Сейчас» нет (дубль блока «Чат»)", home.contains("HomeHubPolicy.decide"))
        assertFalse("HomeNowCard не рисуется", home.contains("HomeNowCard"))
        assertFalse("nowCardBox удалён", home.contains("nowCardBox"))
        assertFalse("statusLine удалён вместе с карточкой", home.contains("statusLine"))
    }

    @Test
    fun `порядок блоков сверху вниз Чат Проекты Музыка Хост`() {
        val render = home.substringAfter("private fun renderBlocks()")
        val chat = render.indexOf("HomeChatSection")
        val projects = render.indexOf("HomeProjectsSection")
        val music = render.indexOf("buildMusicBlock")
        val host = render.indexOf("buildVitalsBlock")
        assertTrue("все четыре блока должны рендериться", chat >= 0 && projects >= 0 && music >= 0 && host >= 0)
        assertTrue("Чат первым", chat < projects && chat < music && chat < host)
        assertTrue("Проекты вторым", projects < music && projects < host)
        assertTrue("Музыка третьей", music < host)
        assertTrue("Хост последним", host > chat && host > projects && host > music)
    }

    @Test
    fun `нижний бар ставится единым NavBarNavigation attach`() {
        assertTrue(home.contains("NavBarNavigation.attach("))
        assertTrue(home.contains("NavBarNavigation.Reselect.SCROLL_TOP"))
    }

    @Test
    fun `кегли экрана берутся из шкалы`() {
        assertTrue(home.contains("MarsTheme.TEXT_HEADLINE_SP"))
        assertFalse("12.5f вне шкалы", home.contains("textSize = 12.5f"))
        assertFalse("10.5f вне шкалы", home.contains("textSize = 10.5f"))
    }

    @Test
    fun `подписи с ограничением строк несут многоточие`() {
        // Правило проекта: isSingleLine без ellipsize обрывает слово посреди.
        listOf(
            "HomeChatSection.kt",
            "HomeProjectsSection.kt",
            "HomeStatusBlocks.kt",
            "HomeBlocksView.kt",
        ).forEach { file ->
            val src = source("src/main/java/ru/mars/mobile/$file")
            val singleLines = Regex("isSingleLine = true").findAll(src).count()
            val multiLines = Regex("maxLines = [0-9]+").findAll(src).count()
            val ellipses = Regex("TextUtils\\.TruncateAt\\.END").findAll(src).count()
            assertTrue("$file: подписи есть", singleLines + multiLines > 0)
            assertEquals("$file: на каждую подпись с ограничением строк — ellipsize", singleLines + multiLines, ellipses)
        }
    }
}
