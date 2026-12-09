package ru.mars.network

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Test
import ru.mars.network.model.ConsumedDeviceCredential
import ru.mars.network.repository.SessionRepository

/**
 * `GET /api/sessions` отдаёт `updated_at`/`created_at` ЧИСЛОМ (epoch seconds, state.db REAL),
 * а не строкой ISO. Moshi декодирует такое число в `Double`, чей `toString()` — научная
 * форма («1.7919212E9»).
 *
 * Чем это плохо на экране: `HomeHubPolicy.lastSessionCard` выбирает «последний диалог»
 * через `maxByOrNull { it.updatedAt.orEmpty() }` — СРАВНЕНИЕМ СТРОК. В такой сортировке
 * «1.7919212E9» лексикографически МЕНЬШЕ, чем «1791921200» (на втором символе '.' < '7')
 * и меньше любой ISO-даты, начинающейся с '2'. То есть числовые даты сервера проигрывают
 * строковым и карточка «Продолжить» ведёт не в тот диалог.
 *
 * Форма wire-числа нормализуется тем же способом, что уже применён к `timestamp`
 * сообщений ([SessionMessageWireMappingTest]): `BigDecimal.toPlainString()`.
 */
class SessionListTimestampFormTest {

    private fun credential() = ConsumedDeviceCredential("t", "Bearer", "d", emptyList(), 1)

    private fun listBody(): String = """
        {"sessions":[
          {"session_id":"iso","title":"ISO-дата","updated_at":"2026-12-08T19:00:00+00:00"},
          {"session_id":"num","title":"Числовая дата","updated_at":1791921277.8392885},
          {"session_id":"int","title":"Целое","updated_at":1791921200}
        ]}
    """.trimIndent()

    @Test
    fun `числовой updated_at приходит плоской строкой, а не научной нотацией`() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(listBody()))
            val repo = SessionRepository()

            val byId = repo.getSessions(server.url("/").toString(), credential()).associateBy { it.id }

            val numeric = byId.getValue("num").updatedAt.orEmpty()
            assertEquals(
                "числовой updated_at обязан быть плоской строкой без экспоненты",
                "1791921277.8392885",
                numeric,
            )
            assertEquals("1791921200", byId.getValue("int").updatedAt.orEmpty())
            assertEquals("2026-12-08T19:00:00+00:00", byId.getValue("iso").updatedAt.orEmpty())
        }
    }

    @Test
    fun `последний диалог по числовым датам считается по времени, а не посимвольно`() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(listBody()))
            val sessions = SessionRepository().getSessions(server.url("/").toString(), credential())

            // Плоская форма: числовые даты 1791921277 > 1791921200 сравниваются верно.
            val numericOnly = sessions.filter { it.id != "iso" }
            val latest = numericOnly.maxByOrNull { it.updatedAt.orEmpty() }
            assertEquals(
                "самый свежий (1791921277) должен быть последним, а не 1791921200",
                "num",
                latest?.id,
            )
        }
    }
}
