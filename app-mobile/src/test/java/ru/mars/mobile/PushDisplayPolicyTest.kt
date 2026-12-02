package ru.mars.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Тесты политики показа push-уведомлений ([PushDisplayPolicy]).
 *
 * Жалоба владельца: «в уведомления сыпятся промежуточные действия». Гарантии:
 *  - при открытом приложении уведомление не показывается (ответ и так на экране);
 *  - ошибка показывается сразу и не ждёт паузы;
 *  - ответ проходит паузу и схлопывается в одно итоговое сообщение;
 *  - серия обновлений одной сессии имеет общий ключ дебаунса.
 */
class PushDisplayPolicyTest {

    @Test
    fun `answer is dropped while the app is on screen`() {
        assertEquals(
            PushDisplayPolicy.Decision.DROP,
            PushDisplayPolicy.decide(isError = false, appInForeground = true),
        )
    }

    @Test
    fun `answer in background is held so the series collapses into one`() {
        assertEquals(
            PushDisplayPolicy.Decision.HOLD,
            PushDisplayPolicy.decide(isError = false, appInForeground = false),
        )
    }

    @Test
    fun `error is shown immediately even from the foreground`() {
        assertEquals(
            PushDisplayPolicy.Decision.SHOW_NOW,
            PushDisplayPolicy.decide(isError = true, appInForeground = true),
        )
        assertEquals(
            PushDisplayPolicy.Decision.SHOW_NOW,
            PushDisplayPolicy.decide(isError = true, appInForeground = false),
        )
    }

    @Test
    fun `all updates of one session share the debounce key`() {
        assertEquals(
            PushDisplayPolicy.debounceKey("s1", "hermes-s1"),
            PushDisplayPolicy.debounceKey("s1", null),
        )
        assertEquals(
            PushDisplayPolicy.debounceKey(null, "hermes-s2"),
            PushDisplayPolicy.debounceKey(null, "hermes-s2"),
        )
    }

    @Test
    fun `different sessions never collapse into one notification`() {
        assertFalse(
            PushDisplayPolicy.debounceKey("s1", null) == PushDisplayPolicy.debounceKey("s2", null),
        )
    }

    @Test
    fun `once-notification without a session keeps a stable key`() {
        assertEquals("anon", PushDisplayPolicy.debounceKey(null, null))
        assertEquals("anon", PushDisplayPolicy.debounceKey("", "  "))
    }

    @Test
    fun `error detection covers russian and english wording`() {
        assertTrue(PushDisplayPolicy.looksLikeError("Марс: ошибка", "ход упал"))
        assertTrue(PushDisplayPolicy.looksLikeError("Марс: ответ готов", "Ошибка: таймаут"))
        assertTrue(PushDisplayPolicy.looksLikeError("Mars", "Traceback (most recent call last)"))
        assertTrue(PushDisplayPolicy.looksLikeError("Сбой хода", ""))
    }

    @Test
    fun `a normal answer is not mistaken for an error`() {
        assertFalse(PushDisplayPolicy.looksLikeError("Марс: ответ готов", "Проверил сборку, всё зелёное."))
        assertFalse(PushDisplayPolicy.looksLikeError(null, null))
    }
}
