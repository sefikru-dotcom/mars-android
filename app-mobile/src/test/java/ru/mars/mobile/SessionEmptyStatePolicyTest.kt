package ru.mars.mobile

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Пустой список диалогов говорит ПРАВДУ о причине.
 *
 * Прежде экран всегда показывал «Диалогов пока нет — начните новый». В офлайне с
 * пустым кэшем это ложь: список не загружен, а не пуст. Человек делает вывод, что
 * данные пропали, хотя достаточно вернуть связь.
 */
class SessionEmptyStatePolicyTest {

    @Test
    fun `поиск без совпадений говорит о поиске, а не об отсутствии диалогов`() {
        assertEquals(SessionEmptyStatePolicy.NO_MATCH, SessionEmptyStatePolicy.resolve("кварт", offline = false))
        assertEquals(
            "даже в офлайне активный фильтр объясняет пустоту поиском",
            SessionEmptyStatePolicy.NO_MATCH,
            SessionEmptyStatePolicy.resolve("кварт", offline = true),
        )
    }

    @Test
    fun `офлайн без кэша говорит о связи, а не о пустоте`() {
        assertEquals(SessionEmptyStatePolicy.OFFLINE_NO_CACHE, SessionEmptyStatePolicy.resolve("", offline = true))
    }

    @Test
    fun `онлайн без данных говорит, что диалогов нет`() {
        assertEquals(SessionEmptyStatePolicy.NO_SESSIONS, SessionEmptyStatePolicy.resolve("", offline = false))
    }

    @Test
    fun `пробелы в запросе не считаются фильтром`() {
        assertEquals(SessionEmptyStatePolicy.NO_SESSIONS, SessionEmptyStatePolicy.resolve("   ", offline = false))
    }
}
