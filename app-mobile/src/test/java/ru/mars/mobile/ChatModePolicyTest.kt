package ru.mars.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Политика режимов чтения (волна 40-C): три режима обязаны быть РЕАЛЬНО
 * разными. Тесты фиксируют каждое различие по отдельности, чтобы «снова стали
 * одинаковыми» ловилось сразу, а не на глаз владельца.
 */
class ChatModePolicyTest {

    private fun tool(result: String? = null) =
        ToolExecution(id = "1", name = "read_file", arguments = "{}", result = result)

    // --- мысли -----------------------------------------------------------------

    @Test
    fun `only full mode auto expands thoughts`() {
        assertTrue(ChatModePolicy.thoughtsAutoExpanded(ActivityDisplayMode.STREAM_FULL))
        assertFalse(ChatModePolicy.thoughtsAutoExpanded(ActivityDisplayMode.STREAM_WINDOW))
        assertFalse(ChatModePolicy.thoughtsAutoExpanded(ActivityDisplayMode.STREAM_QUIET))
    }

    @Test
    fun `thoughts card disappears only in quiet mode`() {
        assertTrue(ChatModePolicy.thoughtsVisible(ActivityDisplayMode.STREAM_FULL))
        assertTrue(ChatModePolicy.thoughtsVisible(ActivityDisplayMode.STREAM_WINDOW))
        assertFalse(ChatModePolicy.thoughtsVisible(ActivityDisplayMode.STREAM_QUIET))
    }

    // --- карточки инструментов -------------------------------------------------

    @Test
    fun `full mode expands even finished tool`() {
        assertTrue(ChatModePolicy.toolExpanded(tool(result = "ok"), ActivityDisplayMode.STREAM_FULL))
    }

    @Test
    fun `window mode expands only the running tool`() {
        assertTrue(ChatModePolicy.toolExpanded(tool(result = null), ActivityDisplayMode.STREAM_WINDOW))
        assertFalse(ChatModePolicy.toolExpanded(tool(result = "ok"), ActivityDisplayMode.STREAM_WINDOW))
    }

    @Test
    fun `quiet mode never expands a tool`() {
        assertFalse(ChatModePolicy.toolExpanded(tool(result = null), ActivityDisplayMode.STREAM_QUIET))
        assertFalse(ChatModePolicy.toolExpanded(tool(result = "ok"), ActivityDisplayMode.STREAM_QUIET))
    }

    // --- группы инструментов ---------------------------------------------------

    @Test
    fun `only full mode expands the group`() {
        assertTrue(ChatModePolicy.toolGroupExpanded(ActivityDisplayMode.STREAM_FULL))
        assertFalse(ChatModePolicy.toolGroupExpanded(ActivityDisplayMode.STREAM_WINDOW))
        assertFalse(ChatModePolicy.toolGroupExpanded(ActivityDisplayMode.STREAM_QUIET))
    }

    @Test
    fun `quiet mode hides the group while the turn runs`() {
        assertFalse(ChatModePolicy.toolGroupVisible(ActivityDisplayMode.STREAM_QUIET, turnRunning = true))
        // Завершённый ход — строка-итог видна.
        assertTrue(ChatModePolicy.toolGroupVisible(ActivityDisplayMode.STREAM_QUIET, turnRunning = false))
    }

    @Test
    fun `full and window keep the group visible while the turn runs`() {
        for (mode in listOf(ActivityDisplayMode.STREAM_FULL, ActivityDisplayMode.STREAM_WINDOW)) {
            assertTrue("$mode должен показывать сводку во время хода", ChatModePolicy.toolGroupVisible(mode, true))
        }
    }

    // --- статусная строка -----------------------------------------------------

    @Test
    fun `status verbosity differs in every mode`() {
        assertEquals(
            ChatModePolicy.StatusVerbosity.DETAIL,
            ChatModePolicy.statusVerbosity(ActivityDisplayMode.STREAM_FULL),
        )
        assertEquals(
            ChatModePolicy.StatusVerbosity.PHASE,
            ChatModePolicy.statusVerbosity(ActivityDisplayMode.STREAM_WINDOW),
        )
        assertEquals(
            ChatModePolicy.StatusVerbosity.MINIMAL,
            ChatModePolicy.statusVerbosity(ActivityDisplayMode.STREAM_QUIET),
        )
    }

    @Test
    fun `three verbosities are three distinct values`() {
        val all = ActivityDisplayMode.values().map { ChatModePolicy.statusVerbosity(it) }
        assertEquals("каждый режим обязан иметь свою подробность статуса", 3, all.toSet().size)
    }

    // --- итог хода ------------------------------------------------------------

    @Test
    fun `steps summary carries count and duration`() {
        assertEquals("12 шагов · 41с", ChatModePolicy.stepsSummary(12, 41))
        assertEquals("1 шаг · 5с", ChatModePolicy.stepsSummary(1, 5))
        assertEquals("0 шагов · 0с", ChatModePolicy.stepsSummary(0, 0))
    }

    @Test
    fun `steps word handles the 11 to 14 trap`() {
        assertEquals("шаг", ChatModePolicy.stepsWord(1))
        assertEquals("шага", ChatModePolicy.stepsWord(2))
        assertEquals("шага", ChatModePolicy.stepsWord(4))
        assertEquals("шагов", ChatModePolicy.stepsWord(5))
        assertEquals("шагов", ChatModePolicy.stepsWord(11))
        assertEquals("шагов", ChatModePolicy.stepsWord(12))
        assertEquals("шагов", ChatModePolicy.stepsWord(14))
        assertEquals("шаг", ChatModePolicy.stepsWord(21))
        assertEquals("шага", ChatModePolicy.stepsWord(22))
    }
}
