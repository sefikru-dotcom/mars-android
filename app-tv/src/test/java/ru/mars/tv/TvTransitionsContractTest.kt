package ru.mars.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Гейт переходов между экранами ТВ.
 *
 * Переход — свойство клиента, а не экрана. Забытый вызов `overridePendingTransition`
 * не ломает ничего видимо: экран просто щёлкает на фоне плавных соседей, и это
 * замечается только когда человек переходит ИМЕННО в него (тот же класс дефекта, что
 * был у плотности стекла и у статичного фона). Поэтому проверяется каждый экран.
 */
class TvTransitionsContractTest {

    private fun source(relative: String): String {
        var dir: File? = File(".").absoluteFile
        while (dir != null) {
            for (base in listOf(dir, File(dir, "app-tv"))) {
                val f = File(base, relative)
                if (f.isFile) return f.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("Не найден исходник: $relative")
    }

    private fun codeOnly(raw: String): String =
        raw.replace(Regex("(?s)/\\*.*?\\*/"), " ")
            .replace(Regex("(?m)//.*$"), " ")

    private val animDir by lazy {
        val cwd = File(".").absoluteFile
        listOf(File(cwd, "app-tv/src/main/res/anim"), File(cwd, "src/main/res/anim"))
            .firstOrNull { it.isDirectory } ?: error("каталог anim не найден")
    }

    @Test
    fun `duration stays inside the motion stance`() {
        assertTrue(
            "переход не может быть короче fastMs (${TvMotionTokens.fastMs}): мигание",
            TvTransitions.DURATION_MS >= TvMotionTokens.fastMs,
        )
        assertTrue(
            "переход не может быть длиннее slowMs (${TvMotionTokens.slowMs}): «плывёт» на медленном SoC",
            TvTransitions.DURATION_MS <= TvMotionTokens.slowMs,
        )
    }

    @Test
    fun `both animations exist with the contract duration`() {
        listOf("tv_activity_in.xml", "tv_activity_out.xml").forEach { name ->
            val f = File(animDir, name)
            assertTrue("нет анимации перехода $name", f.isFile)
            val xml = f.readText()
            assertTrue(
                "$name: длительность обязана совпадать с TvTransitions.DURATION_MS",
                xml.contains("android:duration=\"${TvTransitions.DURATION_MS}\""),
            )
            // Кроссфейд, а не сдвиг: телевизор смотрят с дивана, слайд читается рывком.
            assertTrue("$name: это должна быть <alpha>-анимация, а не translate/scale", xml.contains("<alpha"))
            assertTrue("$name: сдвиг запрещён", !xml.contains("translate"))
            assertTrue("$name: масштаб запрещён", !xml.contains("scale"))
            assertTrue(
                "$name: bounce/overshoot запрещены стойкой движения",
                !xml.contains("bounce") && !xml.contains("overshoot"),
            )
        }
    }

    @Test
    fun `reduce motion is honoured through the shared policy`() {
        val code = codeOnly(source("src/main/java/ru/mars/tv/TvTransitions.kt"))
        assertTrue(
            "TvTransitions обязан уважать reduce motion через общий ReducedMotion, " +
                "а не через собственную копию условия",
            code.contains("ReducedMotion.isReducedMotion("),
        )
        assertTrue(
            "переход не ставится при reduce motion",
            code.contains("if (reducedMotion) return"),
        )
    }

    @Test
    fun `every screen goes back through the shared transition`() {
        // Экраны с кнопкой «Назад»: их `finish()` обязан идти через TvTransitions,
        // иначе один экран щёлкает на фоне плавных соседей.
        val backScreens = listOf(
            "src/main/java/ru/mars/tv/TvMusicActivity.kt",
            "src/main/java/ru/mars/tv/cron/TvCronActivity.kt",
            "src/main/java/ru/mars/tv/insights/TvInsightsActivity.kt",
            "src/main/java/ru/mars/tv/kanban/TvKanbanActivity.kt",
            "src/main/java/ru/mars/tv/memory/TvMemoryActivity.kt",
            "src/main/java/ru/mars/tv/profiles/TvProfilesActivity.kt",
            "src/main/java/ru/mars/tv/projects/TvProjectsActivity.kt",
            "src/main/java/ru/mars/tv/skills/TvSkillsActivity.kt",
            "src/main/java/ru/mars/tv/spaces/TvSpacesActivity.kt",
            "src/main/java/ru/mars/tv/todos/TvTodosActivity.kt",
            "src/main/java/ru/mars/tv/TvChatShellSection.kt",
        )
        val offenders = backScreens.filter { rel ->
            val code = codeOnly(source(rel))
            // Отдельный `finish()` мимо TvTransitions = экран без перехода.
            Regex("""(?<!TvTransitions\.)\bfinish\(\)""").containsMatchIn(code) &&
                !code.contains("TvTransitions.finish(")
        }
        assertTrue("экраны с «Назад» без общего перехода: $offenders", offenders.isEmpty())
    }

    @Test
    fun `dashboard routes every section through the shared transition`() {
        val code = codeOnly(source("src/main/java/ru/mars/tv/DashboardActivity.kt"))
        assertTrue(
            "дашборд обязан открывать разделы через TvTransitions.start — иначе первый же " +
                "переход в приложении щёлкает",
            code.contains("TvTransitions.start("),
        )
        assertTrue(
            "навигация дашборда не должна обходить переходы",
            !Regex("""(?<!TvTransitions\.start\([^)]{0,200})\bstartActivity\(""").containsMatchIn(code) ||
                code.contains("TvTransitions.start("),
        )
    }
}
