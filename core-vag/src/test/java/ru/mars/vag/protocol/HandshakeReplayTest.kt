package ru.mars.vag.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for [analyzeHandshakeReplay] — the pure keyword-window replay
 * used by the Diagnostic Console's "Replay handshake" (mock raw ECU answer →
 * the exact short/full keyword-response steps).
 */
class HandshakeReplayTest {

    /** Golf 4 cluster trace: sync 0x55, key1=0x01, key2=0x8A (v3.13.0 journal). */
    @Test
    fun `real cluster trace replays short and full keyword responses`() {
        val raw = byteArrayOf(0x55, 0x01, 0x8A.toByte())

        val replay = analyzeHandshakeReplay(raw, 0x17)

        assertNotNull(replay)
        replay!!
        assertEquals(0x17, replay.address)
        assertEquals(0, replay.syncIndex)
        assertEquals(0x01, replay.key1)
        assertEquals(0x8A, replay.key2)
        assertEquals(2, replay.steps.size)

        // Short reply is just ~key2 = 0xFF - 0x8A = 0x75.
        assertEquals("KWP1281_SHORT", replay.steps[0].title)
        assertArrayEquals(byteArrayOf(0x75), replay.steps[0].bytes)

        // Full compatibility retry: ~key1, 0x55, ~key2, 0x55.
        assertEquals("ISO14230_FULL", replay.steps[1].title)
        assertArrayEquals(byteArrayOf(0xFE.toByte(), 0x55, 0x75, 0x55), replay.steps[1].bytes)
    }

    @Test
    fun `noise before sync is skipped`() {
        val raw = byteArrayOf(0x00, 0x00, 0xFF.toByte(), 0x55, 0x12, 0xC3.toByte())

        val replay = analyzeHandshakeReplay(raw, 0x17)

        assertNotNull(replay)
        replay!!
        assertEquals(3, replay.syncIndex)
        assertEquals(0x12, replay.key1)
        assertEquals(0xC3, replay.key2)
    }

    @Test
    fun `raw without a valid sync triple is not replayable`() {
        assertNull(analyzeHandshakeReplay(byteArrayOf(), 0x17))
        assertNull(analyzeHandshakeReplay(byteArrayOf(0x55, 0x01), 0x17))
        assertNull(analyzeHandshakeReplay(byteArrayOf(0x00, 0x00, 0xFF.toByte(), 0xFF.toByte()), 0x17))
    }

    @Test
    fun `bytes after the keys are reported as early ECU data`() {
        val raw = byteArrayOf(0x55, 0x01, 0x8A.toByte(), 0x09, 0xE7.toByte(), 0x03)

        val replay = analyzeHandshakeReplay(raw, 0x17)

        assertNotNull(replay)
        replay!!
        assertArrayEquals(byteArrayOf(0x09, 0xE7.toByte(), 0x03), replay.earlyBytes)
        assertTrue(replay.notes.any { it.contains("ранний ответ") })
    }

    @Test
    fun `non complement keys produce a keyword window warning`() {
        val raw = byteArrayOf(0x55, 0x30, 0x40)

        val replay = analyzeHandshakeReplay(raw, 0x17)

        assertNotNull(replay)
        replay!!
        assertTrue("key1 + key2 = 0x70 ≠ 0xFF", replay.notes.any { it.contains("не дополняют") })
    }

    @Test
    fun `complement keys produce no notes`() {
        val raw = byteArrayOf(0x55, 0x01, 0xFE.toByte())

        val replay = analyzeHandshakeReplay(raw, 0x17)

        assertNotNull(replay)
        replay!!
        assertTrue(replay.notes.isEmpty())
    }

    @Test
    fun `short and full responses use the correct key byte order`() {
        // key1=0x12, key2=0xC3 → short = 0x3C; full = 0xED 0x55 0x3C 0x55.
        val replay = analyzeHandshakeReplay(byteArrayOf(0x55, 0x12, 0xC3.toByte()), 0x01)

        assertNotNull(replay)
        replay!!
        assertArrayEquals(byteArrayOf(0x3C), replay.steps[0].bytes)
        assertArrayEquals(byteArrayOf(0xED.toByte(), 0x55, 0x3C, 0x55), replay.steps[1].bytes)
    }

    // ── v3.15.0: per-step status (OK / PARTIAL / TIMEOUT) ───────────────────

    @Test
    fun `real golf4 cluster trace marks steps ok because the ECU answered early`() {
        // v3.13.0 journal trace: 00 00 00 00 55 01 8A 55 01 8A — the cluster
        // sends data right after the keys, so both paths are viable (window live).
        val replay = analyzeHandshakeReplay(
            byteArrayOf(0x00, 0x00, 0x00, 0x00, 0x55, 0x01, 0x8A.toByte(), 0x55, 0x01, 0x8A.toByte()),
            0x17
        )

        assertNotNull(replay)
        replay!!
        assertEquals(ReplayStepStatus.OK, replay.steps[0].status)
        assertEquals(ReplayStepStatus.OK, replay.steps[1].status)
        assertTrue(replay.steps[0].statusReason.contains("ответил"))
    }

    @Test
    fun `break keyword byte makes the short step timeout`() {
        // key2 = 0xFF → ~key2 = 0x00 (K-line break) — the ECU never parses it.
        val replay = analyzeHandshakeReplay(byteArrayOf(0x55, 0x01, 0xFF.toByte()), 0x17)

        assertNotNull(replay)
        replay!!
        assertEquals(ReplayStepStatus.TIMEOUT, replay.steps[0].status)
        // The full retry also carries ~key2, so a key2 break kills it too.
        assertEquals(ReplayStepStatus.TIMEOUT, replay.steps[1].status)
    }

    @Test
    fun `break in either full-retry key times the compatibility path out`() {
        val key1Break = analyzeHandshakeReplay(byteArrayOf(0x55, 0xFF.toByte(), 0x8A.toByte()), 0x17)!!
        assertEquals(ReplayStepStatus.TIMEOUT, key1Break.steps[1].status)

        val key2Break = analyzeHandshakeReplay(byteArrayOf(0x55, 0x01, 0xFF.toByte()), 0x17)!!
        assertEquals(ReplayStepStatus.TIMEOUT, key2Break.steps[1].status)
        assertEquals(ReplayStepStatus.TIMEOUT, key2Break.steps[0].status)
    }

    @Test
    fun `non complement keys without early data mark both steps partial`() {
        // 0x30 + 0x40 = 0x70 ≠ 0xFF and the ECU is silent after the keys —
        // acceptance of either reply is uncertain.
        val replay = analyzeHandshakeReplay(byteArrayOf(0x55, 0x30, 0x40), 0x17)!!

        assertEquals(ReplayStepStatus.PARTIAL, replay.steps[0].status)
        assertEquals(ReplayStepStatus.PARTIAL, replay.steps[1].status)
        assertTrue(replay.steps[0].statusReason.contains("не дополняют"))
    }

    @Test
    fun `complement keys with no early data are fully ok`() {
        val replay = analyzeHandshakeReplay(byteArrayOf(0x55, 0x01, 0xFE.toByte()), 0x01)!!

        assertEquals(ReplayStepStatus.OK, replay.steps[0].status)
        assertEquals(ReplayStepStatus.OK, replay.steps[1].status)
        assertTrue(replay.steps[0].statusReason.contains("дополняют"))
    }

    // ── v3.15.0: raw-byte timeline ─────────────────────────────────────────

    @Test
    fun `timeline assigns roles to every raw byte`() {
        val replay = analyzeHandshakeReplay(
            byteArrayOf(0x00, 0x00, 0xFF.toByte(), 0x55, 0x12, 0xC3.toByte(), 0x09, 0xE7.toByte()),
            0x17
        )!!

        assertEquals(8, replay.timeline.size)
        assertEquals(listOf(
            TimelineRole.NOISE, TimelineRole.NOISE, TimelineRole.NOISE, TimelineRole.SYNC,
            TimelineRole.KEY1, TimelineRole.KEY2, TimelineRole.EARLY, TimelineRole.EARLY
        ), replay.timeline.map { it.role })
        assertEquals(listOf(0, 1, 2, 3, 4, 5, 6, 7), replay.timeline.map { it.offset })
        assertEquals(0x55, replay.timeline[3].byte)
        assertEquals(0x12, replay.timeline[4].byte)
        assertEquals(0xC3, replay.timeline[5].byte)
    }

    @Test
    fun `timeline formats as a compact role-marked hex line`() {
        val replay = analyzeHandshakeReplay(
            byteArrayOf(0x00, 0x00, 0x55, 0x01, 0x8A.toByte(), 0x55, 0x01, 0x8A.toByte()),
            0x17
        )!!

        assertEquals("00 00 55[S] 01[K1] 8A[K2] 55[E] 01[E] 8A[E]", replay.formatTimeline())
    }

    // ── v3.16.0: offline trace loading (replay WITHOUT a live cable) ────────

    /** Verbatim excerpt of the saved Golf 4 journal trace (DiagnosticLogger format). */
    private val savedTrace = """
        [2026-08-09 17:04:56.922] [KLINE] NO_RESP | 0x17 @ 10400 baud — no data within 600ms
        [2026-08-09 17:05:04.970] [KLINE] RAW | 10B @ 10400: 00 00 00 00 55 01 8A 55 01 8A
        [2026-08-09 17:05:04.974] [KLINE] SYNC | 0x17 — 0x55 found, key1=0x01 key2=0x8A, total 10B
        [2026-08-10 09:54:06.017] [KLINE] RAW | 3B @ 10400: 55 01 8A
        [2026-08-10 09:54:06.019] [KLINE] SYNC | 0x17 — 0x55 found, key1=0x01 key2=0x8A, total 3B
    """.trimIndent()

    @Test
    fun `trace loader extracts raw handshake captures from a saved journal`() {
        val captures = HandshakeTraceLoader.parseCaptures(savedTrace)

        assertEquals(2, captures.size)
        val first = captures[0]
        assertEquals(0x17, first.address)
        assertEquals(10400, first.baudRate)
        assertEquals("2026-08-09 17:05:04.970", first.timestamp)
        assertArrayEquals(
            byteArrayOf(0x00, 0x00, 0x00, 0x00, 0x55, 0x01, 0x8A.toByte(), 0x55, 0x01, 0x8A.toByte()),
            first.raw
        )
        assertEquals(3, captures[1].raw.size)
    }

    @Test
    fun `trace loader ignores non-raw events, usb hex noise and comments`() {
        val noisy = listOf(
            "# curated offline trace",
            "[2026-08-09 17:02:50.768] [USB] FOUND | vid=0x403 pid=0x6001 name=FT232R USB UART",
            "[2026-08-09 17:04:05.062] [KLINE] NO_SYNC | 0x08 — no 0x55 in 9B @ 10400 baud: 00 00 00 E6 63 06 00 18...",
            "[2026-08-09 17:02:54.001] [KLINE] METHOD | DTR",
            "[2026-08-09 17:05:05.088] [SCAN] FOUND | 0x17 Приборная панель id=?"
        ).joinToString("\n")

        val captures = HandshakeTraceLoader.parseCaptures(noisy)

        assertTrue(captures.isEmpty())
    }

    @Test
    fun `sync confirmation after a raw line wins over the carried module address`() {
        // Sniff-style capture: the preceding context belongs to 0x16, but the
        // SYNC line right after confirms the answer was 0x17's handshake.
        val trace = """
            [2026-08-10 09:54:03.557] [KLINE] FAIL | 0x16 — all methods exhausted
            [2026-08-10 09:54:06.017] [KLINE] RAW | 3B @ 10400: 55 01 8A
            [2026-08-10 09:54:06.019] [KLINE] SYNC | 0x17 — 0x55 found, key1=0x01 key2=0x8A, total 3B
        """.trimIndent()

        val captures = HandshakeTraceLoader.parseCaptures(trace)

        assertEquals(1, captures.size)
        assertEquals(0x17, captures[0].address)
    }

    @Test
    fun `best capture prefers the one with early ECU answer after the keys`() {
        val captures = HandshakeTraceLoader.parseCaptures(savedTrace)

        val best = HandshakeTraceLoader.pickBestCapture(captures)

        assertNotNull(best)
        best!!
        assertEquals(10, best.raw.size)
        assertEquals(3, best.earlyByteCount)
        assertTrue(best.hasSyncTriple)
    }

    @Test
    fun `captures without a valid sync triple are not replayable`() {
        val noiseOnly = listOf(
            TraceHandshakeCapture(0x17, 10400, "t", byteArrayOf(0x00, 0x00, 0x00))
        )
        assertNull(HandshakeTraceLoader.pickBestCapture(noiseOnly))
        assertNull(HandshakeTraceLoader.pickBestCapture(emptyList()))
    }

    @Test
    fun `replay from saved trace marks timeline statuses ok via early ECU answer`() {
        val captures = HandshakeTraceLoader.parseCaptures(savedTrace)
        val best = HandshakeTraceLoader.pickBestCapture(captures)!!

        val replay = analyzeHandshakeReplay(best.raw, best.address)

        assertNotNull(replay)
        replay!!
        // The cluster pushed data right after the keys (55 01 8A) — the keyword
        // window was demonstrably live, so both reply paths are viable OFFLINE.
        assertEquals(ReplayStepStatus.OK, replay.steps[0].status)
        assertEquals(ReplayStepStatus.OK, replay.steps[1].status)
        assertEquals(0x17, replay.address)
        assertEquals(listOf(
            TimelineRole.NOISE, TimelineRole.NOISE, TimelineRole.NOISE, TimelineRole.NOISE,
            TimelineRole.SYNC, TimelineRole.KEY1, TimelineRole.KEY2,
            TimelineRole.EARLY, TimelineRole.EARLY, TimelineRole.EARLY
        ), replay.timeline.map { it.role })
        assertArrayEquals(byteArrayOf(0x55, 0x01, 0x8A.toByte()), replay.earlyBytes)
    }

    @Test
    fun `bundled golf4 cluster trace asset replays end to end without a cable`() {
        // The shipped asset itself must parse and yield an OK/OK replay.
        val text = java.io.File("src/main/assets/${HandshakeTraceLoader.GOLF4_CLUSTER_TRACE_ASSET}")
            .readText()

        val captures = HandshakeTraceLoader.parseCaptures(text)
        assertTrue("bundled trace must contain raw captures", captures.size >= 3)
        assertTrue(captures.all { it.address == 0x17 })

        val best = HandshakeTraceLoader.pickBestCapture(captures)!!
        val replay = analyzeHandshakeReplay(best.raw, best.address)!!
        assertEquals(ReplayStepStatus.OK, replay.steps[0].status)
        assertEquals(ReplayStepStatus.OK, replay.steps[1].status)
        assertEquals("00 00 00 00 55[S] 01[K1] 8A[K2] 55[E] 01[E] 8A[E]", replay.formatTimeline())
    }

    @Test
    fun `summarize renders steps, statuses and early answer`() {
        val replay = analyzeHandshakeReplay(
            byteArrayOf(0x00, 0x00, 0x00, 0x00, 0x55, 0x01, 0x8A.toByte(), 0x55, 0x01, 0x8A.toByte()),
            0x17
        )!!

        val summary = replay.summarize()

        assertTrue(summary.contains("Replay 0x17"))
        assertTrue(summary.contains("KWP1281_SHORT ✓ (OK)"))
        assertTrue(summary.contains("ISO14230_FULL ✓ (OK)"))
        assertTrue(summary.contains("ранний ответ ECU (3B)"))
    }
}
