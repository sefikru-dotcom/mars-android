package ru.mars.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mars.network.model.ActiveTurnInfo
import ru.mars.network.model.SessionItem

class HomeChatPolicyTest {

    private fun session(
        id: String,
        title: String? = null,
        updatedAt: String? = null,
        activeTurn: ActiveTurnInfo = ActiveTurnInfo(),
        parentSessionId: String? = null,
        sourceTag: String? = null,
    ) = SessionItem(
        id = id,
        title = title,
        updatedAt = updatedAt,
        activeTurn = activeTurn,
        parentSessionId = parentSessionId,
        sourceTag = sourceTag,
    )

    // 2026-12-11 12:00:00 UTC
    private val now = 1_800_000_000_000L // не важно, порядок идёт от updatedAt

    @Test
    fun `живой ход идёт выше обычных диалогов`() {
        val sessions = listOf(
            session("idle", title = "Обычный", updatedAt = "2026-12-11T10:00:00+00:00"),
            session("live", title = "В работе", updatedAt = "2026-12-01T10:00:00+00:00",
                activeTurn = ActiveTurnInfo(activeStreamId = "s1", isStreaming = true)),
        )
        val block = HomeChatPolicy.block(sessions)
        assertEquals(listOf("live", "idle"), block.rows.map { it.sessionId })
        assertTrue(block.hasLive)
        assertEquals("live", block.rows.first { it.live }.sessionId)
    }

    @Test
    fun `activeStreamId тоже считается живым ходом`() {
        val s = session("r", activeTurn = ActiveTurnInfo(activeStreamId = "st-1"))
        assertTrue(HomeChatPolicy.block(listOf(s)).hasLive)
    }

    @Test
    fun `порядок по разобранному времени, не посимвольно`() {
        // epoch-число свежее, ISO-строка старше по символам ('2' > '1').
        val sessions = listOf(
            session("old", updatedAt = "2021-01-01T00:00:00+00:00"),
            session("fresh", updatedAt = "1765285200"), // 2026-12-09
        )
        val block = HomeChatPolicy.block(sessions)
        assertEquals("fresh", block.rows.first().sessionId)
    }

    @Test
    fun `строк не больше MAX_ROWS, счётчик считает все диалоги`() {
        val sessions = (1..7).map { session("s$it", title = "Диалог $it", updatedAt = "2026-12-1${it % 10}T10:00:00+00:00") }
        val block = HomeChatPolicy.block(sessions)
        assertEquals(HomeChatPolicy.MAX_ROWS, block.rows.size)
        assertEquals("7 диалогов", block.countLabel)
        assertFalse(block.hasLive)
    }

    @Test
    fun `склонение числа диалогов`() {
        assertEquals("1 диалог", HomeChatPolicy.block(listOf(session("a", updatedAt = "2026-12-11T10:00:00+00:00"))).countLabel)
        assertEquals("2 диалога", HomeChatPolicy.block(listOf(session("a", updatedAt = "2026-12-11T10:00:00+00:00"), session("b", updatedAt = "2026-12-11T10:00:00+00:00"))).countLabel)
        assertEquals("5 диалогов", HomeChatPolicy.block((1..5).map { session("s$it", updatedAt = "2026-12-11T10:00:00+00:00") }).countLabel)
        assertEquals("11 диалогов", HomeChatPolicy.pluralDialogs(11).let { "11 $it" })
        assertEquals("21 диалог", HomeChatPolicy.pluralDialogs(21).let { "21 $it" })
    }

    @Test
    fun `пустой список — пустые строки и пустой счётчик`() {
        val block = HomeChatPolicy.block(emptyList())
        assertTrue(block.rows.isEmpty())
        assertEquals("", block.countLabel)
        assertFalse(block.hasLive)
    }

    @Test
    fun `заголовок без имени — Диалог, время без даты — пустое`() {
        val row = HomeChatPolicy.row(session("x", title = null, updatedAt = null))
        assertEquals("Диалог", row.title)
        assertEquals("", row.timeLabel)
    }

    @Test
    fun `время форматируется как часы и минуты`() {
        // Зона передаётся явно: иначе тест зависел бы от часового пояса машины CI.
        val row = HomeChatPolicy.row(
            session("x", title = "T", updatedAt = "2026-12-11T09:05:00+00:00"),
            zone = java.time.ZoneOffset.UTC,
        )
        assertEquals("09:05", row.timeLabel)
    }

    @Test
    fun `сессия с пустым id не попадает в строки`() {
        val block = HomeChatPolicy.block(listOf(session("", title = "no-id", updatedAt = "2026-12-11T10:00:00+00:00")))
        assertTrue(block.rows.isEmpty())
    }

    // --- Волна 39: на главной воркеров быть не должно --------------------------------

    @Test
    fun `воркеры субагентов не попадают в строки главной`() {
        val sessions = listOf(
            session("root", title = "Корневой", updatedAt = "2026-12-10T10:00:00+00:00"),
            session("child", title = "Subagent Session", updatedAt = "2026-12-11T09:00:00+00:00",
                parentSessionId = "root", sourceTag = "subagent"),
        )
        val block = HomeChatPolicy.block(sessions)
        assertEquals(listOf("root"), block.rows.map { it.sessionId })
    }

    @Test
    fun `дочерняя сессия без source_tag тоже не воркер, но с родителем скрыта`() {
        // Правило по контракту владельца: на главной только корневые диалоги.
        // Дочерняя строка (форк/ветка) тоже не корневая — её место в дереве списка.
        val sessions = listOf(
            session("root", title = "Родитель", updatedAt = "2026-12-10T10:00:00+00:00"),
            session("fork", title = "Ветка", updatedAt = "2026-12-11T11:00:00+00:00", parentSessionId = "root"),
        )
        assertEquals(listOf("root"), HomeChatPolicy.block(sessions).rows.map { it.sessionId })
    }

    @Test
    fun `счётчик диалогов на главной считает только корневые`() {
        val sessions = listOf(
            session("a", title = "A", updatedAt = "2026-12-11T10:00:00+00:00"),
            session("b", title = "B", updatedAt = "2026-12-11T09:00:00+00:00"),
            session("w1", title = "Subagent Session", updatedAt = "2026-12-11T11:00:00+00:00",
                parentSessionId = "a", sourceTag = "subagent"),
            session("w2", title = "Subagent Session", updatedAt = "2026-12-11T11:30:00+00:00",
                parentSessionId = "a", sourceTag = "subagent"),
        )
        assertEquals("2 диалога", HomeChatPolicy.block(sessions).countLabel)
    }

    @Test
    fun `живой воркер не поднимает главную в живой ход`() {
        // Воркер работает внутри родительского диалога, а не отдельной строкой.
        val sessions = listOf(
            session("root", title = "Родитель", updatedAt = "2026-12-10T10:00:00+00:00"),
            session("worker", title = "Subagent Session", updatedAt = "2026-12-11T11:00:00+00:00",
                parentSessionId = "root", sourceTag = "subagent",
                activeTurn = ActiveTurnInfo(activeStreamId = "s1", isStreaming = true)),
        )
        val block = HomeChatPolicy.block(sessions)
        assertEquals(listOf("root"), block.rows.map { it.sessionId })
        assertFalse(block.hasLive)
    }

    @Test
    fun `сирота-воркер тоже не показывается на главной`() {
        // Родителя нет в списке (архив/вне предела) — строку всё равно не рисуем:
        // на главной место только для корневых диалогов.
        val sessions = listOf(
            session("root", title = "Корневой", updatedAt = "2026-12-11T10:00:00+00:00"),
            session("orphan", title = "Subagent Session", updatedAt = "2026-12-11T12:00:00+00:00",
                parentSessionId = "missing-parent", sourceTag = "subagent"),
        )
        assertEquals(listOf("root"), HomeChatPolicy.block(sessions).rows.map { it.sessionId })
    }
}
