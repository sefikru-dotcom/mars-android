package ru.mars.vag.protocol

import ru.mars.vag.util.complement
import java.io.ByteArrayOutputStream

/**
 * KWP1281 frame builder and parser.
 *
 * Block format:
 *   | len | ~len | blkCtr | ~blkCtr | title | ~title | <data...> | 0x03 |
 *
 * Every byte except the 0x03 end marker must be ACKed by the receiver
 * sending its complement (0xFF - byte).
 */
class Kwp1281Frame(
    /** Block counter (0-255, wraps around) */
    private var blockCounter: Int = 0
) {
    /** Number of bytes in the last received data payload */
    var lastDataSize: Int = 0
        private set

    /** Title byte of the last received block */
    var lastTitle: Byte = 0
        private set

    /**
     * Build a KWP1281 request block.
     *
     * @param title  Command byte (e.g. 0x29 for group reading)
     * @param data   Optional payload data
     * @return Complete block as ByteArray ready to send
     */
    fun buildBlock(title: Byte, data: ByteArray = byteArrayOf()): ByteArray {
        val blockCounterByte = blockCounter.toByte()
        blockCounter = (blockCounter + 1) and 0xFF

        val len = 3 + data.size // len byte + blkCtr + title + payload
        val lenByte = len.toByte()

        val stream = ByteArrayOutputStream()
        stream.write(lenByte.toInt().and(0xFF))
        stream.write(lenByte.complement().toInt().and(0xFF))
        stream.write(blockCounterByte.toInt().and(0xFF))
        stream.write(blockCounterByte.complement().toInt().and(0xFF))
        stream.write(title.toInt().and(0xFF))
        stream.write(title.complement().toInt().and(0xFF))
        if (data.isNotEmpty()) {
            stream.write(data)
        }
        stream.write(0x03) // Block end marker

        return stream.toByteArray()
    }

    /**
     * Parse a received KWP1281 block — strict finite automaton by `len`.
     *
     * Full format:  len, ~len, blkCtr, ~blkCtr, title, ~title, data..., 0x03
     * ACK-stripped: len, blkCtr, title, data..., 0x03
     *
     * Strategy (as in Vasya/VCDS): the first byte is `len` (the count of
     * bytes that follow it before the 0x03 end marker). We try the FULL
     * format first (with complement headers) by validating complementarity;
     * if the complements don't match, we fall back to the ACK-stripped
     * format. This avoids the old heuristic that broke when a data byte
     * accidentally equalled a complement — the title was then read from the
     * wrong offset and the payload truncated.
     *
     * @param raw Raw bytes received (after echo removal and ACK processing)
     * @return Parsed data payload (without header and end marker)
     */
    fun parseBlock(raw: ByteArray): ParseResult {
        if (raw.isEmpty()) return ParseResult.Error("Empty block")

        val len = raw[0].toInt().and(0xFF)
        // Sanity check: length should be reasonable (3-255)
        if (len < 3 || len > 255) {
            return ParseResult.Error("Invalid block length: $len")
        }

        // Try FULL format: len, ~len, blk, ~blk, title, ~title, data..., 0x03
        // Validate that bytes 1,3,5 are complements of 0,2,4 respectively.
        val fullFormatValid = raw.size >= 6 &&
            raw[1].toInt().and(0xFF) == (0xFF - len) &&
            raw[3].toInt().and(0xFF) == (0xFF - raw[2].toInt().and(0xFF)) &&
            raw[5].toInt().and(0xFF) == (0xFF - raw[4].toInt().and(0xFF))

        val title: Int
        val dataStart: Int

        if (fullFormatValid) {
            title = raw[4].toInt().and(0xFF)
            dataStart = 6
        } else {
            // ACK-stripped or malformed: len, blk, title, data..., 0x03
            // Guard against short buffers.
            if (raw.size < 3) {
                return ParseResult.Error("Block too short for stripped format: ${raw.size}B")
            }
            title = raw[2].toInt().and(0xFF)
            dataStart = 3
        }

        lastTitle = title.toByte()
        lastDataSize = (len - 3).coerceAtLeast(0)

        // The payload runs from dataStart up to (but not including) the 0x03
        // end marker. With a valid `len`, the expected end index is
        // dataStart + (len - 3) — i.e. the byte at that position should be 0x03.
        val expectedEndIdx = dataStart + (len - 3)
        if (expectedEndIdx < raw.size && raw[expectedEndIdx].toInt().and(0xFF) == 0x03) {
            val data = if (expectedEndIdx > dataStart) raw.copyOfRange(dataStart, expectedEndIdx) else byteArrayOf()
            return ParseResult.Data(title.toByte(), data)
        }

        // 0x03 not where `len` predicts — fall back to scanning for it,
        // but bound the search to the predicted payload size to avoid
        // grabbing a 0x03 that is actually payload data.
        val searchLimit = minOf(raw.size, dataStart + (len - 3) + 1)
        val endIdx = (dataStart until searchLimit).firstOrNull { raw[it].toInt().and(0xFF) == 0x03 }
        if (endIdx != null && endIdx > dataStart) {
            val data = raw.copyOfRange(dataStart, endIdx)
            return ParseResult.Data(title.toByte(), data)
        }

        // No end marker within the predicted window — return whatever data we
        // have up to the end of the buffer (best-effort, logged upstream).
        val data = if (raw.size > dataStart) raw.copyOfRange(dataStart, raw.size) else byteArrayOf()
        return ParseResult.Data(title.toByte(), data)
    }

    fun reset() {
        blockCounter = 0
    }
}

sealed class ParseResult {
    data class Data(val title: Byte, val payload: ByteArray) : ParseResult()
    data class Error(val message: String) : ParseResult()
}
