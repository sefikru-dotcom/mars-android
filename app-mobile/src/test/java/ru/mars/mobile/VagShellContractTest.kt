package ru.mars.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Контракт оболочки экрана «Диагностика» (`VagActivity`).
 *
 * Instrumentation-слоя в проекте нет, поэтому свойства экрана закрепляются по
 * РЕАЛЬНОМУ production-исходнику — тот же паттерн, что у
 * [NavBarCoverageContractTest]: удаление вызова каркаса, бара, точки входа или
 * появление хардкодного цвета ломает тест.
 *
 * Почему цвета проверяются регэкспом: стиль Mars держится на токенах
 * [MarsTheme], и один литерал `#EF4444` в новом экране разъезжается с темой
 * при следующей правке палитры. Литералов в файле быть не должно вовсе.
 */
class VagShellContractTest {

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

    private fun activity(): String = source("src/main/java/ru/mars/mobile/VagActivity.kt")

    @Test
    fun `screen is built on the shared section shell`() {
        val text = activity()
        assertTrue(
            "VagActivity обязан строиться на общем каркасе разделов (SectionScaffold.create)",
            text.contains("SectionScaffold.create("),
        )
        assertTrue(
            "заголовок раздела обязан быть «Диагностика»",
            text.contains("\"Диагностика\""),
        )
        assertTrue(
            "обновление шапки обязано идти через recreate(), как на остальных экранах",
            text.contains("onRefresh = { recreate() }"),
        )
    }

    @Test
    fun `bottom bar is attached for the VAG section`() {
        val text = activity()
        assertTrue(
            "экран обязан передать нижний бар разделом VAG",
            text.contains("bottomBar = { root -> NavBarNavigation.attach(this, root, AppDestination.VAG) }"),
        )
        assertEquals(
            "экран обязан объявить ровно один раздел бара",
            1,
            Regex("NavBarNavigation\\.attach\\(this, root, AppDestination\\.(\\w+)\\)")
                .findAll(text).count(),
        )
    }

    @Test
    fun `entry point newIntent exists in the companion object`() {
        val text = activity()
        assertTrue(
            "AppNavIntents зовёт VagActivity.newIntent(context) — без companion-метода сборка падает",
            Regex("companion object\\s*\\{[\\s\\S]*?fun newIntent\\(context: Context\\): Intent")
                .containsMatchIn(text),
        )
        assertTrue(
            "newIntent обязан вести в саму VagActivity",
            text.contains("Intent(context, VagActivity::class.java)"),
        )
    }

    @Test
    fun `no hardcoded colors in the screen source`() {
        val text = activity()
        val hexLiterals = Regex("0x[0-9a-fA-F]{6,8}").findAll(text).map { it.value }.toList()
        val hashLiterals = Regex("#[0-9a-fA-F]{3,8}").findAll(text).map { it.value }.toList()
        assertEquals(
            "в VagActivity не должно быть hex-литералов цветов — только токены MarsTheme, найдено: $hexLiterals",
            0,
            hexLiterals.size,
        )
        assertEquals(
            "в VagActivity не должно быть CSS-подобных цветов (#RRGGBB) — только токены MarsTheme, найдено: $hashLiterals",
            0,
            hashLiterals.size,
        )
    }

    @Test
    fun `usb state drives the screen instead of a blind scan`() {
        val text = activity()
        assertTrue(
            "скан обязан проверять готовность порта через UsbManager.isReady()",
            text.contains("vag.usbManager.isReady()"),
        )
        assertTrue(
            "скан обязан отказываться работать без открытого порта — иначе 21 таймаут подряд",
            text.contains("Адаптер не подключён — сначала подключите кабель"),
        )
        assertTrue(
            "подключение адаптера идёт через API :core-vag, а не своим USB-потоком",
            text.contains("vag.usbManager.findAndConnect()"),
        )
        assertTrue(
            "подписки обязаны жить в repeatOnLifecycle(STARTED) — отписка автоматически",
            text.contains("repeatOnLifecycle(Lifecycle.State.STARTED)"),
        )
        assertTrue(
            "сборка графа :core-vag обязана жить на application context",
            text.contains("VagCore(applicationContext)"),
        )
    }

    @Test
    fun `empty scan never claims the car has no faults`() {
        val text = activity()
        assertTrue(
            "пустой скан обязан показывать честную плашку «до ЭБУ не достучались»",
            text.contains("До ЭБУ не достучались — это не значит, что ошибок нет"),
        )
        assertFalse(
            "пустой скан НЕ должен читаться как «ошибок нет»",
            text.contains("Ошибок не обнаружено\"") || text.contains("\"Ошибок нет\""),
        )
        assertTrue(
            "чтение ошибок обязано идти через готовый DtcService",
            text.contains("vag.dtcService.readFaults()"),
        )
    }

    @Test
    fun `bulky core-vag work is released on destroy`() {
        assertTrue(
            "VagActivity обязана освобождать USB-ресурсы и приёмники",
            activity().contains("vag.cleanup()"),
        )
    }
}
