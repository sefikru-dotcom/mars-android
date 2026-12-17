package ru.mars.network

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mars.network.model.ConsumedDeviceCredential
import ru.mars.network.repository.SessionListOutcome
import ru.mars.network.repository.SessionRepository
import kotlinx.coroutines.runBlocking

/**
 * Контракт: отказ авторизации (HTTP 401) обязан отличаться от сетевого сбоя.
 *
 * Зачем: с мёртвым credential хаб показывал «Нет связи — диалоги не загружены»
 * и не давал пути к экрану входа — пользователь оставался заперт в нерабочем
 * экране. HTTP 401 — это «токен не принят, переавторизуйся», а не «сеть пропала».
 */
class SessionListUnauthorizedTest {

    private val cred = ConsumedDeviceCredential("dead-token", "Bearer", "d", emptyList(), 1)

    @Test
    fun `http 401 помечается как отказ авторизации`() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":"unauthorized"}"""))
            val outcome = SessionRepository().loadSessions(server.url("/").toString(), cred)
            assertTrue("ожидался Failed, получено $outcome", outcome is SessionListOutcome.Failed)
            assertEquals(401, (outcome as SessionListOutcome.Failed).httpCode)
        }
    }

    @Test
    fun `http 500 остаётся обычной ошибкой без кода 401`() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(500).setBody("boom"))
            val outcome = SessionRepository().loadSessions(server.url("/").toString(), cred)
            assertTrue(outcome is SessionListOutcome.Failed)
            assertEquals(500, (outcome as SessionListOutcome.Failed).httpCode)
        }
    }

    @Test
    fun `транспортный сбой даёт Failed без http-кода`() = runBlocking {
        MockWebServer().use { server ->
            server.shutdown()
            val outcome = SessionRepository().loadSessions(server.url("/").toString(), cred)
            assertTrue(outcome is SessionListOutcome.Failed)
            assertNull((outcome as SessionListOutcome.Failed).httpCode)
        }
    }

    @Test
    fun `равенство Failed с дефолтным кодом сохраняется`() {
        // Старые проверки `== SessionListOutcome.Failed()` не должны ломаться.
        assertEquals(SessionListOutcome.Failed(), SessionListOutcome.Failed(null))
    }
}
