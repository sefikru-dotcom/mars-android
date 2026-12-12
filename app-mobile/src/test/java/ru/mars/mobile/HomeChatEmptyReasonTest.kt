package ru.mars.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mars.network.model.ActiveTurnInfo
import ru.mars.network.model.SessionItem

/**
 * Блок «Чат» на главной обязан называть причину пустоты.
 *
 * Дефект из кадров волны 41 (`00_hub` в офлайне): на главной написано
 * «Диалогов пока нет — начните новый чат», хотя сеть недоступна и список
 * вообще не загружался. Пользователь делает вывод, что диалоги пропали.
 *
 * `SessionRepository.getSessions` на неудачном HTTP честно возвращает пустой
 * список, а не исключение, поэтому «пусто» и «не загрузилось» различаются
 * ТОЛЬКО на уровне экрана: факт неудачи загрузки передаётся в политику явно.
 */
class HomeChatEmptyReasonTest {

    private fun session(id: String, title: String? = "Диалог") = SessionItem(
        id = id,
        title = title,
        updatedAt = "2026-12-11T10:00:00+00:00",
        activeTurn = ActiveTurnInfo(),
    )

    @Test
    fun `офлайн без данных говорит о связи, а не о пустоте`() {
        val block = HomeChatPolicy.block(
            sessions = emptyList(),
            loadState = HomeChatPolicy.LoadState.FAILED,
        )
        assertEquals(HomeChatPolicy.EMPTY_OFFLINE, block.emptyText)
        assertNotEquals(
            "Текст о пустоте в офлайне — ложь: список не загружен",
            HomeChatPolicy.EMPTY_NO_SESSIONS,
            block.emptyText,
        )
    }

    @Test
    fun `онлайн без данных говорит, что диалогов нет`() {
        val block = HomeChatPolicy.block(
            sessions = emptyList(),
            loadState = HomeChatPolicy.LoadState.LOADED,
        )
        assertEquals(HomeChatPolicy.EMPTY_NO_SESSIONS, block.emptyText)
    }

    @Test
    fun `пока идёт загрузка, экран не утверждает пустоту`() {
        val block = HomeChatPolicy.block(
            sessions = emptyList(),
            loadState = HomeChatPolicy.LoadState.LOADING,
        )
        assertEquals(HomeChatPolicy.EMPTY_LOADING, block.emptyText)
    }

    @Test
    fun `есть строки — причины не нужны`() {
        val block = HomeChatPolicy.block(
            sessions = listOf(session("a")),
            loadState = HomeChatPolicy.LoadState.LOADED,
        )
        assertTrue("Строки на месте", block.rows.isNotEmpty())
        assertEquals("", block.emptyText)
    }

    @Test
    fun `офлайн с кэшем показывает строки и не жалуется`() {
        // Данные из офлайн-кэша — законный снимок: пустого текста быть не должно,
        // даже если свежая загрузка не удалась.
        val block = HomeChatPolicy.block(
            sessions = listOf(session("a"), session("b")),
            loadState = HomeChatPolicy.LoadState.FAILED,
        )
        assertEquals(2, block.rows.size)
        assertEquals("", block.emptyText)
        assertFalse(block.emptyText.isNotEmpty())
    }

    @Test
    fun `текст причины не пуст ни в одном состоянии без данных`() {
        HomeChatPolicy.LoadState.entries.forEach { state ->
            val block = HomeChatPolicy.block(emptyList(), loadState = state)
            assertTrue(
                "Состояние $state обязано объяснить пустоту словами",
                block.emptyText.isNotBlank(),
            )
        }
    }
}
