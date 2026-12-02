package ru.mars.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mars.network.model.ChatEvent

/**
 * Тесты разбиения хода на самостоятельные сообщения по кадру `interim_assistant`
 * ([InterimSegmentPolicy] + [ChatUiState.applySegmentBoundary]).
 *
 * Гарантии (жалоба владельца «сообщения приходят одним полотном»):
 *  - реплика агента после работы инструментов открывает НОВЫЙ пузырь, а не
 *    дописывается в тот, где уже есть текст/действия;
 *  - кадр-маркер (`already_streamed`) закрывает пузырь и не дублирует текст;
 *  - пустой пузырь не плодит пустые карточки;
 *  - без границ поведение прежнее: дельты собираются в один ответ.
 */
class InterimSegmentPolicyTest {

    private fun busyBubble() = ChatMessage(
        role = "assistant",
        text = "Смотрю файлы.",
        status = MessageStatus.STREAMING,
    )

    // --- чистая политика ---------------------------------------------------------

    @Test
    fun `empty bubble is reused instead of opening an empty card`() {
        assertEquals(
            InterimSegmentPolicy.Decision.RESTART_EMPTY,
            InterimSegmentPolicy.onInterimFrame(bubbleHasContent = false, markerFrame = false),
        )
    }

    @Test
    fun `contentful bubble splits on both the text frame and the marker`() {
        assertEquals(
            InterimSegmentPolicy.Decision.START_NEW_BUBBLE,
            InterimSegmentPolicy.onInterimFrame(bubbleHasContent = true, markerFrame = false),
        )
        assertEquals(
            InterimSegmentPolicy.Decision.START_NEW_BUBBLE,
            InterimSegmentPolicy.onInterimFrame(bubbleHasContent = true, markerFrame = true),
        )
    }

    @Test
    fun `thoughts alone count as content so tool-only work does not swallow the next reply`() {
        assertTrue(InterimSegmentPolicy.hasContent(ChatMessage(role = "assistant", thoughts = listOf("думаю"))))
        assertTrue(InterimSegmentPolicy.hasContent(ChatMessage(role = "assistant", tools = listOf(ToolExecution("1", "terminal", "ls")))))
        assertFalse(InterimSegmentPolicy.hasContent(ChatMessage(role = "assistant")))
    }

    // --- состояние транскрипта ---------------------------------------------------

    @Test
    fun `interim frame after tool work opens a separate autonomous message`() {
        val state = ChatUiState()
        state.begin("проверь сборку")

        // Первая реплика агента и её работа.
        state.onEvent(ChatEvent.Chunk("Смотрю конфиг."))
        state.onEvent(ChatEvent.ToolCall("1", "read_file", "{}"))
        state.onEvent(ChatEvent.ToolResult("1", "read_file", "ok"))

        // Промежуточная реплика с текстом — граница: новый пузырь.
        state.onEvent(ChatEvent.Chunk("Нашёл причину.", breaksSegment = true))

        val bubbleOne = state.messages[1]
        val bubbleTwo = state.messages[2]
        assertEquals("Смотрю конфиг.", bubbleOne.text)
        assertEquals("Нашёл причину.", bubbleTwo.text)
        assertEquals("первый пузырь завершён как самостоятельное сообщение", MessageStatus.COMPLETE, bubbleOne.status)
        assertEquals(MessageStatus.STREAMING, bubbleTwo.status)
        assertEquals("действия остались у своей реплики", 1, bubbleOne.tools.size)
        assertTrue(bubbleTwo.tools.isEmpty())
    }

    @Test
    fun `marker frame closes the bubble and never duplicates the text`() {
        val state = ChatUiState()
        state.begin("проверь сборку")
        // Текст реплики пришёл дельтами, затем кадр-маркер already_streamed.
        state.onEvent(ChatEvent.Chunk("Готово."))
        state.onEvent(ChatEvent.Chunk("", breaksSegment = true, alreadyStreamed = true))

        // Маркер открыл следующий пузырь, но сам ничего не дописал.
        assertEquals("user + два assistant", 3, state.messages.size)
        assertEquals("Готово.", state.messages[1].text)
        assertEquals("", state.messages[2].text)
    }

    @Test
    fun `empty bubble does not create a second card`() {
        val state = ChatUiState()
        state.begin("привет")
        // Граница при пустом пузыре: новый пузырь не открывается.
        state.onEvent(ChatEvent.Chunk("", breaksSegment = true, alreadyStreamed = true))
        assertEquals("user + один assistant", 2, state.messages.size)
        state.onEvent(ChatEvent.Chunk("ответ"))
        assertEquals("ответ", state.messages[1].text)
    }

    @Test
    fun `plain chunks without a boundary still accumulate in one answer`() {
        val state = ChatUiState()
        state.begin("привет")
        state.onEvent(ChatEvent.Chunk("При"))
        state.onEvent(ChatEvent.Chunk("вет"))
        assertEquals(2, state.messages.size)
        assertEquals("Привет", state.messages[1].text)
    }

    @Test
    fun `done completes the last bubble only`() {
        val state = ChatUiState()
        state.begin("привет")
        state.onEvent(ChatEvent.Chunk("первая"))
        state.onEvent(ChatEvent.Chunk("вторая", breaksSegment = true))
        state.onEvent(ChatEvent.Done)
        assertEquals(MessageStatus.COMPLETE, state.messages[1].status)
        assertEquals(MessageStatus.COMPLETE, state.messages[2].status)
        assertEquals(ChatStatus.RECEIVED, state.status)
    }
}
