package ru.mars.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mars.network.model.ChatEvent

/**
 * Три режима как РАЗНЫЕ способы чтения на уровне состояния (волна 40-C).
 *
 * Существующий [ActivityDisplayModeTest] проверял в основном раскрытость
 * инструментов; здесь закреплено то, что раньше отсутствовало вовсе: мысли
 * целиком скрываются в «Тишине», итог хода считается и живёт на своём
 * сообщении, а смена режима переносит мысли туда-обратно без потерь.
 */
class ChatModeStateTest {

    /** Часы с ручным шагом: длительность хода проверяется точно, без sleep. */
    private class FakeClock {
        var now = 1_000_000L
        fun advance(ms: Long) { now += ms }
    }

    private fun state(clock: FakeClock, mode: ActivityDisplayMode) = ChatUiState(clock = { clock.now }).apply {
        setActivityMode(mode)
    }

    // --- мысли: скрытие целиком в «Тишине» ------------------------------------

    @Test
    fun `quiet mode keeps thoughts out of the visible list`() {
        val clock = FakeClock()
        val ui = state(clock, ActivityDisplayMode.STREAM_QUIET)
        ui.begin("hello")
        ui.onEvent(ChatEvent.Thought("первая мысль"))
        ui.onEvent(ChatEvent.Thought("вторая мысль"))
        val message = ui.messages.last()
        assertTrue("в «Тишине» карточка мыслей не должна строиться", message.thoughts.isEmpty())
        assertEquals(listOf("первая мысль", "вторая мысль"), message.quietThoughts)
    }

    @Test
    fun `window mode keeps thoughts visible but collapsed`() {
        val clock = FakeClock()
        val ui = state(clock, ActivityDisplayMode.STREAM_WINDOW)
        ui.begin("hello")
        ui.onEvent(ChatEvent.Thought("мысль"))
        val message = ui.messages.last()
        assertEquals(listOf("мысль"), message.thoughts)
        assertTrue(message.quietThoughts.isEmpty())
        assertTrue("чип «1 фрагмент» виден, тело свёрнуто", !message.thoughtsExpanded)
    }

    @Test
    fun `full mode keeps thoughts visible and expanded`() {
        val clock = FakeClock()
        val ui = state(clock, ActivityDisplayMode.STREAM_FULL)
        ui.begin("hello")
        ui.onEvent(ChatEvent.Thought("мысль"))
        val message = ui.messages.last()
        assertEquals(listOf("мысль"), message.thoughts)
        assertTrue(message.thoughtsExpanded)
    }

    @Test
    fun `switching modes moves thoughts both ways without loss`() {
        val clock = FakeClock()
        val ui = state(clock, ActivityDisplayMode.STREAM_QUIET)
        ui.begin("hello")
        ui.onEvent(ChatEvent.Thought("мысль один"))
        ui.onEvent(ChatEvent.Thought("мысль два"))

        ui.setActivityMode(ActivityDisplayMode.STREAM_WINDOW)
        assertEquals(listOf("мысль один", "мысль два"), ui.messages.last().thoughts)
        assertTrue(ui.messages.last().quietThoughts.isEmpty())

        ui.setActivityMode(ActivityDisplayMode.STREAM_QUIET)
        assertTrue(ui.messages.last().thoughts.isEmpty())
        assertEquals(listOf("мысль один", "мысль два"), ui.messages.last().quietThoughts)

        ui.setActivityMode(ActivityDisplayMode.STREAM_FULL)
        assertEquals(listOf("мысль один", "мысль два"), ui.messages.last().thoughts)
        assertTrue(ui.messages.last().quietThoughts.isEmpty())
    }

    // --- итог хода ------------------------------------------------------------

    @Test
    fun `done records turn stats with steps and duration`() {
        val clock = FakeClock()
        val ui = state(clock, ActivityDisplayMode.STREAM_WINDOW)
        ui.begin("hello")
        clock.advance(41_000)
        ui.onEvent(ChatEvent.ToolCall("1", "terminal", "{}"))
        ui.onEvent(ChatEvent.ToolResult("1", "terminal", "ok"))
        ui.onEvent(ChatEvent.ToolCall("2", "read_file", "{}"))
        ui.onEvent(ChatEvent.Done)
        val stats = ui.lastTurnStats
        assertNotNull("итог хода обязан посчитаться", stats)
        assertEquals(2, stats!!.steps)
        assertEquals(41L, stats.durationSec)
        assertEquals("итог живёт и на самом сообщении (строка под ответом)", stats, ui.messages.last().turnStats)
    }

    @Test
    fun `turn stats survive a later mode switch`() {
        val clock = FakeClock()
        val ui = state(clock, ActivityDisplayMode.STREAM_WINDOW)
        ui.begin("hello")
        clock.advance(12_000)
        ui.onEvent(ChatEvent.ToolCall("1", "terminal", "{}"))
        ui.onEvent(ChatEvent.Done)
        ui.setActivityMode(ActivityDisplayMode.STREAM_QUIET)
        assertEquals(1, ui.lastTurnStats?.steps)
        assertEquals(12L, ui.lastTurnStats?.durationSec)
    }

    @Test
    fun `new session clears the turn stats`() {
        val clock = FakeClock()
        val ui = state(clock, ActivityDisplayMode.STREAM_QUIET)
        ui.begin("hello")
        clock.advance(5_000)
        ui.onEvent(ChatEvent.Done)
        assertNotNull(ui.lastTurnStats)
        ui.startNewSession()
        assertEquals(null, ui.lastTurnStats)
        assertEquals(null, ui.elapsedSec())
    }

    @Test
    fun `elapsed seconds are null outside a turn`() {
        val clock = FakeClock()
        val ui = state(clock, ActivityDisplayMode.STREAM_FULL)
        assertEquals(null, ui.elapsedSec())
        ui.begin("hello")
        clock.advance(7_000)
        assertEquals(7L, ui.elapsedSec())
        ui.onEvent(ChatEvent.Done)
        assertEquals(null, ui.elapsedSec())
    }

    // --- три режима, три разных состояния одного хода -------------------------

    @Test
    fun `loaded history obeys the quiet reading mode`() {
        val clock = FakeClock()
        val ui = state(clock, ActivityDisplayMode.STREAM_QUIET)
        val history = listOf(
            ChatMessage(role = "user", text = "вопрос"),
            ChatMessage(
                role = "assistant",
                text = "ответ",
                thoughts = listOf("длинная мысль"),
                tools = listOf(ToolExecution("1", "terminal", "{}", result = "ok")),
                status = MessageStatus.COMPLETE,
            ),
        )
        ui.bindSession("s1", "Старый диалог", history)
        val message = ui.messages.last()
        assertTrue("карточка мыслей в «Тишине» не строится и для истории", message.thoughts.isEmpty())
        assertEquals(listOf("длинная мысль"), message.quietThoughts)
        assertEquals("вызовы остаются видимы — из них строится строка-итог", 1, message.tools.size)
        assertEquals(null, message.turnStats)
    }

    @Test
    fun `loaded history keeps thoughts visible in window mode`() {
        val clock = FakeClock()
        val ui = state(clock, ActivityDisplayMode.STREAM_WINDOW)
        val history = listOf(
            ChatMessage(role = "assistant", text = "ответ", thoughts = listOf("мысль"), status = MessageStatus.COMPLETE),
        )
        ui.bindSession("s1", "Диалог", history)
        assertEquals(listOf("мысль"), ui.messages.last().thoughts)
    }

    @Test
    fun `quiet mode hides tool plates while the turn runs`() {
        val clock = FakeClock()
        val ui = state(clock, ActivityDisplayMode.STREAM_QUIET)
        ui.begin("hello")
        ui.onEvent(ChatEvent.ToolCall("1", "terminal", "{}"))
        ui.onEvent(ChatEvent.ToolResult("1", "terminal", "ok"))
        val message = ui.messages.last()
        assertTrue("пока ход идёт, плашек инструментов на экране нет", message.tools.isEmpty())
        assertEquals(1, message.quietTools.size)
        assertEquals("ok", message.quietTools.first().result)
    }

    @Test
    fun `quiet mode restores the tools when the turn ends`() {
        val clock = FakeClock()
        val ui = state(clock, ActivityDisplayMode.STREAM_QUIET)
        ui.begin("hello")
        ui.onEvent(ChatEvent.ToolCall("1", "terminal", "{}"))
        ui.onEvent(ChatEvent.ToolResult("1", "terminal", "ok"))
        ui.onEvent(ChatEvent.Done)
        val message = ui.messages.last()
        assertEquals("после хода данные нужны строке-итогу группы", 1, message.tools.size)
        assertTrue(message.quietTools.isEmpty())
        assertEquals(1, ui.lastTurnStats?.steps)
    }

    @Test
    fun `quiet mode restores the tools when the turn fails`() {
        val clock = FakeClock()
        val ui = state(clock, ActivityDisplayMode.STREAM_QUIET)
        ui.begin("hello")
        ui.onEvent(ChatEvent.ToolCall("1", "terminal", "{}"))
        ui.onEvent(ChatEvent.Error("boom"))
        assertEquals(1, ui.messages.last().tools.size)
        assertTrue(ui.messages.last().quietTools.isEmpty())
    }

    @Test
    fun `the same streamed turn differs across all three modes`() {
        val results = ActivityDisplayMode.values().map { mode ->
            val clock = FakeClock()
            val ui = state(clock, mode)
            ui.begin("hello")
            clock.advance(9_000)
            ui.onEvent(ChatEvent.Thought("думаю"))
            ui.onEvent(ChatEvent.ToolCall("1", "terminal", "{}"))
            ui.onEvent(ChatEvent.ToolResult("1", "terminal", "ok"))
            ui.onEvent(ChatEvent.ToolCall("2", "read_file", "{}"))
            ui.onEvent(ChatEvent.Done)
            val m = ui.messages.last()
            Triple(m.thoughts.size, m.tools.count { it.expanded }, m.turnStats?.steps)
        }
        // «Всё»: мысли на экране + все 2 инструмента раскрыты.
        assertEquals(Triple(1, 2, 2), results[0])
        // «Окно»: мысли на экране, инструменты свёрнуты после Done.
        assertEquals(Triple(1, 0, 2), results[1])
        // «Тишина»: ни мыслей, ни раскрытых инструментов — только ответ.
        assertEquals(Triple(0, 0, 2), results[2])
        assertEquals("режимы обязаны давать разные картинки", 3, results.toSet().size)
    }
}
