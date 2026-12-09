package ru.mars.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mars.network.model.ConsumedDeviceCredential
import ru.mars.network.repository.AdaptiveSseReconnectPolicy
import ru.mars.network.repository.LiveEventsRepository
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Отмена подписки обязана ПРЕРЫВАТЬ висящий fallback-поллинг, а не дожидаться
 * read-timeout сокета.
 *
 * Почему это важно живому клиенту: fallback-поллинг — синхронный HTTP-вызов.
 * Если он не привязан к отмене корутины, закрытие экрана/смена диалога оставляет
 * запрос висеть до таймаута (20 с), и поток подписки не завершается: экран
 * «закрылся», а сокет и корутина остались. Пользователь видит «зависло»
 * на смене контекста, когда сервер медленно отвечает на `/pending`.
 */
class LiveEventsCancellationTest {

    private fun credential() = ConsumedDeviceCredential(
        accessToken = "native-token",
        tokenType = "Bearer",
        deviceId = "device-1",
        scopes = listOf("chat:send"),
        expiresIn = 3600,
    )

    @Test
    fun `отмена подписки прерывает висящий fallback-поллинг`() = runBlocking {
        MockWebServer().use { server ->
            val pollStarted = CountDownLatch(1)
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = request.path.orEmpty()
                    return when {
                        // SSE сразу отвергнут: уходим в поллинг.
                        path.startsWith("/api/approval/stream") ->
                            MockResponse().setResponseCode(401).setBody("""{"error":"Authentication required"}""")
                        // Поллинг «висит»: сервер не отвечает вовсе.
                        else -> {
                            pollStarted.countDown()
                            MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE)
                        }
                    }
                }
            }
            // Читать сокет долго: если отмена НЕ прерывает вызов, тест упрётся в этот таймаут.
            val slow = OkHttpClient.Builder()
                .readTimeout(15, TimeUnit.SECONDS)
                .connectTimeout(5, TimeUnit.SECONDS)
                .build()

            val job = launch(Dispatchers.Default) {
                LiveEventsRepository(
                    restClient = slow,
                    reconnectPolicyFactory = { AdaptiveSseReconnectPolicy(maxRetries = 0) },
                    attentionPollIntervalMs = 1L,
                ).subscribeToApprovalStream(server.url("/").toString(), credential(), "s-1")
                    .collect { }
            }

            assertTrue("поллинг так и не начался", pollStarted.await(10, TimeUnit.SECONDS))

            val started = System.nanoTime()
            withTimeout(5_000) { job.cancelAndJoin() }
            val elapsedMs = (System.nanoTime() - started) / 1_000_000

            assertTrue(
                "отмена должна прервать HTTP-запрос, а не ждать таймаут сокета; прошло ${elapsedMs}мс",
                elapsedMs < 2_000,
            )
        }
    }
}
