package ru.mars.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import ru.mars.network.model.MusicTrack
import ru.mars.network.sync.LocalSyncSnapshot
import ru.mars.network.sync.MusicSyncPolicy

/**
 * Unit tests for the pure STATE_SYNC throttle policy ([MusicSyncPolicy]): the first
 * snapshot always goes out, structural changes are throttled to one frame per
 * [MusicSyncPolicy.MIN_CHANGE_INTERVAL_MS], the position is re-sent every
 * [MusicSyncPolicy.POSITION_INTERVAL_MS] only while playing, and unchanged state never
 * produces a frame.
 */
class MusicSyncPolicyTest {

    private var now = 1_000_000L
    private val policy = MusicSyncPolicy(nowMs = { now })

    private fun track(id: String) = MusicTrack(id = id, title = "T-$id", artist = "A")

    private fun snapshot(
        trackId: String? = "t1",
        position: Double = 0.0,
        playing: Boolean = false,
        volume: Double = 0.8,
        queue: List<MusicTrack> = listOf(track("t1"), track("t2")),
        index: Int = 0,
    ) = LocalSyncSnapshot(
        trackId = trackId,
        positionSeconds = position,
        isPlaying = playing,
        volume = volume,
        queueHash = MusicSyncPolicy.queueHash(queue),
        currentIndex = index,
    )

    @Test
    fun firstSnapshotIsAlwaysSent() {
        assertNotNull(policy.shouldSend(snapshot()))
    }

    @Test
    fun unchangedSnapshotIsNotResent() {
        policy.shouldSend(snapshot())
        now += 60_000
        assertNull(policy.shouldSend(snapshot()))
    }

    @Test
    fun structuralChangeIsSentImmediatelyAfterThrottleWindow() {
        policy.shouldSend(snapshot())
        now += MusicSyncPolicy.MIN_CHANGE_INTERVAL_MS
        assertNotNull("track change must go out once the throttle window passed", policy.shouldSend(snapshot(trackId = "t2")))
    }

    @Test
    fun burstOfChangesCollapsesIntoOneFrame() {
        policy.shouldSend(snapshot())
        now += 100 // inside the 2s throttle window
        assertNull("a change inside the throttle window is deferred", policy.shouldSend(snapshot(trackId = "t2")))
        assertNull(policy.shouldSend(snapshot(trackId = "t3")))
        now += MusicSyncPolicy.MIN_CHANGE_INTERVAL_MS
        val sent = policy.shouldSend(snapshot(trackId = "t3"))
        assertNotNull(sent)
        assertEquals("t3", sent?.trackId)
    }

    @Test
    fun playPauseChangeIsStructural() {
        policy.shouldSend(snapshot(playing = false))
        now += MusicSyncPolicy.MIN_CHANGE_INTERVAL_MS
        assertNotNull(policy.shouldSend(snapshot(playing = true)))
    }

    @Test
    fun volumeChangeIsStructural() {
        policy.shouldSend(snapshot(volume = 0.8))
        now += MusicSyncPolicy.MIN_CHANGE_INTERVAL_MS
        assertNotNull(policy.shouldSend(snapshot(volume = 0.3)))
    }

    @Test
    fun queueCompositionChangeIsStructuralViaHash() {
        policy.shouldSend(snapshot(queue = listOf(track("t1"), track("t2"))))
        now += MusicSyncPolicy.MIN_CHANGE_INTERVAL_MS
        assertNotNull(policy.shouldSend(snapshot(queue = listOf(track("t1"), track("t3")))))
    }

    @Test
    fun positionIsResentEveryPositionIntervalWhilePlaying() {
        policy.shouldSend(snapshot(position = 10.0, playing = true))
        now += MusicSyncPolicy.POSITION_INTERVAL_MS - 1
        assertNull("position frame before the 5s window is dropped", policy.shouldSend(snapshot(position = 14.0, playing = true)))
        now += 1
        val sent = policy.shouldSend(snapshot(position = 15.0, playing = true))
        assertNotNull("position frame after the 5s window is sent", sent)
        assertEquals(15.0, sent?.positionSeconds)
    }

    @Test
    fun positionIsNotResentWhilePaused() {
        policy.shouldSend(snapshot(position = 10.0, playing = true))
        now += 60_000
        // paused: structural change (isPlaying flipped) goes out once, then silence
        assertNotNull(policy.shouldSend(snapshot(position = 10.0, playing = false)))
        now += 60_000
        assertNull("no position frames while paused", policy.shouldSend(snapshot(position = 10.0, playing = false)))
    }

    @Test
    fun resetMakesTheNextSnapshotAlwaysSent() {
        policy.shouldSend(snapshot())
        policy.reset()
        assertNotNull(policy.shouldSend(snapshot()))
    }

    @Test
    fun queueHashJoinsAllTrackIdsInOrder() {
        assertEquals("a|b|c", MusicSyncPolicy.queueHash(listOf(track("a"), track("b"), track("c"))))
        assertEquals("", MusicSyncPolicy.queueHash(emptyList()))
        assertEquals("a|b", MusicSyncPolicy.queueHash(listOf(track("a"), track("b"))))
    }

    @Test
    fun queueHashDistinguishesOrderAndDuplicates() {
        val ab = MusicSyncPolicy.queueHash(listOf(track("a"), track("b")))
        val ba = MusicSyncPolicy.queueHash(listOf(track("b"), track("a")))
        val aa = MusicSyncPolicy.queueHash(listOf(track("a"), track("a")))
        assertEquals(false, ab == ba)
        assertEquals(false, ab == aa)
    }
}
