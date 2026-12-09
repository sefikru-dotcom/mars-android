package ru.mars.network.sync

import ru.mars.network.model.MusicTrack

/**
 * Snapshot of the local playback state that decides whether a STATE_SYNC frame must go
 * out. Compared field-by-field against the last sent snapshot by [MusicSyncPolicy].
 *
 * [queueHash] is the composition hash of the queue (see [MusicSyncPolicy.queueHash]) —
 * the queue itself travels inside the frame, but the throttle keys off the hash so an
 * unchanged queue never triggers a resend.
 */
data class LocalSyncSnapshot(
    val trackId: String?,
    val positionSeconds: Double,
    val isPlaying: Boolean,
    val volume: Double,
    val queueHash: String,
    val currentIndex: Int,
)

/**
 * Pure throttle policy for the bidirectional Mars Connect sync (W3): decides WHEN the
 * mobile client sends a STATE_SYNC frame, mirroring the web client's cadence without
 * spamming the socket on every 500 ms UI tick.
 *
 * Rules:
 * 1. The first snapshot after a (re)connect is always sent — the server must see the
 *    device in the list immediately.
 * 2. A change of queue composition ([queueHash]), current track, play/pause or volume is
 *    sent immediately (throttled to [MIN_CHANGE_INTERVAL_MS] so a burst of state changes
 *    collapses into one frame).
 * 3. While playing, the position is re-sent every [POSITION_INTERVAL_MS] even when
 *    nothing else changed, so other devices see the progress bar move.
 * 4. An unchanged snapshot is never sent.
 *
 * The policy is stateful by design: it remembers the last sent snapshot and the last
 * send time, so callers can simply call [shouldSend] on every player event/tick.
 */
class MusicSyncPolicy(
    private val minChangeIntervalMs: Long = MIN_CHANGE_INTERVAL_MS,
    private val positionIntervalMs: Long = POSITION_INTERVAL_MS,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
) {
    /** Last snapshot actually sent; null until the first send. */
    private var lastSent: LocalSyncSnapshot? = null
    private var lastSentAtMs: Long = 0L

    /**
     * Returns the snapshot to send now, or null when nothing changed enough. When a
     * snapshot is returned it becomes the new [lastSent] baseline.
     */
    @Synchronized
    fun shouldSend(current: LocalSyncSnapshot): LocalSyncSnapshot? {
        val previous = lastSent
        val now = nowMs()
        if (previous == null) {
            lastSent = current
            lastSentAtMs = now
            return current
        }
        val structuralChange =
            previous.queueHash != current.queueHash ||
                previous.trackId != current.trackId ||
                previous.isPlaying != current.isPlaying ||
                previous.volume != current.volume ||
                previous.currentIndex != current.currentIndex
        if (structuralChange) {
            if (now - lastSentAtMs >= minChangeIntervalMs) {
                lastSent = current
                lastSentAtMs = now
                return current
            }
            return null // burst throttled; the next tick/event will carry the change
        }
        val positionChanged = current.positionSeconds != previous.positionSeconds
        if (positionChanged && current.isPlaying && now - lastSentAtMs >= positionIntervalMs) {
            lastSent = current
            lastSentAtMs = now
            return current
        }
        return null
    }

    /** Forgets the baseline (e.g. after the socket dropped and re-registered). */
    @Synchronized
    fun reset() {
        lastSent = null
        lastSentAtMs = 0L
    }

    companion object {
        /** Minimum spacing between two structural STATE_SYNC frames. */
        const val MIN_CHANGE_INTERVAL_MS = 2_000L

        /** Position re-send period while playing. */
        const val POSITION_INTERVAL_MS = 5_000L

        /**
         * Stable composition hash of a queue: all track ids joined by `|`. Order matters
         * (a reorder is a real change), duplicates are kept (queue length matters).
         */
        fun queueHash(queue: List<MusicTrack>): String = queue.joinToString(separator = "|") { it.id }
    }
}
