package ru.mars.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test
import ru.mars.network.model.ActiveTurnInfo
import ru.mars.network.model.SessionItem

/**
 * «Живой» диалог — по признаку хода, а не по непустому объекту `activeTurn`.
 *
 * `ActiveTurnInfo` объявлен с дефолтом и поэтому не бывает null: проверка
 * `activeTurn != null` истинна всегда. Симптом на экране задач — открывался
 * todo-снимок произвольного первого диалога вместо идущего хода.
 */
class LiveSessionPickTest {

    private fun session(id: String, turn: ActiveTurnInfo = ActiveTurnInfo()) =
        SessionItem(id = id, title = id, activeTurn = turn)

    @Test
    fun `пустой activeTurn не считается живым`() {
        assertFalse(
            "снимок по умолчанию — не живой ход; именно на этом ломался `!= null`",
            LiveSessionPick.isLive(session("plain")),
        )
    }

    @Test
    fun `streaming и reattach считаются живыми`() {
        assertTrue(LiveSessionPick.isLive(session("s", ActiveTurnInfo(activeStreamId = "st-1"))))
        assertTrue(LiveSessionPick.isLive(session("s", ActiveTurnInfo(isStreaming = true))))
    }

    @Test
    fun `выбирается первая ЖИВАЯ сессия, а не первая в списке`() {
        val sessions = listOf(
            session("first"),
            session("second", ActiveTurnInfo(activeStreamId = "st-2", isStreaming = true)),
            session("third"),
        )
        assertEquals("second", LiveSessionPick.pick(sessions)?.id)
    }

    @Test
    fun `без живых берётся первая строка`() {
        val sessions = listOf(session("a"), session("b"))
        assertEquals("a", LiveSessionPick.pick(sessions)?.id)
    }

    @Test
    fun `пустой список даёт null`() {
        assertNull(LiveSessionPick.pick(emptyList()))
    }
}
