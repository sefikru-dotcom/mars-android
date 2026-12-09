package ru.mars.network

import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mars.network.model.MusicPlayerState
import ru.mars.network.repository.MusicRepository

/**
 * Wire-level tests for [MusicRepository.subscribeSync] — the bidirectional Mars Connect
 * subscription: the client REGISTERs, pushes STATE_SYNC frames from its state provider
 * (throttled by MusicSyncPolicy), and routes SESSION_RESTORE / DEVICES_UPDATE / EXEC_CMD /
 * RECEIVE_TRANSFER to the right callback.
 */
class SyncSubscriptionTest {

    private fun stateJson(
        trackId: String?,
        position: Double,
        playing: Boolean,
        queue: List<String> = listOfNotNull(trackId),
        index: Int = 0,
    ): String {
        val track = trackId?.let { "{\"id\":\"$it\",\"title\":\"T-$it\",\"artist\":\"A\",\"duration\":\"3:00\"}" } ?: "null"
        val queueJson = queue.joinToString(prefix = "[", postfix = "]") {
            "{\"id\":\"$it\",\"title\":\"T-$it\",\"artist\":\"A\",\"duration\":\"3:00\"}"
        }
        return "{\"track\":$track,\"currentTime\":$position,\"isPlaying\":$playing,\"volume\":0.8,\"queue\":$queueJson,\"currentIndex\":$index}"
    }

    @Test
    fun sendsRegisterThenStateSyncAndRoutesIncomingFrames() {
        MockWebServer().use { server ->
            val sentByClient = LinkedBlockingQueue<String>()
            val updates = LinkedBlockingQueue<MusicPlayerState>()
            val commands = LinkedBlockingQueue<Pair<String, String>>()
            val transfers = LinkedBlockingQueue<MusicPlayerState>()
            server.enqueue(
                MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) {
                        webSocket.send(
                            "{\"type\":\"SESSION_RESTORE\",\"session\":{\"track\":{\"id\":\"r1\",\"title\":\"R\",\"artist\":\"A\"},\"queue\":[{\"id\":\"r1\",\"title\":\"R\",\"artist\":\"A\"}],\"currentIndex\":0,\"currentTime\":3.0,\"volume\":0.5,\"isPlaying\":true,\"activeDeviceId\":\"tv-1\",\"timestamp\":1}}"
                        )
                        webSocket.send("{\"type\":\"EXEC_CMD\",\"action\":\"pause\",\"payload\":{},\"fromDevice\":\"TV\"}")
                        webSocket.send("{\"type\":\"RECEIVE_TRANSFER\",\"track\":{\"id\":\"r1\",\"title\":\"R\",\"artist\":\"A\",\"duration\":\"3:00\"},\"position\":42.5,\"queue\":[{\"id\":\"r1\",\"title\":\"R\",\"artist\":\"A\",\"duration\":\"3:00\"}],\"currentIndex\":0}")
                    }

                    override fun onMessage(webSocket: WebSocket, text: String) {
                        sentByClient.add(text)
                    }
                }),
            )

            val repo = MusicRepository(server.url("/").toString().removeSuffix("/"))
            var localState = stateJson("t1", 0.0, false)
            val subscription = repo.subscribeSync(
                stateProvider = { localState },
                onUpdate = { updates.add(it) },
                onCommand = { action, payload -> commands.add(action to payload) },
                onTransfer = { transfers.add(it) },
            )

            // First poll sends the initial STATE_SYNC (first snapshot is always sent).
            val firstSync = sentByClient.poll(10, TimeUnit.SECONDS)
            assertTrue(firstSync?.contains("\"type\":\"REGISTER\"") == true)
            assertTrue(firstSync?.contains("\"id\":\"${repo.deviceId}\"") == true)
            val firstState = pollFor(sentByClient, "STATE_SYNC", 10)
            assertTrue(firstState?.contains("\"isActive\":false") == true)
            assertTrue(firstState?.contains("\"currentTime\":0.0") == true)

            // Incoming frames are routed to their callbacks.
            val update = updates.poll(10, TimeUnit.SECONDS)
            assertEquals("r1", update?.track?.id)
            assertEquals("tv-1", update?.activeDeviceId)
            val cmd = commands.poll(10, TimeUnit.SECONDS)
            assertEquals("pause", cmd?.first)
            val transfer = transfers.poll(10, TimeUnit.SECONDS)
            assertEquals("r1", transfer?.track?.id)
            assertEquals(42.5, transfer?.positionSeconds ?: 0.0, 0.001)
            assertEquals(listOf("r1"), transfer?.queue?.map { it.id })

            // A structural change (playing) produces a new STATE_SYNC with isActive=true.
            localState = stateJson("t1", 1.0, true)
            val playingSync = pollFor(sentByClient, "STATE_SYNC", 15)
            assertTrue(playingSync?.contains("\"isActive\":true") == true)

            subscription.close()
        }
    }

    @Test
    fun unchangedStateIsNotResentRepeatedly() {
        MockWebServer().use { server ->
            val sentByClient = LinkedBlockingQueue<String>()
            server.enqueue(
                MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                    override fun onMessage(webSocket: WebSocket, text: String) {
                        sentByClient.add(text)
                    }
                }),
            )
            val repo = MusicRepository(server.url("/").toString().removeSuffix("/"))
            val subscription = repo.subscribeSync(
                stateProvider = { stateJson("t1", 0.0, false) },
                onUpdate = { },
            )
            pollFor(sentByClient, "REGISTER", 10)
            pollFor(sentByClient, "STATE_SYNC", 10)
            // The state never changes: within a few seconds no further STATE_SYNC may appear.
            val extra = pollFor(sentByClient, "STATE_SYNC", 6)
            assertNull("unchanged state must not be re-sent", extra)
            subscription.close()
        }
    }

    /** Polls the queue until a frame containing [marker] arrives or the timeout expires. */
    private fun pollFor(queue: LinkedBlockingQueue<String>, marker: String, timeoutSec: Long): String? {
        val deadline = System.currentTimeMillis() + timeoutSec * 1000
        while (System.currentTimeMillis() < deadline) {
            val frame = queue.poll(500, TimeUnit.MILLISECONDS) ?: continue
            if (frame.contains(marker)) return frame
        }
        return null
    }
}
