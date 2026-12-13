package ru.mars.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Контракт новых возможностей экрана «Диагностика»: отправка отчёта в Марс,
 * чтение выбранного блока и живой опрос датчиков.
 *
 * Проверки идут по production-исходнику — тот же паттерн, что у
 * [VagShellContractTest]: удаление кнопки, потеря привязки к репозиторию или
 * отказ от снятия job ломают тест.
 */
class VagDiagnosticsFeaturesContractTest {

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
    fun `report is sent through the real repository not the stub`() {
        val text = activity()
        assertTrue(
            "экран обязан слать отчёт через VagReportRepository",
            text.contains("VagReportRepository()"),
        )
        assertTrue(
            "адрес сервера берётся из MarsApi.BASE_URL, а не из литерала",
            text.contains("MarsApi.BASE_URL"),
        )
        assertTrue(
            "credential читается из Keystore-хранилища",
            text.contains("AndroidKeyStoreCredentialStore"),
        )
        assertTrue(
            "отчёт отправляется методом reportRepository.sendReport",
            text.contains("reportRepository.sendReport("),
        )
    }

    @Test
    fun `failed send never claims success and keeps data`() {
        val text = activity()
        assertTrue(
            "сбой отправки обязан говорить «НЕ отправлен» и что данные остались",
            text.contains("Отчёт НЕ отправлен:") && text.contains("Данные остались в приложении"),
        )
    }

    @Test
    fun `module card is tappable to read that specific block`() {
        val text = activity()
        assertTrue(
            "тап по карточке блока обязан выбирать блок",
            text.contains("setOnClickListener { selectModule(module) }"),
        )
        assertTrue(
            "выбранный блок хранится в состоянии экрана",
            text.contains("selectedModule"),
        )
    }

    @Test
    fun `live measuring drives the real service and stops on exit`() {
        val text = activity()
        assertTrue(
            "опрос датчиков обязан идти через MeasuringService",
            text.contains("vag.measuringService.readGroups("),
        )
        assertTrue(
            "job опроса снимается при выходе с экрана",
            Regex("onDestroy\\(\\)[\\s\\S]{0,400}measureJob\\?\\.cancel\\(\\)").containsMatchIn(text),
        )
        assertTrue(
            "опрос обязан повторяться циклами, а не читаться один раз",
            text.contains("MEASURE_REFRESH_MS"),
        )
    }

    @Test
    fun `measuring requires a selected module and a ready adapter`() {
        val text = activity()
        assertTrue(
            "без выбранного блока опрос не стартует и объясняет почему",
            text.contains("Сначала выберите блок тапом по карточке"),
        )
        assertTrue(
            "без готового адаптера опрос не стартует",
            text.contains("Адаптер отключён — датчики не прочитать"),
        )
    }

    @Test
    fun `group values are rendered with the shared formatter`() {
        val text = activity()
        assertTrue(
            "строки датчиков форматируются MeasuringFormat, а не вручную",
            text.contains("MeasuringFormat.line("),
        )
    }

    @Test
    fun `report payload is chosen from real data`() {
        val text = activity()
        assertTrue(
            "ошибки имеют приоритет над сканом при отправке",
            text.contains("VagReportComposer.forFaults("),
        )
        assertTrue(
            "скан отправляется, когда ошибок нет",
            text.contains("VagReportComposer.forScan("),
        )
    }

    @Test
    fun `no hardcoded colors in the new screen code`() {
        val text = activity()
        assertEquals(
            "в VagActivity не должно быть hex-литералов цветов",
            0,
            Regex("0x[0-9a-fA-F]{6,8}").findAll(text).count(),
        )
        assertEquals(
            "в VagActivity не должно быть CSS-цветов",
            0,
            Regex("#[0-9a-fA-F]{3,8}").findAll(text).count(),
        )
    }
}
