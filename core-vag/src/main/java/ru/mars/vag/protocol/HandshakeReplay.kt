package ru.mars.vag.protocol

import ru.mars.vag.util.KeywordResponseMode
import ru.mars.vag.util.buildKeywordResponse

/**
 * How viable a keyword-response step is for the captured ECU answer.
 *
 * Pure analysis of the raw capture — no USB involved:
 *  - [OK] — the step can be sent and the window is live (keys valid; for the
 *    primary short reply the ECU already produced data right after the keys,
 *    which on the real Golf 4 cluster trace means the window is active).
 *  - [PARTIAL] — the reply bytes are computable but the keyword window is
 *    non-standard (keys do not complement each other), so acceptance is
 *    uncertain without a live round-trip.
 *  - [TIMEOUT] — the step's reply would contain a 0x00 byte (K-line break),
 *    so the ECU would never parse it; that path cannot work as-is.
 */
enum class ReplayStepStatus { OK, PARTIAL, TIMEOUT }

/**
 * One replay step of the KWP1281 keyword-response path: the exact bytes the
 * tester would put on the wire, and why.
 */
data class HandshakeReplayStep(
    val title: String,
    val description: String,
    val bytes: ByteArray,
    /** v3.15.0: viability of this step from the capture alone. */
    val status: ReplayStepStatus = ReplayStepStatus.OK,
    /** Human-readable reason for [status]. */
    val statusReason: String = ""
)

/** Role of a single raw byte in the captured slow-init answer. */
enum class TimelineRole(val short: String) {
    /** Bytes before the 0x55 sync — bus noise / init lead-in. */
    NOISE("N"),
    /** The 0x55 sync byte of the keyword window. */
    SYNC("S"),
    /** First keyword byte after the sync. */
    KEY1("K1"),
    /** Second keyword byte after the sync. */
    KEY2("K2"),
    /** ECU data produced right after the keys (early reply). */
    EARLY("E")
}

/** One raw byte of the captured answer with its timeline role. */
data class ReplayTimelineEntry(
    val offset: Int,
    val byte: Int,
    val role: TimelineRole
)

/**
 * Result of replaying the keyword path against a CAPTURED ECU slow-init answer.
 *
 * Pure analysis — no USB involved. The coordinator can re-run the keyword
 * window of a real 0x17 (cluster) answer on the device and see exactly which
 * reply bytes would be sent, without reconnecting to the car.
 */
data class HandshakeReplay(
    val address: Int,
    val syncIndex: Int,
    val key1: Int,
    val key2: Int,
    val earlyBytes: ByteArray,
    val steps: List<HandshakeReplayStep>,
    val notes: List<String>,
    /** v3.15.0: every raw byte of the capture with its role (NOISE/SYNC/KEY1/KEY2/EARLY). */
    val timeline: List<ReplayTimelineEntry> = emptyList()
)

/**
 * Analyze a captured slow-init ECU response (`… 0x55 key1 key2 …`).
 *
 * Mirrors the exact path Kwp1281Interface.completeHandshake takes:
 *  - [KeywordResponseMode.KWP1281_SHORT] (just `~key2`) is sent FIRST,
 *  - [KeywordResponseMode.ISO14230_FULL] (four bytes) is the retry-only
 *    compatibility path for ECUs which stay silent after the short reply.
 *
 * v3.15.0: each step gets a [ReplayStepStatus] and the raw capture is exposed
 * as a byte-by-byte [ReplayTimelineEntry] timeline for the console UI.
 *
 * @return null when no valid `0x55 key1 key2` triple is present (noise only).
 */
fun analyzeHandshakeReplay(raw: ByteArray, address: Int): HandshakeReplay? {
    val syncIdx = raw.indexOf(0x55.toByte())
    if (syncIdx < 0 || raw.size <= syncIdx + 2) return null

    val k1 = raw[syncIdx + 1].toInt().and(0xFF)
    val k2 = raw[syncIdx + 2].toInt().and(0xFF)
    val early = if (raw.size > syncIdx + 3) {
        raw.copyOfRange(syncIdx + 3, raw.size)
    } else {
        byteArrayOf()
    }

    val key1Byte = raw[syncIdx + 1]
    val key2Byte = raw[syncIdx + 2]
    val shortBytes = buildKeywordResponse(key1Byte, key2Byte, KeywordResponseMode.KWP1281_SHORT)
    val fullBytes = buildKeywordResponse(key1Byte, key2Byte, KeywordResponseMode.ISO14230_FULL)

    val (shortStatus, shortReason) = shortStepStatus(k1, k2, early.isNotEmpty())
    val (fullStatus, fullReason) = fullStepStatus(k1, k2, early.isNotEmpty())

    val steps = listOf(
        HandshakeReplayStep(
            title = "KWP1281_SHORT",
            description = "первый ответ — только ~key2 (${shortBytes.size} байт)",
            bytes = shortBytes,
            status = shortStatus,
            statusReason = shortReason
        ),
        HandshakeReplayStep(
            title = "ISO14230_FULL",
            description = "совместимость-ретрай — 4 байта (только если ECU молчит после ~key2)",
            bytes = fullBytes,
            status = fullStatus,
            statusReason = fullReason
        )
    )

    val notes = mutableListOf<String>()
    if (k1 + k2 != 0xFF) {
        notes += "ключи не дополняют друг друга (k1=0x%02X + k2=0x%02X ≠ 0xFF) — нестандартный keyword window".format(k1, k2)
    }
    if (early.isNotEmpty()) {
        notes += "ECU отправил %d байт сразу после ключей (ранний ответ): %s".format(
            early.size, early.toHex())
    }

    val timeline = raw.mapIndexed { index, byte ->
        val role = when {
            index < syncIdx -> TimelineRole.NOISE
            index == syncIdx -> TimelineRole.SYNC
            index == syncIdx + 1 -> TimelineRole.KEY1
            index == syncIdx + 2 -> TimelineRole.KEY2
            else -> TimelineRole.EARLY
        }
        ReplayTimelineEntry(index, byte.toInt().and(0xFF), role)
    }

    return HandshakeReplay(address, syncIdx, k1, k2, early, steps, notes, timeline)
}

/**
 * Status of the primary short reply: a 0x00 break byte (key2 = 0xFF) kills it;
 * otherwise an early ECU answer right after the keys means the window is live.
 */
private fun shortStepStatus(k1: Int, k2: Int, earlyAnswer: Boolean): Pair<ReplayStepStatus, String> = when {
    k2 == 0xFF -> ReplayStepStatus.TIMEOUT to
        "~key2 = 0x00 (break на K-line) — ECU не примет короткий ответ"
    earlyAnswer -> ReplayStepStatus.OK to
        "ECU ответил сразу после ключей — окно активно, короткий ответ ляжет в него"
    k1 + k2 != 0xFF -> ReplayStepStatus.PARTIAL to
        "ключи не дополняют друг друга — нестандартный keyword window, приём под вопросом"
    else -> ReplayStepStatus.OK to "ключи дополняют друг друга — штатный keyword window"
}

/**
 * Status of the ISO14230 full compatibility retry: a break byte in the reply
 * (~key1 or ~key2 = 0x00) makes it invalid; an already-answered ECU makes the
 * retry unnecessary (it exists only for ECUs silent after the short reply).
 */
private fun fullStepStatus(k1: Int, k2: Int, earlyAnswer: Boolean): Pair<ReplayStepStatus, String> = when {
    k1 == 0xFF || k2 == 0xFF -> ReplayStepStatus.TIMEOUT to
        "~key1 или ~key2 = 0x00 (break на K-line) — 4-байтовый ретрай невозможен"
    earlyAnswer -> ReplayStepStatus.OK to
        "ECU уже ответил после ключей — ретрай не требуется"
    k1 + k2 != 0xFF -> ReplayStepStatus.PARTIAL to
        "ключи не дополняют друг друга — нестандартный keyword window, приём под вопросом"
    else -> ReplayStepStatus.OK to "4-байтовый ретрай валиден"
}

/** Compact one-line raw-byte timeline, e.g. "00 00 00 00 55[S] 01[K1] 8A[K2] 55[E] 01[E] 8A[E]". */
fun HandshakeReplay.formatTimeline(): String = buildString {
    for (entry in timeline) {
        if (entry.offset > 0) append(' ')
        append("%02X".format(entry.byte))
        if (entry.role != TimelineRole.NOISE) append("[${entry.role.short}]")
    }
}

/**
 * Human-readable multi-line summary of the replay: keys, per-step status with
 * the exact reply bytes, early ECU data and keyword-window notes (v3.16.0).
 *
 * Pure — shared by the live-capture replay path (Kwp1281Interface) and the
 * offline trace replay path (DiagnosticConsoleViewModel), so both render
 * identically.
 */
fun HandshakeReplay.summarize(): String = buildString {
    appendLine("Replay 0x%02X: key1=0x%02X key2=0x%02X".format(address, key1, key2))
    for (step in steps) {
        val mark = when (step.status) {
            ReplayStepStatus.OK -> "✓"
            ReplayStepStatus.PARTIAL -> "⚠"
            ReplayStepStatus.TIMEOUT -> "✗"
        }
        appendLine("• ${step.title} $mark (${step.status.name}): ${step.bytes.toHex()} — ${step.description}")
        if (step.statusReason.isNotEmpty()) {
            appendLine("    ${step.statusReason}")
        }
    }
    if (earlyBytes.isNotEmpty()) {
        appendLine("• ранний ответ ECU (${earlyBytes.size}B): ${earlyBytes.toHex()}")
    }
    if (notes.isEmpty()) {
        appendLine("• ключи дополняют друг друга — штатный keyword window")
    } else {
        for (note in notes) appendLine("• $note")
    }
}

private fun ByteArray.toHex(): String = joinToString(" ") { "%02X".format(it) }
