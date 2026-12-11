package ru.mars.mobile

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Контракт единого ритма перехода мобильного клиента (волна 40).
 *
 * Почему проверка по исходнику, а не по поведению: `overridePendingTransition` — вызов в
 * оконный менеджер, его нет в JVM-тестах без эмулятора. Но дефект здесь не в вычислении, а
 * в ПРОВОДКЕ: забытый вызов не ломает ничего видимо — экран просто «щёлкает» на фоне
 * плавных соседей, и замечается это только когда человек переходит именно в него. Ровно та
 * же причина, по которой на ТВ заведён `TvTransitionsContractTest`.
 */
class ScreenTransitionsContractTest {

    private fun source(relative: String): String {
        var dir = File(".").absoluteFile
        while (true) {
            for (base in listOf(dir, File(dir, "app-mobile"))) {
                val f = File(base, relative)
                if (f.isFile) return f.readText()
            }
            dir = dir.parentFile ?: throw AssertionError("Не найден исходник: $relative")
        }
    }

    private val mobileSrc get() = "src/main/java/ru/mars/mobile"

    @Test
    fun `длительность перехода совпадает с политикой заставки`() {
        // Один ритм на клиент: если заставка гаснет 260 мс, а разделы переключаются 200 мс,
        // стык двух экранов читается как «дёрнулось дважды».
        assertEquals(SplashPolicy.FADE_OUT_MS, ScreenTransitions.DURATION_MS)
        assertTrue("переход обязан быть положительным", ScreenTransitions.DURATION_MS > 0)
    }

    @Test
    fun `анимации перехода это кроссфейд без сдвига и масштаба`() {
        listOf("mars_fade_in.xml", "mars_fade_out.xml").forEach { name ->
            val xml = source("src/main/res/anim/$name")
            assertTrue("$name: это должна быть alpha-анимация", xml.contains("<alpha"))
            assertFalse("$name: сдвиг запрещён", xml.contains("translate"))
            assertFalse("$name: масштаб запрещён", xml.contains("scale"))
            assertTrue(
                "$name: длительность обязана совпасть с ScreenTransitions.DURATION_MS",
                xml.contains("android:duration=\"${ScreenTransitions.DURATION_MS}\""),
            )
        }
    }

    @Test
    fun `reduce motion подавляет переход через общую политику`() {
        val code = source("$mobileSrc/ScreenTransitions.kt")
        assertTrue(
            "переход обязан уважать reduce motion через общий ru.mars.ui.ReducedMotion, " +
                "а не собственной копией условия",
            code.contains("ReducedMotion.isReducedMotion("),
        )
        assertTrue("при reduce motion переход не ставится", code.contains("if (isReducedMotion(activity)) return"))
    }

    @Test
    fun `нижний бар и хаб открывают экраны общим ритмом`() {
        // Точки старта — единственное место, где переход надо поставить: сами Activity
        // переписывать не нужно, `overridePendingTransition` действует на запуск.
        mapOf(
            "NavBarNavigation.kt" to "ScreenTransitions.start(activity, intentFor(activity, tab))",
            "HomeActivity.kt" to "ScreenTransitions.start(this@HomeActivity,",
            "MainActivity.kt" to "ScreenTransitions.start(this, outgoing)",
            "SplashActivity.kt" to "ScreenTransitions.applyFade(this)",
        ).forEach { (file, needle) ->
            assertTrue("$file: переход обязан идти общим ритмом ($needle)", source("$mobileSrc/$file").contains(needle))
        }
    }

    @Test
    fun `экраны разделов не держат собственной копии overridePendingTransition`() {
        // Второй способ поставить переход = второй ритм. Разрешён ровно один вызов —
        // внутри ScreenTransitions; всё остальное обязано идти через него.
        val offenders = File(File(".").absoluteFile, "app-mobile/$mobileSrc")
            .takeIf { it.isDirectory }
            ?.listFiles()
            ?.filter { it.extension == "kt" && it.name != "ScreenTransitions.kt" }
            ?.filter { it.readText().contains("overridePendingTransition(") }
            ?.map { it.name }
            .orEmpty()
        assertTrue("самодельные переходы мимо ScreenTransitions: $offenders", offenders.isEmpty())
    }
}
