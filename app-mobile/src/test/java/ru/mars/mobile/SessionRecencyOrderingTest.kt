package ru.mars.mobile

import org.junit.Assert.assertEquals
import org.junit.Test
import ru.mars.network.model.ActiveTurnInfo
import ru.mars.network.model.SessionItem

/**
 * Свежесть диалога сравнивается ПО ВРЕМЕНИ, а не посимвольно.
 *
 * Сервер отдаёт `updated_at` в двух формах одновременно: epoch-число (`1791921277.8`)
 * и строка ISO (`2026-12-08T19:00:00+00:00`). Строковое сравнение между ними
 * бессмысленно: `'2' > '1'`, поэтому ЛЮБАЯ ISO-дата «новее» любого epoch-значения,
 * даже если это диалог из 2021 года. На хабе это выражается в том, что карточка
 * «Продолжить» ведёт в случайный старый диалог, а в списке поднимаются не те строки.
 *
 * Контракт: порядок определяется разобранным временем
 * ([MessageTimePolicy.parseServerTimestamp]); при отсутствии обеих дат строка
 * считается самой старой.
 */
class SessionRecencyOrderingTest {

    private fun session(id: String, updatedAt: String?, createdAt: String? = null) =
        SessionItem(id = id, title = id, updatedAt = updatedAt, createdAt = createdAt, activeTurn = ActiveTurnInfo())

    @Test
    fun `свежий epoch-диалог новее старой ISO-даты`() {
        // 2026-12-09 15:00 по Москве = 1765285200 epoch-секунд.
        val old = session("old", updatedAt = "2021-01-01T00:00:00+00:00")
        val fresh = session("fresh", updatedAt = "1765285200")
        val decision = HomeHubPolicy.decide(
            HomeHubInput(sessions = listOf(old, fresh), currentTrack = null, isPlaying = false)
        )
        assertEquals(
            "последним должен стать СВЕЖИЙ epoch-диалог, а не свежая по символам ISO-дата",
            HomeAction.OpenChat("fresh"),
            decision.nowCard?.action,
        )
    }

    @Test
    fun `свежая ISO-дата новее старого epoch-диалога`() {
        val old = session("old", updatedAt = "1609459200") // 2021-01-01
        val fresh = session("fresh", updatedAt = "2026-12-09T12:00:00+00:00")
        val decision = HomeHubPolicy.decide(
            HomeHubInput(sessions = listOf(old, fresh), currentTrack = null, isPlaying = false)
        )
        assertEquals(HomeAction.OpenChat("fresh"), decision.nowCard?.action)
    }

    @Test
    fun `диалог без даты уходит в конец, а не занимает первое место`() {
        val undated = session("undated", updatedAt = null, createdAt = null)
        val dated = session("dated", updatedAt = "2021-01-01T00:00:00+00:00")
        val decision = HomeHubPolicy.decide(
            HomeHubInput(sessions = listOf(undated, dated), currentTrack = null, isPlaying = false)
        )
        assertEquals(
            "диалог с датой обязан обгонять диалог без даты",
            HomeAction.OpenChat("dated"),
            decision.nowCard?.action,
        )
    }

    @Test
    fun `дерево списка сортирует корни и детей по времени`() {
        val parent = SessionItem(id = "p", title = "p", updatedAt = "2021-01-01T00:00:00+00:00")
        val childOld = SessionItem(
            id = "c-old", title = "c-old", updatedAt = "2021-02-01T00:00:00+00:00", parentSessionId = "p",
        )
        val childFresh = SessionItem(
            id = "c-fresh", title = "c-fresh", updatedAt = "1765285200", parentSessionId = "p",
        )
        val collapsed = SessionTreePolicy.tree(listOf(parent, childOld, childFresh))
        assertEquals(
            "родитель свёрнут — детей не видно",
            listOf("p"),
            SessionTreePolicy.visibleRows(collapsed).map { it.session.id },
        )
        val expanded = SessionTreePolicy.tree(
            listOf(parent, childOld, childFresh),
            expandedParents = setOf("p"),
        )
        assertEquals(
            "свежий ребёнок обязан идти первым внутри родителя",
            listOf("p", "c-fresh", "c-old"),
            SessionTreePolicy.visibleRows(expanded).map { it.session.id },
        )
    }
}
