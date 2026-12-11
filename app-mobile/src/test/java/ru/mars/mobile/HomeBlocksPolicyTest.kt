package ru.mars.mobile

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class HomeBlocksPolicyTest {

    private fun metrics(body: String): JSONObject = JSONObject(body)

    private val fullMetrics = metrics("""{
        "local": {
            "mem": {"pct": 34, "text": "5.4 ГБ из 15.6 ГБ (34%)"},
            "disk": {"pct": 78, "text": "Занято 58G из 79G (78%)"},
            "load": "0.13 (1 мин)"
        },
        "prod": {
            "services": [
                {"name": "kvartal", "title": "Квартал", "state": "active"},
                {"name": "alpen", "title": "Альпен", "state": "ok"},
                {"name": "quiz", "title": "Квиз-Дуэль", "state": "offline"}
            ],
            "backups": [
                {"when": "11.12.2026", "services": 6},
                {"when": "10.12.2026", "services": 6}
            ]
        }
    }""")

    // --- parseHostVitals ---

    @Test
    fun hostVitalsParsesFullBlock() {
        val v = HomeBlocksPolicy.parseHostVitals(fullMetrics)!!
        assertEquals(34, v.memPct)
        assertEquals(78, v.diskPct)
        assertEquals("5.4 ГБ из 15.6 ГБ (34%)", v.memText)
        assertEquals("Занято 58G из 79G (78%)", v.diskText)
        assertEquals("0.13 (1 мин)", v.loadText)
    }

    @Test
    fun hostVitalsReturnsNullWhenLocalMissing() {
        assertNull(HomeBlocksPolicy.parseHostVitals(metrics("""{"prod": {"services": []}}""")))
    }

    @Test
    fun hostVitalsReturnsNullOnBrokenData() {
        // mem без pct — битые данные, блок не собирается
        assertNull(HomeBlocksPolicy.parseHostVitals(
            metrics("""{"local": {"mem": {"text": "x"}, "disk": {"pct": 10, "text": "y"}, "load": "1"}}""")))
        // local не объект
        assertNull(HomeBlocksPolicy.parseHostVitals(metrics("""{"local": "broken"}""")))
    }

    // --- parseProjectsVitals ---

    @Test
    fun projectsVitalsAllHealthy() {
        val v = HomeBlocksPolicy.parseProjectsVitals(metrics("""{
            "prod": {"services": [
                {"name": "a", "title": "A", "state": "active"},
                {"name": "b", "title": "B", "state": "online"},
                {"name": "c", "title": "C", "state": "running"}
            ]}
        }"""))!!
        assertEquals(3, v.healthy)
        assertEquals(3, v.total)
        assertTrue(v.broken.isEmpty())
    }

    @Test
    fun projectsVitalsCollectsBrokenTitles() {
        val v = HomeBlocksPolicy.parseProjectsVitals(fullMetrics)!!
        assertEquals(2, v.healthy)
        assertEquals(3, v.total)
        assertEquals(listOf("Квиз-Дуэль"), v.broken)
    }

    @Test
    fun projectsVitalsReturnsNullWhenArrayMissing() {
        assertNull(HomeBlocksPolicy.parseProjectsVitals(metrics("""{"prod": {"backups": []}}""")))
    }

    @Test
    fun projectsVitalsEmptyArrayIsZeroTotal() {
        val v = HomeBlocksPolicy.parseProjectsVitals(metrics("""{"prod": {"services": []}}"""))!!
        assertEquals(0, v.healthy)
        assertEquals(0, v.total)
        assertTrue(v.broken.isEmpty())
    }

    // --- parseBackupVitals ---

    @Test
    fun backupVitalsParsesFirstEntryAsLatest() {
        val v = HomeBlocksPolicy.parseBackupVitals(fullMetrics)!!
        assertEquals("11.12.2026", v.lastWhen)
        assertEquals(6, v.services)
    }

    @Test
    fun backupVitalsAgeDaysFromFixedToday() {
        // 11.12.2026; today = 14.12.2026 (МСК) -> 3 дня
        val today = LocalDate.of(2026, 12, 14).atStartOfDay(ZoneId.of("Europe/Moscow")).toInstant().toEpochMilli()
        val v = HomeBlocksPolicy.parseBackupVitals(fullMetrics, todayMillis = today)!!
        assertEquals(3, v.ageDays)
    }

    @Test
    fun backupVitalsAgeDaysSameDayIsZero() {
        val today = LocalDate.of(2026, 12, 11).atStartOfDay(ZoneId.of("Europe/Moscow")).toInstant().toEpochMilli()
        val v = HomeBlocksPolicy.parseBackupVitals(fullMetrics, todayMillis = today)!!
        assertEquals(0, v.ageDays)
    }

    @Test
    fun backupVitalsReturnsNullOnEmptyArray() {
        assertNull(HomeBlocksPolicy.parseBackupVitals(metrics("""{"prod": {"backups": []}}""")))
    }

    @Test
    fun backupVitalsReturnsNullOnBrokenDate() {
        assertNull(HomeBlocksPolicy.parseBackupVitals(
            metrics("""{"prod": {"backups": [{"when": "2026-12-11", "services": 6}]}}""")))
        // массив отсутствует вовсе
        assertNull(HomeBlocksPolicy.parseBackupVitals(metrics("""{"prod": {}}""")))
    }

    // --- vitalsTone ---

    @Test
    fun vitalsToneBoundaries() {
        assertEquals(0, HomeBlocksPolicy.vitalsTone(0))
        assertEquals(0, HomeBlocksPolicy.vitalsTone(69))
        assertEquals(1, HomeBlocksPolicy.vitalsTone(70))
        assertEquals(1, HomeBlocksPolicy.vitalsTone(84))
        assertEquals(2, HomeBlocksPolicy.vitalsTone(85))
        assertEquals(2, HomeBlocksPolicy.vitalsTone(100))
    }

    // --- summaryLine ---

    @Test
    fun summaryLineAllWorking() {
        val p = HomeBlocksPolicy.parseProjectsVitals(metrics("""{
            "prod": {"services": [
                {"name": "a", "title": "A", "state": "active"},
                {"name": "b", "title": "B", "state": "ok"}
            ]}
        }"""))
        assertEquals("всё работает", HomeBlocksPolicy.summaryLine(null, p))
    }

    @Test
    fun summaryLinePartial() {
        val p = HomeBlocksPolicy.parseProjectsVitals(fullMetrics)
        assertEquals("2 из 3", HomeBlocksPolicy.summaryLine(null, p))
    }

    @Test
    fun summaryLineNullProjectsIsEmpty() {
        assertEquals("", HomeBlocksPolicy.summaryLine(null, null))
    }
}
