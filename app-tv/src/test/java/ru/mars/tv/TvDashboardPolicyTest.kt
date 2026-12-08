package ru.mars.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mars.tv.projects.TvHostMetrics
import ru.mars.tv.projects.TvProjectsMetrics
import ru.mars.tv.projects.TvServiceMetrics

/**
 * Гейт дашборда: числа и формулировки, которые видит человек с дивана.
 *
 * Проверяется именно то, где ошибка невидима: обе подписи «все работают» и
 * «4 из 5 не работают» выглядят правдоподобно, и перепутать их в разметке
 * можно молча. Здесь эти состояния закреплены по существу.
 */
class TvDashboardPolicyTest {

    private fun svc(name: String, active: Boolean, state: String = if (active) "active" else "failed") =
        TvServiceMetrics(
            title = name,
            description = "$name (порт 8090)",
            url = "https://$name.example",
            state = state,
            active = active,
            uptime = if (active) "4 д 8 ч" else "",
            latency = "",
        )

    private fun metrics(vararg services: TvServiceMetrics, host: TvHostMetrics? = null) =
        TvProjectsMetrics(timestamp = "2026-12-08T21:00:00", services = services.toList(), host = host)

    // ── Счётчик служб ──────────────────────────────────────────────────────────

    @Test
    fun `tally counts active services out of the total`() {
        val t = TvDashboardPolicy.tally(metrics(svc("a", true), svc("b", true), svc("c", false)))
        assertEquals(2, t.active)
        assertEquals(3, t.total)
        assertTrue(t.known)
        assertFalse(t.allHealthy)
        assertTrue(t.hasFailure)
    }

    @Test
    fun `empty metrics are unknown, not healthy`() {
        // Пустой ответ сервера — НЕ «всё хорошо»: это «мы не знаем». Дашборд,
        // показывающий зелёное на пустых данных, врёт в самой опасной форме.
        val t = TvDashboardPolicy.tally(metrics())
        assertFalse(t.known)
        assertFalse(t.allHealthy)
        assertFalse(t.hasFailure)
        assertEquals("нет данных", TvDashboardPolicy.servicesLabel(t))
        assertEquals(TvDashboardPolicy.Tone.NEUTRAL, TvDashboardPolicy.servicesTone(t))
    }

    @Test
    fun `null metrics are unknown too`() {
        val t = TvDashboardPolicy.tally(null)
        assertFalse(t.known)
        assertEquals("нет данных", TvDashboardPolicy.servicesLabel(t))
        assertFalse(TvDashboardPolicy.showServices(null))
    }

    @Test
    fun `labels answer different questions instead of shading the same one`() {
        assertEquals(
            "все работают",
            TvDashboardPolicy.servicesLabel(TvDashboardPolicy.ServiceTally(3, 3)),
        )
        assertEquals(
            "2 из 5 не работают",
            TvDashboardPolicy.servicesLabel(TvDashboardPolicy.ServiceTally(3, 5)),
        )
        assertEquals(
            "все остановлены",
            TvDashboardPolicy.servicesLabel(TvDashboardPolicy.ServiceTally(0, 5)),
        )
    }

    @Test
    fun `tone is ruby only on a real failure`() {
        assertEquals(
            TvDashboardPolicy.Tone.GOOD,
            TvDashboardPolicy.servicesTone(TvDashboardPolicy.ServiceTally(3, 3)),
        )
        assertEquals(
            TvDashboardPolicy.Tone.BAD,
            TvDashboardPolicy.servicesTone(TvDashboardPolicy.ServiceTally(2, 3)),
        )
        // Тревоги проверки страниц (HTTP 000 за прокси) в тон не попадают:
        // состояние выводится из службы, а не из пинга, который врёт на здоровом сервере.
        assertEquals(
            TvDashboardPolicy.Tone.NEUTRAL,
            TvDashboardPolicy.servicesTone(TvDashboardPolicy.ServiceTally(0, 0)),
        )
    }

    // ── Хост ───────────────────────────────────────────────────────────────────

    @Test
    fun `host line lists only the values that actually arrived`() {
        val line = TvDashboardPolicy.hostLine(
            TvHostMetrics(ram = "57%", cpu = "0.61", disk = "63%", uptime = "12 д"),
        )
        assertTrue(line.contains("RAM 57%"))
        assertTrue(line.contains("CPU 0.61"))
        assertTrue(line.contains("Диск 63%"))
        // Аптайм в строку дашборда не идёт: он не отвечает на вопрос «всё ли в порядке».
        assertFalse(line.contains("12 д"))
    }

    @Test
    fun `host line compresses the server prose to percentages`() {
        // Живой ответ сервера: подробный текст занимает всю строку и выталкивает часы.
        val line = TvDashboardPolicy.hostLine(
            TvHostMetrics(
                ram = "9.0 ГБ из 15.6 ГБ (57%)",
                cpu = "0.61 (1 мин), 0.73 (5 мин)",
                disk = "Занято 47G из 79G (63%), свободно 28G",
                uptime = "12 д",
            ),
        )
        assertEquals("RAM 57% · CPU 0.61 (1 мин), 0.73 (5 мин) · Диск 63%", line)
    }

    @Test
    fun `compact never invents a number`() {
        // Нет процента — отдаём как пришло, а не «0%». Прочерк — вообще выпадает.
        assertEquals("0.61", TvDashboardPolicy.compact("0.61"))
        assertNull(TvDashboardPolicy.compact("—"))
        assertNull(TvDashboardPolicy.compact(""))
        assertNull(TvDashboardPolicy.compact("   "))
    }

    @Test
    fun `missing host values are omitted rather than rendered as dashes`() {
        // Прочерк на дашборде читается как «сломано», хотя это «ещё не приехало».
        assertEquals("RAM 57%", TvDashboardPolicy.hostLine(
            TvHostMetrics(ram = "57%", cpu = "", disk = "", uptime = ""),
        ))
        assertEquals("", TvDashboardPolicy.hostLine(
            TvHostMetrics(ram = "", cpu = "", disk = "", uptime = ""),
        ))
        assertEquals("", TvDashboardPolicy.hostLine(null))
    }

    // ── Строка службы ──────────────────────────────────────────────────────────

    @Test
    fun `service row names the state honestly`() {
        assertEquals("работает · 4 д 8 ч", TvDashboardPolicy.serviceRow(svc("a", true)))
        assertEquals("failed", TvDashboardPolicy.serviceRow(svc("b", false, "failed")))
        assertEquals(
            "состояние неизвестно",
            TvDashboardPolicy.serviceRow(svc("c", false, "")),
        )
    }

    @Test
    fun `uptime is not shown for a stopped service`() {
        // Аптайм остановленной службы — это время ДО падения; показывать его рядом
        // с «не работает» значит подсказывать, что она работает давно.
        val stopped = TvServiceMetrics(
            title = "x", description = "", url = "", state = "failed",
            active = false, uptime = "4 д 8 ч", latency = "",
        )
        assertEquals("failed", TvDashboardPolicy.serviceRow(stopped))
    }

    @Test
    fun `services block is hidden when there is nothing to show`() {
        assertFalse(TvDashboardPolicy.showServices(metrics()))
        assertTrue(TvDashboardPolicy.showServices(metrics(svc("a", true))))
    }

    // ── Транспорт ──────────────────────────────────────────────────────────────

    @Test
    fun `now playing caption needs a title but not an artist`() {
        assertEquals("Трек · Артист", TvDashboardPolicy.nowPlayingCaption("Трек", "Артист"))
        assertEquals("Трек", TvDashboardPolicy.nowPlayingCaption("Трек", null))
        assertEquals("Трек", TvDashboardPolicy.nowPlayingCaption("Трек", "  "))
        assertNull(TvDashboardPolicy.nowPlayingCaption(null, "Артист"))
        assertNull(TvDashboardPolicy.nowPlayingCaption("  ", "Артист"))
    }
}
