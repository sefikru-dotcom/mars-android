package ru.mars.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mars.vag.model.ControlModule
import ru.mars.vag.model.DtcRecord
import ru.mars.vag.model.MeasuringBlock
import ru.mars.vag.model.MeasuringValue

/**
 * Контракт сборки отчётов диагностики для сервера Марса.
 *
 * Главное, что здесь закреплено: пустой результат не выдаётся за «ошибок нет»,
 * а причина сбоя (непрочитанный блок, мёртвый кабель) сохраняется в тексте —
 * иначе отчёт на сервере врёт так же, как врал бы экран.
 */
class VagReportComposerTest {

    private val module = ControlModule(
        address = 0x01,
        name = "Двигатель",
        identification = "1J0 906 018 C",
        partNumber = "06A906018",
    )

    private fun dtc(code: String = "00515", active: Boolean = true) = DtcRecord(
        code = 0x515,
        vagCode = code,
        obdCode = "P1340",
        status = 1,
        description = "Датчик распредвала",
        isActive = active,
        isSporadic = false,
    )

    @Test
    fun `empty scan never reads as no faults`() {
        val payload = VagReportComposer.forScan(
            platformName = "Golf 4 / Bora",
            carInfo = "Golf 4 1.8",
            modules = emptyList(),
            klineMethod = null,
            scanError = null,
            appVersion = "1.15.0",
            deviceModel = "POCO F5",
            generatedAt = "2026-12-13 19:00:00",
        )

        assertEquals("scan", payload.kind)
        assertTrue(payload.report.contains("До ЭБУ не достучались"))
        assertTrue(payload.report.contains("это НЕ значит, что ошибок нет"))
        assertFalse(payload.report.contains("Ошибок нет в памяти"))
        assertTrue(payload.modules.isEmpty())
    }

    @Test
    fun `scan report lists modules and carries server fields`() {
        val payload = VagReportComposer.forScan(
            platformName = "Golf 4 / Bora",
            carInfo = "Golf 4 1.8 AGN",
            modules = listOf(module),
            klineMethod = "BREAK",
            scanError = null,
            appVersion = "1.15.0",
            deviceModel = "POCO F5",
            generatedAt = "2026-12-13 19:00:00",
        )

        assertTrue(payload.report.contains("Найдено блоков: 1"))
        assertTrue(payload.report.contains("0x01 — Двигатель"))
        assertEquals("BREAK", payload.klineMethod)
        assertEquals("Golf 4 1.8 AGN", payload.carInfo)
        assertEquals(1, payload.modules.size)
        assertEquals("KWP1281", payload.modules[0].protocol)
    }

    @Test
    fun `scan error is preserved in the report text`() {
        val payload = VagReportComposer.forScan(
            platformName = "Golf 4 / Bora",
            carInfo = "",
            modules = emptyList(),
            klineMethod = null,
            scanError = "кабель не реагирует: ни одна линия не тянет K-line вниз",
            appVersion = "1.15.0",
            deviceModel = "POCO F5",
            generatedAt = "2026-12-13 19:00:00",
        )

        assertTrue(payload.report.contains("Ошибка скана: кабель не реагирует"))
    }

    @Test
    fun `unreadable module is reported as not read not as clean`() {
        val payload = VagReportComposer.forFaults(
            platformName = "Golf 4 / Bora",
            carInfo = "Golf 4",
            entries = listOf(
                VagReportComposer.FaultEntry(
                    module = module,
                    dtcs = emptyList(),
                    error = "Блок не ответил на повторное подключение",
                )
            ),
            appVersion = "1.15.0",
            deviceModel = "POCO F5",
            generatedAt = "2026-12-13 19:00:00",
        )

        assertTrue(payload.report.contains("НЕ ПРОЧИТАНО: Блок не ответил"))
        assertFalse(payload.report.contains("Ошибок нет в памяти этого блока"))
        assertTrue(payload.dtcs.isEmpty())
    }

    @Test
    fun `clean module states there are no faults and stays distinguishable`() {
        val payload = VagReportComposer.forFaults(
            platformName = "Golf 4 / Bora",
            carInfo = "Golf 4",
            entries = listOf(
                VagReportComposer.FaultEntry(module = module, dtcs = emptyList(), error = null)
            ),
            appVersion = "1.15.0",
            deviceModel = "POCO F5",
            generatedAt = "2026-12-13 19:00:00",
        )

        assertTrue(payload.report.contains("Ошибок нет в памяти этого блока"))
        assertFalse(payload.report.contains("НЕ ПРОЧИТАНО"))
    }

    @Test
    fun `faults report carries structured dtcs for server parsing`() {
        val payload = VagReportComposer.forFaults(
            platformName = "Golf 4 / Bora",
            carInfo = "Golf 4",
            entries = listOf(
                VagReportComposer.FaultEntry(module = module, dtcs = listOf(dtc()), error = null)
            ),
            appVersion = "1.15.0",
            deviceModel = "POCO F5",
            generatedAt = "2026-12-13 19:00:00",
        )

        assertEquals("faults", payload.kind)
        assertEquals(1, payload.dtcs.size)
        assertEquals("00515", payload.dtcs[0].code)
        assertEquals("P1340", payload.dtcs[0].obd)
        assertEquals("Активная", payload.dtcs[0].status)
        assertEquals(1, payload.modules[0].dtcs.size)
        assertTrue(payload.report.contains("[00515] P1340 | Активная"))
    }

    @Test
    fun `group report keeps raw bytes next to decoded values`() {
        val block = MeasuringBlock(
            groupNumber = 1,
            rawData = byteArrayOf(0x0D, 0x20, 0x24, 0x00),
            values = listOf(
                MeasuringValue(
                    label = "RPM",
                    value = 3360f,
                    unit = "об/мин",
                    divisor = 0.25f,
                    rawBytes = byteArrayOf(0x0D, 0x20),
                )
            ),
        )

        val payload = VagReportComposer.forGroup(
            platformName = "Golf 4 / Bora",
            carInfo = "Golf 4",
            block = block,
            appVersion = "1.15.0",
            deviceModel = "POCO F5",
            generatedAt = "2026-12-13 19:00:00",
        )

        assertEquals("group", payload.kind)
        assertEquals(1, payload.groups.size)
        assertEquals(1, payload.groups[0].groupNumber)
        assertTrue(payload.report.contains("0D 20 24 00"))
        assertTrue(payload.report.contains("RPM: 840 об/мин"))
    }

    @Test
    fun `connection report carries tech line verbatim`() {
        val payload = VagReportComposer.forConnection(
            platformName = "Golf 4 / Bora",
            carInfo = "Golf 4",
            techLine = "K-line: метод не определён · кабель не реагирует",
            appVersion = "1.15.0",
            deviceModel = "POCO F5",
            generatedAt = "2026-12-13 19:00:00",
        )

        assertEquals("connection", payload.kind)
        assertTrue(payload.report.contains("кабель не реагирует"))
    }
}
