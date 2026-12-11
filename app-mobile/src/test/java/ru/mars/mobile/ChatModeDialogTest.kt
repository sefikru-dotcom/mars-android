package ru.mars.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Строки диалога «Режим чата» (волна 40-C).
 *
 * Проверяется главное свойство диалога: три режима обязаны отличаться не только
 * именами — каждая строка несёт своё описание «что я увижу», и выбран ровно
 * один. Здесь же закреплены подписи режимов: если кто-то снова сделает их
 * одинаковыми, тест покраснеет раньше, чем владелец откроет чат.
 */
class ChatModeDialogTest {

    @Test
    fun `dialog lists all three modes in cycle order`() {
        val rows = ChatModeDialog.rows(ActivityDisplayMode.STREAM_WINDOW)
        assertEquals(
            listOf(
                ActivityDisplayMode.STREAM_FULL,
                ActivityDisplayMode.STREAM_WINDOW,
                ActivityDisplayMode.STREAM_QUIET,
            ),
            rows.map { it.mode },
        )
    }

    @Test
    fun `exactly one row is selected and it is the current mode`() {
        for (mode in ActivityDisplayMode.values()) {
            val rows = ChatModeDialog.rows(mode)
            assertEquals("выбран обязан быть ровно один режим", 1, rows.count { it.selected })
            assertEquals(mode, rows.first { it.selected }.mode)
        }
    }

    @Test
    fun `labels match the header chip labels`() {
        val rows = ChatModeDialog.rows(ActivityDisplayMode.STREAM_FULL)
        assertEquals(listOf("Всё", "Окно", "Тишина"), rows.map { it.label })
    }

    @Test
    fun `every row carries a description that explains what the user sees`() {
        val rows = ChatModeDialog.rows(ActivityDisplayMode.STREAM_WINDOW)
        assertTrue("у каждого режима своё описание", rows.all { it.description.isNotBlank() })
        assertEquals("описания обязаны различаться", 3, rows.map { it.description }.toSet().size)
    }

    @Test
    fun `descriptions are single-line and mention the mode's core idea`() {
        val byMode = ChatModeDialog.rows(ActivityDisplayMode.STREAM_WINDOW).associateBy { it.mode }
        assertTrue(
            "«Всё» — про раскрытые инструменты с результатом",
            byMode.getValue(ActivityDisplayMode.STREAM_FULL).description.contains("инструмент"),
        )
        assertTrue(
            "«Окно» — про бегущий шаг",
            byMode.getValue(ActivityDisplayMode.STREAM_WINDOW).description.contains("бегущий"),
        )
        assertTrue(
            "«Тишина» — про «только ответ»",
            byMode.getValue(ActivityDisplayMode.STREAM_QUIET).description.contains("ответ"),
        )
    }

    @Test
    fun `no description exceeds a single readable line`() {
        for (mode in ActivityDisplayMode.values()) {
            assertTrue(
                "описание режима «${mode.label}» должно читаться одной строкой: ${mode.description}",
                mode.description.length <= 64,
            )
        }
    }

    @Test
    fun `dialog header and close button have stable russian labels`() {
        assertEquals("Режим чата", ChatModeDialog.TITLE)
        assertEquals("Закрыть", ChatModeDialog.CLOSE_LABEL)
        assertFalse(ChatModeDialog.SUBTITLE.isBlank())
    }

    @Test
    fun `selection exposes the current description for the chip tooltip`() {
        val storage = object : ActivityModeStorage {
            var saved: ActivityDisplayMode? = null
            override fun load(): ActivityDisplayMode = saved ?: ActivityDisplayMode.DEFAULT
            override fun save(mode: ActivityDisplayMode) { saved = mode }
        }
        val selection = ActivityModeSelection(storage)
        assertEquals(ActivityDisplayMode.STREAM_WINDOW.description, selection.buttonDescription())
        selection.select(ActivityDisplayMode.STREAM_QUIET)
        assertEquals(ActivityDisplayMode.STREAM_QUIET.description, selection.buttonDescription())
        assertEquals("Тишина", selection.buttonLabel())
    }
}
