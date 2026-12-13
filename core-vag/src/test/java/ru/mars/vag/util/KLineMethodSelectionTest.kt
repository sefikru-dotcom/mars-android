package ru.mars.vag.util

import org.junit.Assert.*
import org.junit.Test

/**
 * Selection rules for the K-line control method.
 *
 * Regression context (live device log, 11.12): VERIFY_RTS reported
 * "K-line LOW visible: 0B [] break=false ctrlChanged=true" and RTS was
 * selected as VERIFIED, while the strict self-test had already proved
 * BREAK was the only working line. Every one of the 21 scanned addresses
 * then timed out. A control line must never be selected on ctrlChanged
 * or on "some activity" — only on a real 0x00 break byte.
 */
class KLineMethodSelectionTest {

    // ── 1) ctrlChanged without RX bytes must NOT prove the line works ──

    @Test
    fun `control line change without rx bytes does not prove low`() {
        val probe = LineProbeResult(rxBytes = ByteArray(0), ctrlChanged = true)
        assertFalse("ctrlChanged alone must never count as proof", probe.provesLow)
    }

    @Test
    fun `non break rx bytes do not prove low`() {
        // Idle byte 0xFF, noise, or ECU chatter — none of it is a held-low line.
        assertFalse(LineProbeResult(byteArrayOf(0xFF.toByte()), ctrlChanged = false).provesLow)
        assertFalse(LineProbeResult(byteArrayOf(0x55, 0x01), ctrlChanged = true).provesLow)
    }

    // ── 2) a real 0x00 break byte DOES prove the line is pulled low ──

    @Test
    fun `real break byte proves low`() {
        assertTrue(LineProbeResult(byteArrayOf(0x00), ctrlChanged = false).provesLow)
    }

    @Test
    fun `break byte mixed with idle bytes proves low`() {
        val probe = LineProbeResult(byteArrayOf(0xFF.toByte(), 0x00, 0xFF.toByte()), ctrlChanged = false)
        assertTrue(probe.provesLow)
    }

    // ── 3) BREAK wins when several lines work ──

    @Test
    fun `break is preferred over every other working line`() {
        val all = mapOf("DTR" to true, "DTR_INV" to true, "RTS" to true, "BREAK" to true, "TX" to true)
        val decision = KLineMethodSelector.decide(all)
        assertTrue(decision is KLineMethodSelector.Decision.Chosen)
        assertEquals("BREAK", (decision as KLineMethodSelector.Decision.Chosen).method)
        assertTrue(decision.verified)
    }

    @Test
    fun `dtr beats dtr_inv and rts when break is inert`() {
        val decision = KLineMethodSelector.decide(
            mapOf("DTR" to true, "DTR_INV" to true, "RTS" to true, "BREAK" to false, "TX" to true)
        )
        assertEquals("DTR", (decision as KLineMethodSelector.Decision.Chosen).method)
    }

    @Test
    fun `tx echo is used only when no control line works`() {
        val decision = KLineMethodSelector.decide(
            mapOf("DTR" to false, "DTR_INV" to false, "RTS" to false, "BREAK" to false, "TX" to true)
        )
        assertEquals("TX", (decision as KLineMethodSelector.Decision.Chosen).method)
    }

    @Test
    fun `rts is still selectable when it is the only verified line`() {
        val decision = KLineMethodSelector.decide(mapOf("RTS" to true))
        assertEquals("RTS", (decision as KLineMethodSelector.Decision.Chosen).method)
    }

    // ── 4) nothing confirmed → explicit failure, never a blind DTR fallback ──

    @Test
    fun `nothing confirmed fails instead of falling back to dtr`() {
        val decision = KLineMethodSelector.decide(emptyMap())
        assertTrue("must be Failed, not a DTR fallback", decision is KLineMethodSelector.Decision.Failed)
        assertEquals(KLineMethodSelector.FAILURE_REASON, (decision as KLineMethodSelector.Decision.Failed).reason)
    }

    @Test
    fun `all false fails with the cable message`() {
        val decision = KLineMethodSelector.decide(
            mapOf("DTR" to false, "DTR_INV" to false, "RTS" to false, "BREAK" to false, "TX" to false)
        )
        assertTrue(decision is KLineMethodSelector.Decision.Failed)
        assertEquals("кабель не реагирует: ни одна линия не тянет K-line вниз",
            (decision as KLineMethodSelector.Decision.Failed).reason)
    }

    @Test
    fun `missing rts entry does not hide a break-only cable`() {
        // Partial maps (a test aborted early) must not change the verdict.
        val decision = KLineMethodSelector.decide(mapOf("BREAK" to true))
        assertEquals("BREAK", (decision as KLineMethodSelector.Decision.Chosen).method)
    }
}
