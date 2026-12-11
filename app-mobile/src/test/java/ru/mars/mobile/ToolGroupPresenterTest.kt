package ru.mars.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A16: свёртка набора вызовов инструментов в одну строку-сводку.
 *
 * Правила, которые здесь закреплены:
 *  - один вызов и пустой список группой НЕ считаются (карточка рисуется как раньше);
 *  - два и более — группа; в свёрнутом виде [ToolGroupModel.cards] ПУСТ, чтобы
 *    Activity не строила дочерние вью впустую;
 *  - ручное переопределение перебивает режим активности в обе стороны;
 *  - текст сводки согласуется по-русски, включая ловушку 11-14.
 */
class ToolGroupPresenterTest {

    private fun tools(count: Int, withResult: Boolean = true): List<ToolExecution> =
        (1..count).map { i ->
            ToolExecution(
                id = "t$i",
                name = "run_command_$i",
                arguments = "{\"cmd\":\"echo $i\"}",
                result = if (withResult) "ok" else null,
            )
        }

    @Test
    fun `empty list is not a group`() {
        val model = ToolGroupPresenter.model(emptyList())
        assertEquals(ToolGroupState.NONE, model.state)
        assertFalse(model.showsSummary)
        assertFalse(model.showsCards)
        assertNull(model.iconToolName)
    }

    @Test
    fun `single tool is not a group and keeps its card`() {
        val model = ToolGroupPresenter.model(tools(1))
        assertEquals(ToolGroupState.NONE, model.state)
        assertFalse(model.showsSummary)
        assertTrue(model.showsCards)
        assertEquals(1, model.cards.size)
    }

    @Test
    fun `two tools collapse by default outside stream full`() {
        val model = ToolGroupPresenter.model(
            tools = tools(2),
            mode = ActivityDisplayMode.STREAM_QUIET,
        )
        assertEquals(ToolGroupState.COLLAPSED, model.state)
        assertTrue(model.showsSummary)
        assertFalse(model.showsCards)
        assertTrue("свёрнутая группа не должна нести карточки", model.cards.isEmpty())
    }

    @Test
    fun `stream full expands the group by itself`() {
        val model = ToolGroupPresenter.model(
            tools = tools(6),
            mode = ActivityDisplayMode.STREAM_FULL,
        )
        assertEquals(ToolGroupState.EXPANDED, model.state)
        assertEquals(6, model.cards.size)
    }

    @Test
    fun `manual collapse overrides stream full`() {
        val model = ToolGroupPresenter.model(
            tools = tools(6),
            mode = ActivityDisplayMode.STREAM_FULL,
            manualExpanded = false,
        )
        assertEquals(ToolGroupState.COLLAPSED, model.state)
        assertTrue(model.cards.isEmpty())
    }

    @Test
    fun `manual expand overrides quiet mode`() {
        val model = ToolGroupPresenter.model(
            tools = tools(6),
            mode = ActivityDisplayMode.STREAM_QUIET,
            manualExpanded = true,
        )
        assertEquals(ToolGroupState.EXPANDED, model.state)
        assertEquals(6, model.cards.size)
    }

    @Test
    fun `unfinished tool marks the group as running`() {
        val model = ToolGroupPresenter.model(tools(3, withResult = false))
        assertTrue(model.summary.contains(ToolGroupPresenter.RUNNING_SUFFIX))
    }

    @Test
    fun `finished group reports done`() {
        val model = ToolGroupPresenter.model(tools(3))
        assertTrue(model.summary.contains(ToolGroupPresenter.DONE_SUFFIX))
    }

    @Test
    fun `running turn keeps suffix even when results exist`() {
        val model = ToolGroupPresenter.model(tools(2), turnRunning = true)
        assertTrue(model.summary.contains(ToolGroupPresenter.RUNNING_SUFFIX))
    }

    @Test
    fun `summary and description carry the count`() {
        val model = ToolGroupPresenter.model(tools(12))
        assertTrue(model.summary.startsWith("12 "))
        assertTrue(model.summaryDescription.contains("12"))
    }

    @Test
    fun `plural handles the 11 to 14 trap`() {
        assertEquals("инструмент", ToolGroupPresenter.plural(1))
        assertEquals("инструмента", ToolGroupPresenter.plural(3))
        assertEquals("инструментов", ToolGroupPresenter.plural(6))
        assertEquals("инструментов", ToolGroupPresenter.plural(11))
        assertEquals("инструментов", ToolGroupPresenter.plural(12))
        assertEquals("инструментов", ToolGroupPresenter.plural(14))
        assertEquals("инструмент", ToolGroupPresenter.plural(21))
        assertEquals("инструмента", ToolGroupPresenter.plural(22))
    }

    @Test
    fun `summary carries no emoji or typographic glyphs`() {
        val text = ToolGroupPresenter.summaryText(3, running = false)
        // Разрешены: ASCII, кириллица, пробел и разделитель «·» из макета сводки.
        val offenders = text.filter { ch ->
            ch.code >= 128 &&
                ch !in 'А'..'я' && ch != 'ё' && ch != 'Ё' && ch != '·'
        }
        assertTrue("в сводке не должно быть эмодзи и глифов, найдено: $offenders", offenders.isEmpty())
    }

    @Test
    fun `collapsed group does not expose cards`() {
        val model = ToolGroupPresenter.model(tools(10), mode = ActivityDisplayMode.STREAM_QUIET)
        assertTrue(model.cards.isEmpty())
        assertFalse(model.chevronExpanded)
    }

    // --- волна 40-C: три режима как разные способы чтения ----------------------

    @Test
    fun `quiet mode hides the group entirely while the turn runs`() {
        val model = ToolGroupPresenter.model(
            tools = tools(3, withResult = false),
            mode = ActivityDisplayMode.STREAM_QUIET,
            turnRunning = true,
        )
        assertEquals(ToolGroupModel.HIDDEN, model)
        assertFalse("в «Тишине» во время хода нет ни сводки, ни карточек", model.showsSummary || model.showsCards)
    }

    @Test
    fun `quiet mode shows a one-line result plate after the turn`() {
        val model = ToolGroupPresenter.model(
            tools = tools(12),
            mode = ActivityDisplayMode.STREAM_QUIET,
            stats = TurnStats(steps = 12, durationSec = 41),
        )
        assertTrue(model.showsSummary)
        assertFalse("строка-итог свёрнута, карточки не строятся", model.showsCards)
        assertEquals("12 шагов · 41с", model.summary)
    }

    @Test
    fun `quiet result plate opens on a manual tap`() {
        val model = ToolGroupPresenter.model(
            tools = tools(4),
            mode = ActivityDisplayMode.STREAM_QUIET,
            manualExpanded = true,
            stats = TurnStats(steps = 4, durationSec = 9),
        )
        assertEquals(ToolGroupState.EXPANDED, model.state)
        assertEquals(4, model.cards.size)
        assertEquals("4 шага · 9с", model.summary)
    }

    @Test
    fun `quiet summary degrades to steps only without a duration`() {
        val model = ToolGroupPresenter.model(tools(5), mode = ActivityDisplayMode.STREAM_QUIET)
        assertEquals("5 шагов", model.summary)
    }

    @Test
    fun `window mode names the running tool in the summary`() {
        val model = ToolGroupPresenter.model(
            tools = tools(2) + ToolExecution("run", "read_file", "{\"path\":\"x\"}", result = null),
            mode = ActivityDisplayMode.STREAM_WINDOW,
        )
        assertTrue("сводка обязана называть бегущий инструмент: ${model.summary}", model.summary.contains("read_file"))
        assertTrue(model.summary.contains(ToolGroupPresenter.RUNNING_SUFFIX))
        assertEquals("read_file", model.runningToolName)
        assertTrue("в «Окне» раскрыт ровно текущий шаг", model.showsCards)
        assertEquals("и только он", 1, model.cards.size)
        assertEquals("read_file", model.cards.single().name)
    }

    @Test
    fun `window mode shows no cards once the turn is done`() {
        val model = ToolGroupPresenter.model(tools(3), mode = ActivityDisplayMode.STREAM_WINDOW)
        assertFalse("завершённый ход в «Окне» — только сводка", model.showsCards)
        assertTrue(model.cards.isEmpty())
    }

    @Test
    fun `manual collapse in window mode hides the live card too`() {
        val model = ToolGroupPresenter.model(
            tools = tools(2) + ToolExecution("run", "read_file", "{}", result = null),
            mode = ActivityDisplayMode.STREAM_WINDOW,
            manualExpanded = false,
        )
        assertFalse(model.showsCards)
        assertTrue(model.cards.isEmpty())
    }

    @Test
    fun `window summary has no tool name once everything is done`() {
        val model = ToolGroupPresenter.model(tools(3), mode = ActivityDisplayMode.STREAM_WINDOW)
        assertEquals("3 инструмента · Готово", model.summary)
        assertEquals(null, model.runningToolName)
    }

    @Test
    fun `full mode keeps every card and names the running tool`() {
        val model = ToolGroupPresenter.model(
            tools = tools(2) + ToolExecution("run", "read_file", "{}", result = null),
            mode = ActivityDisplayMode.STREAM_FULL,
        )
        assertEquals(ToolGroupState.EXPANDED, model.state)
        assertEquals(3, model.cards.size)
        assertEquals("read_file", model.runningToolName)
    }

    @Test
    fun `quiet mode hides even a single tool while the turn runs`() {
        val model = ToolGroupPresenter.model(
            tools = tools(1, withResult = false),
            mode = ActivityDisplayMode.STREAM_QUIET,
            turnRunning = true,
        )
        assertEquals(ToolGroupModel.HIDDEN, model)
    }

    @Test
    fun `quiet mode shows the result plate for a single finished tool`() {
        val model = ToolGroupPresenter.model(tools(1), mode = ActivityDisplayMode.STREAM_QUIET)
        assertTrue(model.showsSummary)
        assertFalse(model.showsCards)
        assertEquals("1 шаг", model.summary)
    }

    @Test
    fun `the same tool set renders three different groups`() {
        val set = tools(2) + ToolExecution("run", "read_file", "{}", result = null)
        val full = ToolGroupPresenter.model(set, ActivityDisplayMode.STREAM_FULL)
        val window = ToolGroupPresenter.model(set, ActivityDisplayMode.STREAM_WINDOW)
        val quiet = ToolGroupPresenter.model(set, ActivityDisplayMode.STREAM_QUIET)
        // «Всё» — раскрыто всё, «Окно» — сводка + живой текущий шаг,
        // «Тишина» (ход идёт) — ничего.
        assertTrue(full.cards.size == 3 && full.state == ToolGroupState.EXPANDED)
        assertTrue(window.cards.size == 1 && window.showsSummary)
        assertEquals(ToolGroupModel.HIDDEN, quiet)
        val shapes = setOf(
            Triple(full.state, full.cards.size, full.summary),
            Triple(window.state, window.cards.size, window.summary),
        )
        assertEquals("режимы не должны давать одинаковые группы", 2, shapes.size)
    }
}
