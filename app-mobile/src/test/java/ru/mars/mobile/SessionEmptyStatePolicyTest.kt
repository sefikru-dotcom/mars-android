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

    // --- исход загрузки, а не снимок сети ------------------------------------------------
    //
    // Снимок сети («Wi-Fi есть/нет») — неверный признак: сервер может быть недоступен при
    // живом соединении, и тогда resolve(offline = false) отвечал «Диалогов пока нет»,
    // хотя список не приходил вовсе. Признак должен быть фактом загрузки.

    @Test
    fun `во время загрузки экран говорит о загрузке, а не о пустоте`() {
        assertEquals(
            SessionEmptyStatePolicy.LOADING,
            SessionEmptyStatePolicy.resolve(
                query = "",
                loadState = HomeChatPolicy.LoadState.LOADING,
            ),
        )
    }

    @Test
    fun `сбой загрузки при живом соединении говорит о связи`() {
        assertEquals(
            "сеть есть, а сервер не ответил — «диалогов нет» было бы ложью",
            SessionEmptyStatePolicy.OFFLINE_NO_CACHE,
            SessionEmptyStatePolicy.resolve(
                query = "",
                loadState = HomeChatPolicy.LoadState.FAILED,
            ),
        )
    }

    @Test
    fun `успешная загрузка без данных говорит, что диалогов нет`() {
        assertEquals(
            SessionEmptyStatePolicy.NO_SESSIONS,
            SessionEmptyStatePolicy.resolve(
                query = "",
                loadState = HomeChatPolicy.LoadState.LOADED,
            ),
        )
    }

    @Test
    fun `активный фильтр объясняет пустоту поиском в любом состоянии загрузки`() {
        for (state in HomeChatPolicy.LoadState.values()) {
            assertEquals(
                "фильтр важнее исхода загрузки: $state",
                SessionEmptyStatePolicy.NO_MATCH,
                SessionEmptyStatePolicy.resolve(query = "кварт", loadState = state),
            )
        }
    }
}
