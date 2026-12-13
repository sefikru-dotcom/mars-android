package ru.mars.vag.protocol

/**
 * One captured ECU slow-init answer (`… 0x55 key1 key2 …`) extracted from a
 * SAVED DiagnosticLogger trace — the offline source for "Replay saved trace"
 * (v3.16.0). Replaying from a saved capture needs neither the cable nor the
 * car, which makes the handshake UI validatable without hardware.
 */
data class TraceHandshakeCapture(
    /** Module address the capture belongs to (0 when the trace gives no hint). */
    val address: Int,
    /** Baud rate the capture was read at (10400 on the real Golf 4 trace). */
    val baudRate: Int,
    /** Timestamp of the `[KLINE] RAW` line, e.g. `2026-08-09 17:05:04.970`. */
    val timestamp: String,
    /** Raw captured bytes exactly as they arrived from the ECU. */
    val raw: ByteArray
) {
    /** True when a complete `0x55 key1 key2` triple is present. */
    val hasSyncTriple: Boolean
        get() {
            val idx = raw.indexOf(0x55.toByte())
            return idx >= 0 && raw.size > idx + 2
        }

    /**
     * Bytes the ECU produced right after the keys (early answer) — the signal
     * that the keyword window was live. -1 when there is no valid triple.
     */
    val earlyByteCount: Int
        get() {
            val idx = raw.indexOf(0x55.toByte())
            return if (hasSyncTriple) raw.size - (idx + 3) else -1
        }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is TraceHandshakeCapture) return false
        return address == other.address && baudRate == other.baudRate &&
            timestamp == other.timestamp && raw.contentEquals(other.raw)
    }

    override fun hashCode(): Int =
        31 * (31 * (31 * address + baudRate) + timestamp.hashCode()) + raw.contentHashCode()
}

/**
 * Pure parser for saved DiagnosticLogger traces (v3.16.0).
 *
 * Recognises the exact journal format the app itself writes
 * (`DiagnosticLogger.log`): `[timestamp] [CATEGORY] EVENT | detail`.
 * Slow-init captures are the `[KLINE] RAW | <N>B @ <baud>: HH HH …` lines;
 * the module address is resolved from context — the `0xNN` of surrounding
 * KLINE/SCAN/CONNECT lines, preferring the `SYNC | 0xNN` confirmation that
 * follows a successful capture in the real trace.
 *
 * No USB, no Android dependencies — fully unit-testable offline.
 */
object HandshakeTraceLoader {

    /** Bundled real Golf 4 cluster (0x17) trace shipped in the app assets. */
    const val GOLF4_CLUSTER_TRACE_ASSET = "golf4_cluster_0x17_trace.txt"

    /** `[ts] [CATEGORY] EVENT | rest` — DiagnosticLogger line shape. */
    private val lineRegex =
        Regex("""^\[([^\]]+)]\s*\[([^\]]+)]\s+([A-Z_]+)\s*(?:\|\s*(.*))?$""")

    /** `<N>B @ <baud>: HH HH …` — the detail of a `[KLINE] RAW` line. */
    private val rawDetailRegex =
        Regex("""(\d+)B\s*@\s*(\d+):\s*([0-9A-Fa-f ]+)""")

    /** `SYNC | 0xNN` — authoritative address confirmation right after a capture. */
    private val syncConfirmRegex =
        Regex("""\bSYNC\s*\|\s*0x([0-9A-Fa-f]{2})(?![0-9A-Fa-f])""")

    /** First `0xNN` module address inside a detail line. */
    private val addressRegex =
        Regex("""0x([0-9A-Fa-f]{2})(?![0-9A-Fa-f])""")

    /** Categories whose details carry a module address (NOT USB: vid=0x403 is not one). */
    private val addressCategories = setOf("KLINE", "SCAN", "CONNECT")

    /**
     * Extract every slow-init RAW capture from a saved trace text, in trace
     * order. Unknown/garbled lines (comments, previews, USB noise) are skipped.
     */
    fun parseCaptures(traceText: String): List<TraceHandshakeCapture> {
        val lines = traceText.lines()
        val captures = mutableListOf<TraceHandshakeCapture>()
        var address = -1

        for (i in lines.indices) {
            val match = lineRegex.matchEntire(lines[i]) ?: continue
            val (timestamp, category, event, detail) = match.destructured

            // Track the module the trace is currently working on.
            if (category in addressCategories) {
                addressRegex.find(detail)?.let {
                    address = it.groupValues[1].toInt(16)
                }
            }
            if (category != "KLINE" || event != "RAW") continue

            val rawMatch = rawDetailRegex.find(detail) ?: continue
            val size = rawMatch.groupValues[1].toIntOrNull() ?: continue
            val baud = rawMatch.groupValues[2].toIntOrNull() ?: continue
            val bytes = rawMatch.groupValues[3]
                .split(' ')
                .filter { it.isNotBlank() }
                .mapNotNull { it.toIntOrNull(16)?.toByte() }
                .toByteArray()
            if (bytes.isEmpty() || bytes.size != size) continue

            // A successful capture is followed by its SYNC confirmation line
            // carrying the true address — prefer it over the carried context
            // (sniff captures can follow another module's failed attempts).
            val confirmed = lines.drop(i + 1).take(3)
                .mapNotNull { syncConfirmRegex.find(it)?.groupValues?.get(1)?.toIntOrNull(16) }
                .firstOrNull()
            val captureAddress = confirmed ?: if (address >= 0) address else 0

            captures += TraceHandshakeCapture(captureAddress, baud, timestamp, bytes)
        }
        return captures
    }

    /**
     * The capture most worth replaying: a valid `0x55 key1 key2` triple WITH
     * early ECU data (the keyword window was demonstrably live), preferring
     * more early bytes, then the longer capture. The earliest trace position
     * wins ties. null when no capture is replayable.
     */
    fun pickBestCapture(captures: List<TraceHandshakeCapture>): TraceHandshakeCapture? =
        captures
            .filter { it.hasSyncTriple }
            .maxWithOrNull(compareBy({ it.earlyByteCount }, { it.raw.size }))
}
