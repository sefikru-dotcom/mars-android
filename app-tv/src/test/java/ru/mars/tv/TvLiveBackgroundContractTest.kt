package ru.mars.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Контракт живого фона ТВ: каждый экран обязан его подключать, и подключать правильно.
 *
 * Почему проверка по исходнику, а не по поведению: `MarsSpaceBackgroundView` — это
 * `GLSurfaceView`, его нет в JVM-тестах без эмулятора, а модуль app-tv сознательно живёт
 * без instrumentation. Проверяется ровно та проводка, где дефект невидим глазами кода:
 *
 * 1. **Каждый экран с `setContentView` зовёт [TvLiveBackground.attach].** Пропущенный
 *    экран — единственный экран, где фон останется статичным JPEG'ом, и заметить это
 *    можно только перейдя ИМЕННО в него. Такой дефект уже был у ТВ с плотностью стекла.
 * 2. **Фон снимается ДО обёртки.** Если `root.background` не обнулить, непрозрачный
 *    JPEG останется верхним слоем: шейдер нарисуется под ним и его никто не увидит.
 * 3. **Профиль — ТВ, а не телефонный по умолчанию.** Молчаливый дефолт PHONE на
 *    телевизоре — это полный бюджет пикселей на слабом чипе.
 */
class TvLiveBackgroundContractTest {

    private fun source(relative: String): String {
        var dir: File? = File(".").absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.isFile) return candidate.readText()
            val nested = File(dir, "app-tv/$relative")
            if (nested.isFile) return nested.readText()
            dir = dir.parentFile
        }
        throw AssertionError("Не найден исходник: $relative")
    }

    private fun codeOnly(raw: String): String =
        raw.replace(Regex("(?s)/\\*.*?\\*/"), " ")
            .replace(Regex("(?m)//.*$"), " ")

    /** Экраны, которые обязаны рисовать живой фон. */
    private val screens = mapOf(
        "DashboardActivity" to "app-tv/src/main/java/ru/mars/tv/DashboardActivity.kt",
        "TvChatActivity" to "app-tv/src/main/java/ru/mars/tv/TvChatActivity.kt",
        "TvMusicActivity" to "app-tv/src/main/java/ru/mars/tv/TvMusicActivity.kt",
        "TvProjectsActivity" to "app-tv/src/main/java/ru/mars/tv/projects/TvProjectsActivity.kt",
        "TvTodosActivity" to "app-tv/src/main/java/ru/mars/tv/todos/TvTodosActivity.kt",
        "TvCronActivity" to "app-tv/src/main/java/ru/mars/tv/cron/TvCronActivity.kt",
        "TvKanbanActivity" to "app-tv/src/main/java/ru/mars/tv/kanban/TvKanbanActivity.kt",
        "TvInsightsActivity" to "app-tv/src/main/java/ru/mars/tv/insights/TvInsightsActivity.kt",
        "TvSpacesActivity" to "app-tv/src/main/java/ru/mars/tv/spaces/TvSpacesActivity.kt",
        "TvProfilesActivity" to "app-tv/src/main/java/ru/mars/tv/profiles/TvProfilesActivity.kt",
        "TvMemoryActivity" to "app-tv/src/main/java/ru/mars/tv/memory/TvMemoryActivity.kt",
        "TvSkillsActivity" to "app-tv/src/main/java/ru/mars/tv/skills/TvSkillsActivity.kt",
        "PairingActivity" to "app-tv/src/main/java/ru/mars/tv/PairingActivity.kt",
        "TvSettingsActivity" to "app-tv/src/main/java/ru/mars/tv/TvSettingsActivity.kt",
    )

    @Test
    fun `every screen attaches the live background right after setContentView`() {
        val missing = mutableListOf<String>()
        screens.forEach { (name, path) ->
            val code = codeOnly(source(path))
            if (!code.contains("setContentView(")) return@forEach
            val attach = code.indexOf("TvLiveBackground.attach(this)")
            if (attach < 0) {
                missing += name
                return@forEach
            }
            // attach обязан идти ПОСЛЕ setContentView: до него корня ещё нет.
            val setContent = code.indexOf("setContentView(")
            assertTrue(
                "$name: attach вызван раньше setContentView — корня экрана ещё не существует",
                attach > setContent,
            )
        }
        assertTrue("экраны без живого фона (остался статичный JPEG): $missing", missing.isEmpty())
    }

    @Test
    fun `background is cleared before wrapping so the shader is visible`() {
        val code = codeOnly(source("app-tv/src/main/java/ru/mars/tv/TvLiveBackground.kt"))
        val clear = code.indexOf("root.background = null")
        val wrap = code.indexOf("MarsSpaceBackgroundView.wrap(")
        assertTrue("в TvLiveBackground нет сброса root.background — JPEG перекроет шейдер", clear >= 0)
        assertTrue("в TvLiveBackground нет вызова wrap", wrap >= 0)
        assertTrue("root.background сброшен ПОСЛЕ wrap: непрозрачный JPEG остался верхним слоем", clear < wrap)
    }

    @Test
    fun `TV requests the TV render profile, not the phone default`() {
        val code = codeOnly(source("app-tv/src/main/java/ru/mars/tv/TvLiveBackground.kt"))
        assertTrue(
            "ТВ обязан явно просить RenderProfile.TV: дефолт PHONE даёт полный бюджет пикселей " +
                "на слабом чипе телевизора",
            code.contains("RenderProfile.TV"),
        )
    }

    @Test
    fun `attach is idempotent`() {
        val code = codeOnly(source("app-tv/src/main/java/ru/mars/tv/TvLiveBackground.kt"))
        assertTrue(
            "attach обязан проверять, что экран уже обёрнут: второй GL-контекст на том же экране " +
                "греет панель и не даёт ничего",
            code.contains("isWrapped("),
        )
    }

    @Test
    fun `no TV screen keeps its own opaque background on the root`() {
        // bg_tv_root остаётся drawable-подложкой под шейдером и fallback-кадром, но
        // экраны НЕ должны продолжать класть его как android:background корня — там
        // фон теперь рисует GL-слой. Атрибут в layout означал бы, что одна из двух
        // систем фона выиграла гонку по-разному на разных экранах.
        val layoutDir = File(File(".").absoluteFile, "app-tv/src/main/res/layout").let {
            if (it.isDirectory) it else File(File(".").absoluteFile, "src/main/res/layout")
        }
        assertTrue("каталог layout не найден: ${layoutDir.path}", layoutDir.isDirectory)
        assertEquals(
            "экраны всё ещё ставят bg_tv_root как android:background — это перекрывает живой фон",
            0,
            layoutDir.listFiles().orEmpty()
                .filter { it.name.startsWith("activity_") }
                .count { it.readText().contains("android:background=\"@drawable/bg_tv_root\"") },
        )
    }
}
