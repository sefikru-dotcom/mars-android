package ru.mars.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Состояние связи на главной: склонения, сборка снимка, подписи.
 *
 * Здесь ловится то, что не видно на кадре: «1 диалогов» вместо «1 диалог»,
 * «Нет связи» при ещё не завершённой загрузке (ложная тревога) и «Связь есть»
 * при нулевом списке (пусто ≠ сбой).
 */
class HomeStatusBlocksTest {

    private val now = 1_800_000_000_000L

    // --- Склонение --------------------------------------------------------------------------

    @Test
    fun `one session is singular`() {
        assertEquals("диалог", HomeStatusBlocks.pluralSessions(1))
        assertEquals("диалог", HomeStatusBlocks.pluralSessions(21))
        assertEquals("диалог", HomeStatusBlocks.pluralSessions(101))
    }

    @Test
    fun `two to four sessions are paucal`() {
        assertEquals("диалога", HomeStatusBlocks.pluralSessions(2))
        assertEquals("диалога", HomeStatusBlocks.pluralSessions(3))
        assertEquals("диалога", HomeStatusBlocks.pluralSessions(4))
        assertEquals("диалога", HomeStatusBlocks.pluralSessions(22))
    }

    @Test
    fun `five and more sessions are plural`() {
        assertEquals("диалогов", HomeStatusBlocks.pluralSessions(5))
        assertEquals("диалогов", HomeStatusBlocks.pluralSessions(11))
        assertEquals("диалогов", HomeStatusBlocks.pluralSessions(12))
        assertEquals("диалогов", HomeStatusBlocks.pluralSessions(0))
        assertEquals("диалогов", HomeStatusBlocks.pluralSessions(100))
    }

    @Test
    fun `teens are always plural`() {
        // 11–14 — исключение: «11 диалогов», а не «11 диалог/диалога».
        listOf(11, 12, 13, 14, 111, 112, 113, 114).forEach { n ->
            assertEquals("для $n", "диалогов", HomeStatusBlocks.pluralSessions(n))
        }
    }

    // --- Снимок связи -----------------------------------------------------------------------

    @Test
    fun `failed load is an explicit outage, not an empty list`() {
        val link = HomeStatusBlocks.linkFrom(succeeded = false, count = 0, nowMillis = now)
        assertEquals(false, link.reachable)
        assertNull("время синхронизации при сбое неизвестно", link.lastSyncMillis)
        assertEquals("Нет связи с сервером", link.label)
    }

    @Test
    fun `successful empty load is a live link without sessions`() {
        // Дефект, который ловим: пустой список при живом сервере рисовался как сбой.
        val link = HomeStatusBlocks.linkFrom(succeeded = true, count = 0, nowMillis = now)
        assertEquals(true, link.reachable)
        assertEquals(now, link.lastSyncMillis)
        assertEquals("Связь есть · диалогов нет", link.label)
        assertEquals("", link.sessionsLabel)
    }

    @Test
    fun `successful load reports the session count with correct plural`() {
        val one = HomeStatusBlocks.linkFrom(succeeded = true, count = 1, nowMillis = now)
        assertEquals("1 диалог", one.sessionsLabel)
        val three = HomeStatusBlocks.linkFrom(succeeded = true, count = 3, nowMillis = now)
        assertEquals("3 диалога", three.sessionsLabel)
        val nine = HomeStatusBlocks.linkFrom(succeeded = true, count = 9, nowMillis = now)
        assertEquals("9 диалогов", nine.sessionsLabel)
    }

    @Test
    fun `pending state never claims an outage`() {
        // reachable = null — «ещё проверяю», и это не то же, что «нет связи».
        val pending = HomeStatusBlocks.ServerLink(reachable = null, lastSyncMillis = null, sessionCount = 0)
        assertEquals("Проверяю связь…", pending.label)
        assertTrue("до ответа сервера счётчик не показываем", pending.sessionsLabel.isEmpty())
    }

    @Test
    fun `outage never shows a session count`() {
        val link = HomeStatusBlocks.ServerLink(reachable = false, lastSyncMillis = null, sessionCount = 5)
        assertEquals("", link.sessionsLabel)
    }

    // --- Тоны -------------------------------------------------------------------------------

    @Test
    fun `tone colors follow the status palette`() {
        assertEquals(MarsTheme.STATUS_ERROR, HomeStatusBlocks.toneColorFor(2))
        assertEquals(MarsTheme.STATUS_WARNING, HomeStatusBlocks.toneColorFor(1))
        assertEquals(MarsTheme.STATUS_ONLINE, HomeStatusBlocks.toneColorFor(0))
        // Вне диапазона — самый мягкий тон, а не исключение.
        assertEquals(MarsTheme.STATUS_ONLINE, HomeStatusBlocks.toneColorFor(-5))
        assertEquals(MarsTheme.STATUS_ONLINE, HomeStatusBlocks.toneColorFor(99))
    }
}
