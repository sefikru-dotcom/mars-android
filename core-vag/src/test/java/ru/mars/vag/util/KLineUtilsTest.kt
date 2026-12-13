package ru.mars.vag.util

import org.junit.Assert.*
import org.junit.Test

/**
 * Unit tests for the pure-Kotlin K-Line helpers:
 * build5BaudFrame (ISO 9141-2 / KWP1281 7O1 framing) and the TX-5baud
 * emulation bytes (buildTxFrameBytes / txByteWithParity / txDurationMs).
 */
class KLineUtilsTest {

    // ── build5BaudFrame: start + 7 data LSB-first + odd parity + stop ──

    @Test
    fun `frame has 10 bits with start low and stop high`() {
        val bits = build5BaudFrame(0x01)
        assertEquals(10, bits.size)
        assertFalse("start bit must be LOW", bits[0])
        assertTrue("stop bit must be HIGH", bits[9])
    }

    @Test
    fun `address 0x01 is LSB-first with odd parity 0`() {
        // 1 → data bits 1,0,0,0,0,0,0; one 1 → odd → parity 0
        val bits = build5BaudFrame(0x01)
        assertTrue(bits[1])   // data bit 0 = 1
        for (i in 2..7) assertFalse("bit $i must be 0", bits[i])
        assertFalse("parity must be 0 (odd count of 1s)", bits[8])
    }

    @Test
    fun `address 0x03 has even ones so parity is 1`() {
        // 3 → 1,1,0,0,0,0,0; two 1s → even → parity 1
        val bits = build5BaudFrame(0x03)
        assertTrue(bits[1])
        assertTrue(bits[2])
        assertTrue("parity must be 1 (even count of 1s)", bits[8])
    }

    @Test
    fun `parity makes total ones odd for all addresses`() {
        for (address in 0..0x7F) {
            val bits = build5BaudFrame(address)
            // data bits 1..7 + parity bit 8 must be odd
            val ones = (1..8).count { bits[it] }
            assertEquals("address 0x%02X".format(address), 1, ones % 2)
        }
    }

    // ── txByteWithParity: 8th data bit carries the ECU parity slot ──

    @Test
    fun `txByteWithParity keeps byte for odd-ones addresses`() {
        assertEquals(0x01.toByte(), txByteWithParity(0x01)) // 1 one → parity 0
        assertEquals(0x02.toByte(), txByteWithParity(0x02)) // 1 one → parity 0
    }

    @Test
    fun `txByteWithParity sets bit7 for even-ones addresses`() {
        assertEquals(0x83.toByte(), txByteWithParity(0x03)) // 2 ones → parity 1 → 0x83
        assertEquals(0x85.toByte(), txByteWithParity(0x05)) // 2 ones → parity 1
    }

    // ── buildTxFrameBytes ──

    @Test
    fun `tx frame at 5 baud is a single byte with parity`() {
        assertArrayEquals(byteArrayOf(0x01), buildTxFrameBytes(0x01, 5)!!)
        assertArrayEquals(byteArrayOf(0x83.toByte()), buildTxFrameBytes(0x03, 5)!!)
    }
    @Test
    fun `tx frame at 50 baud is one byte per bit`() {
        val bytes = buildTxFrameBytes(0x01, 50)!!
        assertEquals(10, bytes.size)
        assertArrayEquals(
            byteArrayOf(0x00, 0xFF.toByte(), 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0xFF.toByte()),
            bytes
        )
    }

    @Test
    fun `tx frame at 150 baud is three bytes per bit`() {
        val bytes = buildTxFrameBytes(0x01, 150)!!
        assertEquals(30, bytes.size)
        // bit 1 (data bit 0 = 1) → bytes 3..5 all 0xFF
        assertEquals(0xFF.toByte(), bytes[3])
        assertEquals(0xFF.toByte(), bytes[4])
        assertEquals(0xFF.toByte(), bytes[5])
        // bit 0 (start) → bytes 0..2 all 0x00
        assertEquals(0, bytes[0].toInt())
        assertEquals(0, bytes[2].toInt())
    }

    @Test
    fun `tx frame at 300 baud is six bytes per bit`() {
        val bytes = buildTxFrameBytes(0x01, 300)!!
        assertEquals(60, bytes.size)
        assertEquals(0, bytes[0].toInt())          // start bit region
        assertEquals(0xFF.toByte(), bytes[6])      // data bit 0 = 1
    }

    @Test
    fun `tx frame rejects invalid addresses and bauds`() {
        assertNull(buildTxFrameBytes(0x80, 50))
        assertNull(buildTxFrameBytes(0x01, 400))
        assertNull(buildTxFrameBytes(-1, 50))
        assertNull(buildTxFrameBytes(0x01, 0))
        assertNull(buildTxFrameBytes(0x01, -50))
    }

    // ── buildTxFrameBytes edge cases ──

    @Test
    fun `tx frame handles boundary addresses 0x00 and 0x7F`() {
        // 0x00: zero ones → even → parity bit set (0x80)
        assertArrayEquals(byteArrayOf(0x80.toByte()), buildTxFrameBytes(0x00, 5)!!)
        // 0x7F: seven ones → odd → parity 0, byte unchanged
        assertArrayEquals(byteArrayOf(0x7F), buildTxFrameBytes(0x7F, 5)!!)
    }

    @Test
    fun `txByteWithParity gives odd total ones for all addresses`() {
        for (address in 0..0x7F) {
            val byte = txByteWithParity(address).toInt().and(0xFF)
            // 7 address bits + parity bit 7 → total ones must be ODD
            val ones = Integer.bitCount(byte)
            assertEquals("address 0x%02X".format(address), 1, ones % 2)
        }
    }

    @Test
    fun `tx frame sizes for every supported baud`() {
        for (address in intArrayOf(0x00, 0x01, 0x03, 0x7F)) {
            assertEquals("addr 0x%02X @5".format(address), 1, buildTxFrameBytes(address, 5)!!.size)
            assertEquals("addr 0x%02X @50".format(address), 10, buildTxFrameBytes(address, 50)!!.size)
            assertEquals("addr 0x%02X @150".format(address), 30, buildTxFrameBytes(address, 150)!!.size)
            assertEquals("addr 0x%02X @300".format(address), 60, buildTxFrameBytes(address, 300)!!.size)
        }
    }

    @Test
    fun `tx frame at 5 baud embeds parity in bit7 for every address`() {
        for (address in 0..0x7F) {
            val bytes = buildTxFrameBytes(address, 5)!!
            assertEquals(1, bytes.size)
            assertEquals("addr 0x%02X".format(address), txByteWithParity(address), bytes[0])
        }
    }

    @Test
    fun `tx frame at 50 baud maps frame bits to bytes`() {
        // 0x03: start(0) + 1,1,0,0,0,0,0 + parity(1) + stop(1)
        val bytes = buildTxFrameBytes(0x03, 50)!!
        // Bit regions (byte per bit): start=0, data0=1, data1=1, parity=1, stop=1
        assertEquals(0x00, bytes[0].toInt())
        assertEquals(0xFF.toByte(), bytes[1])
        assertEquals(0xFF.toByte(), bytes[2])
        assertEquals(0xFF.toByte(), bytes[8])  // parity bit (bit index 8)
        assertEquals(0xFF.toByte(), bytes[9])  // stop bit
    }

    @Test
    fun `tx frames at all rungs agree with build5BaudFrame`() {
        for (address in 0..0x7F) {
            val bits = build5BaudFrame(address)
            for (baud in intArrayOf(50, 150, 300)) {
                val bytesPerBit = when (baud) { 50 -> 1; 150 -> 3; else -> 6 }
                val bytes = buildTxFrameBytes(address, baud)!!
                assertEquals(10 * bytesPerBit, bytes.size)
                for (i in bits.indices) {
                    val fill = if (bits[i]) 0xFF.toByte() else 0x00
                    for (j in 0 until bytesPerBit) {
                        assertEquals("addr 0x%02X @%d bit $i byte $j".format(address, baud, i, j),
                            fill, bytes[i * bytesPerBit + j])
                    }
                }
            }
        }
    }

    // ── txDurationMs: every rung yields ~2000ms for the frame ──

    @Test
    fun `tx duration is 2000ms per frame on every supported rung`() {
        assertEquals(2000L, txDurationMs(1, 5))   // 1 byte = 10 bits × 200ms
        assertEquals(2000L, txDurationMs(10, 50)) // 10 bytes
        assertEquals(2000L, txDurationMs(30, 150))
        assertEquals(2000L, txDurationMs(60, 300))
        assertEquals(0L, txDurationMs(10, 0))
    }

    @Test
    fun `tx duration of a single bit is 200ms on every TX rung`() {
        assertEquals(200L, txDurationMs(1, 50))
        assertEquals(200L, txDurationMs(3, 150))
        assertEquals(200L, txDurationMs(6, 300))
    }

    @Test
    fun `tx duration handles empty and invalid inputs`() {
        assertEquals(0L, txDurationMs(0, 50))   // no bytes → no time
        assertEquals(0L, txDurationMs(10, 0))   // baud 0
        assertEquals(0L, txDurationMs(10, -300))// negative baud
        // Normal data bauds compute too (used for frame tail timing)
        assertEquals(100L, txDurationMs(1, 100)) // 10 bits / 100 baud = 100ms
    }

    @Test
    fun `keyword response uses short KWP1281 form first`() {
        assertArrayEquals(
            byteArrayOf(0x75),
            buildKeywordResponse(0x01, 0x8A.toByte(), KeywordResponseMode.KWP1281_SHORT)
        )
    }

    @Test
    fun `keyword response builds full compatibility fallback`() {
        assertArrayEquals(
            byteArrayOf(0xFE.toByte(), 0x55, 0x75, 0x55),
            buildKeywordResponse(0x01, 0x8A.toByte(), KeywordResponseMode.ISO14230_FULL)
        )
        assertArrayEquals(
            byteArrayOf(0xED.toByte(), 0x55, 0x3C, 0x55),
            buildKeywordResponse(0x12, 0xC3.toByte(), KeywordResponseMode.ISO14230_FULL)
        )
    }
}
