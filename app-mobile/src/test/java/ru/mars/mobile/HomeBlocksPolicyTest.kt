package ru.mars.mobile

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HomeBlocksPolicyTest {

    private fun metrics(body: String): JSONObject = JSONObject(body)

    private val fullMetrics = metrics("""{
        "local": {
            "mem": {"pct": 34, "text": "5.4 ГБ из 15.6 ГБ (34%)"},
            "disk": {"pct": 78, "text": "Занято 58G из 79G (78%)"},
            "load": "0.13 (1 мин)"
        },
        "prod": {
            "services": [{"name": "kvartal", "title": "Квартал", "state": "active"}],
            "backups": [{"when": "11.12.2026", "services": 6}]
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
}
