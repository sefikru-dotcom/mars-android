package ru.mars.vag.util

/**
 * Utility functions for K-Line / KWP1281 communication.
 */

/** Compute 0xFF complement for KWP1281 ACK */
fun Byte.complement(): Byte = (0xFF - this.toInt().and(0xFF)).toByte()

/**
 * Keyword acknowledgement variants seen on legacy VAG K-Line controllers.
 *
 * [KWP1281_SHORT] is the normal KWP1281 reply. [ISO14230_FULL] is retained
 * as a retry-only compatibility path for ECUs which remain silent after the
 * short reply despite completing slow init.
 */
enum class KeywordResponseMode {
    KWP1281_SHORT,
    ISO14230_FULL
}

/**
 * Build the tester response after ECU sync bytes `0x55 key1 key2`.
 *
 * Pure function — keeps byte-level handshake behaviour unit-testable without
 * a USB cable. For `0x01 0x8A`, the variants are `[0x75]` and
 * `[0xFE, 0x55, 0x75, 0x55]` respectively.
 */
fun buildKeywordResponse(
    key1: Byte,
    key2: Byte,
    mode: KeywordResponseMode
): ByteArray = when (mode) {
    KeywordResponseMode.KWP1281_SHORT -> byteArrayOf(key2.complement())
    KeywordResponseMode.ISO14230_FULL -> byteArrayOf(
        key1.complement(),
        0x55,
        key2.complement(),
        0x55
    )
}

/** Timing constants */
object KLineTiming {
    /** Timeout waiting for response after sending a block (ms) */
    const val RESPONSE_TIMEOUT_MS = 500L

    /** Bit duration for 5-baud init: 1/5 = 200 ms */
    const val BAUD5_BIT_MS = 200L

    /**
     * Delay between the ECU's keyword and the tester's `~key2` (ms).
     *
     * Measured LIVE on a working FTDI KKL link (Golf/Bora IV cluster 0x17,
     * key 0x01 0x8A): the cluster sends its keyword TWICE (~25ms apart) and
     * only accepts `~key2` after the second copy. 0-30ms → ACK_TIMEOUT (too
     * early, the cluster re-sends its keyword); 50-80ms → ID block received.
     * VASYA-DIAGNOST's VD.CFG `KW2Delay=30` is measured from the END of the
     * keyword exchange (~+25ms), which matches this ~55-60ms total.
     */
    const val KEYWORD_RESPONSE_DELAY_MS = 60L

    /** ECU inter-byte spacing for the sync/key bytes (VD.CFG `BInt=55` ≈ W3). */
    const val KEYWORD_INTER_BYTE_MS = 55L

    /** Inter-command delay after a completed command (VD.CFG `EDel=1300`). */
    const val INTER_COMMAND_DELAY_MS = 1300L
}

/**
 * Build a 10-bit serial frame for 5-baud transmission (ISO 9141-2 / KWP1281).
 * Format: start(0) + 7 data bits (LSB first) + odd parity + stop(1).
 * Bit duration is 200ms (5 baud).
 *
 * Pure function — unit-testable without hardware.
 */
fun build5BaudFrame(address: Int): BooleanArray {
    val bits = BooleanArray(10)
    bits[0] = false // Start bit (low)
    // 7 data bits, LSB first
    for (i in 0..6) bits[i + 1] = (address shr i) and 1 == 1
    // Odd parity: total number of 1s in the 7 data bits must be ODD,
    // so the parity bit is set when the data has an EVEN number of 1s.
    val ones = (0..6).count { bits[it + 1] }
    bits[8] = ones % 2 == 0
    bits[9] = true // Stop bit (high)
    return bits
}

/**
 * Build the 5-baud init frame for the TX method: the address is sent as
 * ordinary UART data at a LOW baud rate (5 / 50 / 150 / 300), where each
 * UART byte is ~200ms and thus represents one 5-baud bit.
 *
 * Byte-per-bit mapping (all at 8N1):
 *  - 5 baud:   one byte; the UART frame (start + 8 data + stop) IS the
 *              10-bit 5-baud frame. The 8th data bit carries the odd parity
 *              for the ECU (7 data bits + parity must sum to odd), so we set
 *              bit 7 when the address has an even number of 1s.
 *  - 50 baud:  one byte per bit (byte duration = 200ms = exactly one bit).
 *  - 150 baud: three bytes per bit (byte = 66.7ms; the ECU samples mid-bit,
 *              which lands mid-byte of the middle byte).
 *  - 300 baud: six bytes per bit (byte = 33.3ms). Mid-bit sampling lands at
 *              a byte boundary (start bit = LOW), so "1" bits read as 0 —
 *              this is a best-effort last resort for edge-detecting ECUs.
 *
 * Pure function — unit-testable without hardware.
 */
fun buildTxFrameBytes(address: Int, baud: Int): ByteArray? {
    if (address !in 0..0x7F) return null
    return when (baud) {
        5 -> byteArrayOf(txByteWithParity(address))
        50 -> bitsToBytes(build5BaudFrame(address), 1)
        150 -> bitsToBytes(build5BaudFrame(address), 3)
        300 -> bitsToBytes(build5BaudFrame(address), 6)
        else -> null
    }
}

/** Address byte with odd parity stuffed into bit 7 (used for the 5-baud TX frame). */
fun txByteWithParity(address: Int): Byte {
    val parityOne = Integer.bitCount(address) % 2 == 0 // need odd total: 1s + parity
    return (if (parityOne) address or 0x80 else address).toByte()
}

private fun bitsToBytes(bits: BooleanArray, bytesPerBit: Int): ByteArray {
    val out = ByteArray(bits.size * bytesPerBit)
    for (i in bits.indices) {
        val fill: Byte = if (bits[i]) 0xFF.toByte() else 0x00
        for (j in 0 until bytesPerBit) out[i * bytesPerBit + j] = fill
    }
    return out
}

/**
 * Duration (ms) of the physical transmission of [bytes] at [baud] (8N1: 10 bits/byte).
 */
fun txDurationMs(bytes: Int, baud: Int): Long =
    if (baud <= 0) 0L else (bytes.toLong() * 10_000L) / baud
