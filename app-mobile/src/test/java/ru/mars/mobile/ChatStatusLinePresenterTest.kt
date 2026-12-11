package ru.mars.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Статусная строка режимов чтения (волна 40-C).
 *
 * Жалоба владельца была именно про это: «всё / окно / тишина однотипны и разницы
 * практически нет». Здесь по пунктам закреплено, ЧЕМ строки отличаются на каждом
 * длинном ответе: «Всё» — счётчики, «Окно» — только фаза, «Тишина» — только
 * «работаю» и итог.
 */
class ChatStatusLinePresenterTest {

    private fun typing(
        mode: ActivityDisplayMode,
        phase: String? = "tool",
        todoLine: String? = null,
        steps: Int = 7,
        elapsed: Long? = 12,
        contextPercent: Int? = 25,
    ) = ChatStatusInput(
        mode = mode,
        status = ChatStatus.TYPING,
        phase = phase,
        todoLine = todoLine,
        stepsSoFar = steps,
        elapsedSec = elapsed,
        contextPercent = contextPercent,
    )

    // --- «Всё»: подробно ------------------------------------------------------

    @Test
    fun `full mode shows phase with step time and context counters`() {
        assertEquals(
            "Выполняет команду… · 7 шагов · 12с · контекст 25%",
            ChatStatusLinePresenter.line(typing(ActivityDisplayMode.STREAM_FULL)),
        )
    }

    @Test
    fun `full mode omits counters the server never reported`() {
        val line = ChatStatusLinePresenter.line(
            typing(ActivityDisplayMode.STREAM_FULL, steps = 0, elapsed = null, contextPercent = null),
        )
        assertEquals("Выполняет команду…", line)
    }

    @Test
    fun `full mode prefers the todo board line`() {
        val line = ChatStatusLinePresenter.line(
            typing(ActivityDisplayMode.STREAM_FULL, todoLine = "Задачи: 2/5 — Собираю APK"),
        )
        assertEquals("Задачи: 2/5 — Собираю APK", line)
    }

    // --- «Окно»: только фаза --------------------------------------------------

    @Test
    fun `window mode shows the phase without any counters`() {
        assertEquals(
            "Марс: Выполняет команду…",
            ChatStatusLinePresenter.line(typing(ActivityDisplayMode.STREAM_WINDOW)),
        )
    }

    @Test
    fun `window mode falls back to the typing label without a phase`() {
        assertEquals(
            ChatStatusLinePresenter.TYPING_LABEL,
            ChatStatusLinePresenter.line(typing(ActivityDisplayMode.STREAM_WINDOW, phase = null)),
        )
    }

    @Test
    fun `window mode ignores the todo board`() {
        val line = ChatStatusLinePresenter.line(
            typing(ActivityDisplayMode.STREAM_WINDOW, todoLine = "Задачи: 2/5 — Собираю APK"),
        )
        assertFalse("счётчики задач — подробность режима «Всё»", line.contains("Задачи"))
    }

    // --- «Тишина»: только «работаю» -------------------------------------------

    @Test
    fun `quiet mode shows the bare running label during a turn`() {
        assertEquals(
            ChatModePolicy.QUIET_RUNNING_STATUS,
            ChatStatusLinePresenter.line(typing(ActivityDisplayMode.STREAM_QUIET)),
        )
    }

    @Test
    fun `quiet mode never leaks phase steps or context`() {
        val line = ChatStatusLinePresenter.line(typing(ActivityDisplayMode.STREAM_QUIET))
        assertFalse(line.contains("Выполняет"))
        assertFalse(line.contains("шаг"))
        assertFalse(line.contains("контекст"))
    }

    @Test
    fun `quiet mode leaves the status line empty after a finished turn`() {
        val line = ChatStatusLinePresenter.line(
            ChatStatusInput(
                mode = ActivityDisplayMode.STREAM_QUIET,
                status = ChatStatus.RECEIVED,
                lastTurnStats = TurnStats(steps = 12, durationSec = 41),
            ),
        )
        assertEquals("в «Тишине» итог живёт в карточке, а не в статусной строке", "", line)
    }

    @Test
    fun `quiet mode surfaces errors in any case`() {
        val line = ChatStatusLinePresenter.line(
            ChatStatusInput(
                mode = ActivityDisplayMode.STREAM_QUIET,
                status = ChatStatus.RECEIVED,
                lastTurnFailed = true,
            ),
        )
        assertEquals(ChatStatusLinePresenter.ERROR_LABEL, line)
    }

    // --- три режима дают три РАЗНЫЕ строки -------------------------------------

    @Test
    fun `the same turn renders three different status lines`() {
        val lines = ActivityDisplayMode.values().map {
            ChatStatusLinePresenter.line(typing(it))
        }
        assertEquals("режимы не должны давать одинаковых строк: $lines", 3, lines.toSet().size)
    }

    // --- действие человека сильнее режима --------------------------------------

    @Test
    fun `attention is shown in every mode including quiet`() {
        for (mode in ActivityDisplayMode.values()) {
            val line = ChatStatusLinePresenter.line(
                ChatStatusInput(
                    mode = mode,
                    status = ChatStatus.RECEIVED,
                    attentionLine = "Ожидает подтверждения",
                ),
            )
            assertEquals("подтверждение нельзя спрятать режимом", "Ожидает подтверждения", line)
        }
    }

    @Test
    fun `pending queued message is shown in every mode`() {
        for (mode in ActivityDisplayMode.values()) {
            val line = ChatStatusLinePresenter.line(
                ChatStatusInput(mode = mode, status = ChatStatus.RECEIVED, hasPendingUserMessage = true),
            )
            assertEquals(ChatStatusLinePresenter.PENDING_QUEUE_LABEL, line)
        }
    }

    // --- фазы -----------------------------------------------------------------

    @Test
    fun `phase text is humanized`() {
        assertEquals("Выполняет команду…", ChatStatusLinePresenter.phaseText("tool_call"))
        assertEquals("Выполняет команду…", ChatStatusLinePresenter.phaseText("command"))
        assertEquals("Анализирует задачу…", ChatStatusLinePresenter.phaseText("thinking"))
        assertEquals("Анализирует задачу…", ChatStatusLinePresenter.phaseText("reasoning"))
        assertEquals("Иная фаза", ChatStatusLinePresenter.phaseText("Иная фаза"))
    }

    @Test
    fun `detail line keeps a stable order of counters`() {
        val line = ChatStatusLinePresenter.detailRunningLine(typing(ActivityDisplayMode.STREAM_FULL))
        val steps = line.indexOf("шаг")
        val time = line.indexOf("12с")
        val context = line.indexOf("контекст")
        assertTrue("шаги идут до времени", steps < time)
        assertTrue("время идёт до контекста", time < context)
    }

    // --- завершённый ход в «Всё» тоже отчитывается -----------------------------

    @Test
    fun `full mode reports step summary after a finished turn`() {
        val line = ChatStatusLinePresenter.line(
            ChatStatusInput(
                mode = ActivityDisplayMode.STREAM_FULL,
                status = ChatStatus.RECEIVED,
                lastTurnStats = TurnStats(steps = 12, durationSec = 41),
            ),
        )
        assertTrue(line.contains("Ответ получен"))
        assertTrue(line.contains("12 шагов · 41с"))
    }

    @Test
    fun `window mode does not repeat the step summary in the status line`() {
        val line = ChatStatusLinePresenter.line(
            ChatStatusInput(
                mode = ActivityDisplayMode.STREAM_WINDOW,
                status = ChatStatus.RECEIVED,
                lastTurnStats = TurnStats(steps = 12, durationSec = 41),
            ),
        )
        assertEquals(ChatStatusLinePresenter.RECEIVED_LABEL, line)
    }
}
