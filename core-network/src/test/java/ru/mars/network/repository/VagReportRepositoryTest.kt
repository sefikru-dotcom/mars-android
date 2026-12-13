package ru.mars.network.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Контракт отправки VAG-отчёта: тело запроса и разбор ответа сервера.
 * Сетевой слой проверяется без сокета — только чистая сериализация.
 */
class VagReportRepositoryTest {

    private val repo = VagReportRepository()

    @Test
    fun `parses report id from successful response`() {
        val id = repo.parseReportId("""{"ok":true,"id":"20261213_190000_123","received_at":"2026-12-13 19:00:00"}""")
        assertEquals("20261213_190000_123", id)
    }

    @Test
    fun `returns null when server reports failure`() {
        assertNull(repo.parseReportId("""{"ok":false,"id":"x"}"""))
    }

    @Test
    fun `returns null for malformed json`() {
        assertNull(repo.parseReportId("не json"))
        assertNull(repo.parseReportId(""))
        assertNull(repo.parseReportId("{}"))
    }

    @Test
    fun `returns null when id is blank`() {
        assertNull(repo.parseReportId("""{"ok":true,"id":"   "}"""))
    }

    @Test
    fun `wire map carries every field the server stores`() {
        val payload = VagReportPayload(
            kind = "faults",
            report = "Блок 0x01 — Двигатель",
            platform = "Golf 4 / Bora",
            carInfo = "Golf 4 1.8 AGN",
            moduleName = "Двигатель",
            moduleAddress = 1,
            appVersion = "1.15.0",
            klineMethod = "BREAK",
            deviceModel = "POCO F5",
            generatedAt = "2026-12-13 19:00:00",
            modules = listOf(
                VagModulePayload(
                    address = 1,
                    name = "Двигатель",
                    protocol = "KWP1281",
                    partNumber = "06A906018",
                    identification = "ME7.5",
                    dtcs = listOf(
                        VagDtcPayload(
                            code = "00515",
                            obd = "P1340",
                            status = "Активная",
                            description = "Датчик распредвала",
                        )
                    ),
                )
            ),
            dtcs = listOf(VagDtcPayload(code = "00515", status = "Активная")),
            groups = listOf(VagGroupPayload(groupNumber = 1, values = listOf("RPM=840", "ТОЖ=90"))),
        )

        val wire = payload.toWireMap()

        assertEquals("faults", wire["kind"])
        assertEquals("Golf 4 1.8 AGN", wire["carInfo"])
        assertEquals(1, wire["moduleAddress"])
        assertEquals("BREAK", wire["klineMethod"])

        @Suppress("UNCHECKED_CAST")
        val modules = wire["modules"] as List<Map<String, Any?>>
        assertEquals(1, modules.size)
        assertEquals("06A906018", modules[0]["partNumber"])

        @Suppress("UNCHECKED_CAST")
        val moduleDtcs = modules[0]["dtcs"] as List<Map<String, Any?>>
        assertEquals("00515", moduleDtcs[0]["code"])
        assertEquals("P1340", moduleDtcs[0]["obd"])

        @Suppress("UNCHECKED_CAST")
        val groups = wire["groups"] as List<Map<String, Any?>>
        assertEquals(1, groups[0]["group"])
    }

    @Test
    fun `empty payload still produces a complete object`() {
        val wire = VagReportPayload(kind = "scan", report = "").toWireMap()

        assertEquals("scan", wire["kind"])
        assertNotNull(wire["modules"])
        assertTrue((wire["modules"] as List<*>).isEmpty())
        assertTrue((wire["dtcs"] as List<*>).isEmpty())
        assertTrue((wire["groups"] as List<*>).isEmpty())
    }
}
