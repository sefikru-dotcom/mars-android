package ru.mars.vag.protocol

import android.util.Log
import ru.mars.vag.service.DiagnosticLogger
import ru.mars.vag.usb.KLineState
import ru.mars.vag.usb.UsbManager
import ru.mars.vag.util.KLineTiming
import ru.mars.vag.util.KeywordResponseMode
import ru.mars.vag.util.build5BaudFrame
import ru.mars.vag.util.buildKeywordResponse
import ru.mars.vag.util.buildTxFrameBytes
import ru.mars.vag.util.complement
import ru.mars.vag.util.txDurationMs
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.IOException

/**
 * KWP1281 protocol interface for VAG K-Line communication.
 *
 * Uses BREAK-based 5-baud slow init (reliable for FT232RL/CH340).
 * Based on domnulvlad/KLineKWP1281Lib and NefMoto open source.
 *
 * Init methods (chosen by UsbManager.discoverKLineMethod, verified on RX):
 *  - "DTR" / "DTR_INV": DTR bit-banging (inverted polarity for cables with an
 *    inverting transceiver, e.g. the classic BC547 driver).
 *  - "RTS": RTS bit-banging (some cables use RTS instead of DTR).
 *  - "BREAK": BREAK bit-banging (original method, genuine FTDI cables).
 *  - "TX": the address is sent as ORDINARY serial data at a low baud rate
 *    (5/50/150/300 — whichever the chip supports). Works on cheap KKL cables
 *    where only TX is wired to the K-line driver. At 50 baud one byte is
 *    exactly 200ms = one 5-baud bit, so the frame is emulated precisely.
 */
class Kwp1281Interface constructor(
    private val usbManager: UsbManager,
    private val logger: DiagnosticLogger
) {
    companion object {
        private const val TAG = "KWP1281"
        private const val SYNC_BYTE = 0x55
        /** Wait up to 1200ms for sync byte after 5-baud init (old ECUs can be very slow) */
        private const val SYNC_TIMEOUT_MS = 1200L
        /** Probe mode sync timeout — 800ms for fast scanning (was 600, increased for old ECUs) */
        private const val PROBE_SYNC_TIMEOUT_MS = 800L
        /** Wait after 5-baud frame before listening (old ECUs need time to switch baud) */
        private const val ECU_SWITCH_DELAY_MS = 200L
        /** Low baud rates probed for the TX-5baud method (chip-dependent support) */
        private val TX_BAUDS = intArrayOf(5, 50, 150, 300)
    }

    private val frame = Kwp1281Frame()

    private val _sessionState = MutableStateFlow(KwpSessionState.DISCONNECTED)
    val sessionState: StateFlow<KwpSessionState> = _sessionState.asStateFlow()

    private var currentBaudRate: Int = 10400
    private var currentModuleAddress: Int = 0x01

    /**
     * Initialize communication with a control module.
     *
     * Strategy:
     *   1. Discover the K-line control line that ACTUALLY drives the line LOW
     *      (verified against RX feedback — see UsbManager.discoverKLineMethod).
     *      The control line is a property of the CABLE and is cached per USB
     *      connection. Blindly picking DTR silently breaks 5-baud init on
     *      cables where DTR/RTS are not wired to the driver stage.
     *   2. Try the verified method at the ECU bauds: 10400 (most VAG),
     *      9600 (rare), 4800 (very old Motronic/EDC). The 5-baud init itself
     *      is bit-banged and baud-agnostic — the baud only matters for
     *      listening to the ECU's reply.
     *   3. If a baud worked before (learnedBaud), try it first with the full
     *      sync timeout, then fall back to the others (probe timeout).
     *
     * @param fastProbe If true, ONLY try the two most common bauds (10400, 4800)
     *                  with the verified method. Used while the car/cable shows
     *                  zero response — keeps a doomed scan at ~85s instead of
     *                  several minutes.
     */
    suspend fun initModule(moduleAddress: Int, fastProbe: Boolean = false): Boolean {
        if (!usbManager.isReady()) {
            Log.e(TAG, "USB not ready for init")
            return false
        }

        currentModuleAddress = moduleAddress
        _sessionState.value = KwpSessionState.INITIALIZING
        frame.reset()
        keywordResponseMode = KeywordResponseMode.KWP1281_SHORT
        keywordRetryRequested = false

        // Discover which K-line control line actually pulls the line LOW.
        usbManager.setKLine(false) // Ensure idle HIGH
        delay(5)
        val klineMethod = usbManager.discoverKLineMethod()
        usbManager.setKLine(false)
        // Verbose per-init detail → DEBUG (Diagnostic Console shows it via logger.log)
        Log.d(TAG, "K-Line control method: $klineMethod")
        logger.log("KLINE", "METHOD", klineMethod ?: "NONE")

        if (klineMethod == null) {
            Log.e(TAG, "No K-Line control method available")
            _sessionState.value = KwpSessionState.DISCONNECTED
            usbManager.updateKLineState(KLineState.Failed("нет метода управления K-line"))
            return false
        }

        // The control line is a cable property — fix the learned method so
        // baud learning below is the only per-ECU variable.
        learnedMethod = klineMethod

        // Baud matrix: learned baud first (if any), then the common ones.
        val bauds = when {
            fastProbe -> intArrayOf(10400, 4800)
            learnedBaud > 0 -> {
                val list = mutableListOf(learnedBaud)
                for (b in intArrayOf(10400, 9600, 4800)) if (b != learnedBaud) list.add(b)
                list.toIntArray()
            }
            else -> intArrayOf(10400, 9600, 4800)
        }

        for (baud in bauds) {
            usbManager.setBaudRate(baud)
            currentBaudRate = baud
            delay(20)
            // Full sync timeout only for the learned baud with a known-working
            // method; probe timeout elsewhere keeps the scan fast.
            val probe = fastProbe || baud != learnedBaud

            // Old ECUs (esp. clusters after an interrupted session) often
            // ignore the FIRST 5-baud init and wake on the second/third try.
            // Retry the learned baud a few times before falling through.
            val attempts = if (baud == learnedBaud) 3 else 1
            var success = false
            for (attempt in 1..attempts) {
                if (attempt > 1) {
                    delay(300)
                    usbManager.setBaudRate(baud)
                    currentBaudRate = baud
                    delay(20)
                }
                if (tryInitWithMethod(klineMethod, moduleAddress, probe = probe)) {
                    success = true
                    break
                }
                // A valid sync followed by no response to ~key2 means this
                // ECU requires a fresh 5-baud init before the full keyword
                // form. Do the retry through the normal init path rather than
                // injecting a second answer into an expired exchange.
                if (keywordRetryRequested && keywordResponseMode == KeywordResponseMode.KWP1281_SHORT) {
                    keywordResponseMode = KeywordResponseMode.ISO14230_FULL
                    keywordRetryRequested = false
                    logger.log("KLINE", "COMP_REINIT",
                        "0x%02X — retrying slow init with full keyword response".format(moduleAddress))
                    delay(300)
                    usbManager.setBaudRate(baud)
                    currentBaudRate = baud
                    if (tryInitWithMethod(klineMethod, moduleAddress, probe = probe)) {
                        success = true
                        break
                    }
                }
            }
            if (success) {
                learnedBaud = baud
                _sessionState.value = KwpSessionState.CONNECTED
                usbManager.updateKLineState(KLineState.Active)
                logger.log("KLINE", "OK", "0x%02X @ %d baud (method %s)".format(
                    moduleAddress, baud, klineMethod))
                return true
            }
        }

        // Verification may have picked a line that responds on RX, but a
        // different driver stage is needed for the ECU wakeup (rare). Try the
        // other lines at 10400 before giving up.
        if (!fastProbe) {
            for (method in listOf("DTR", "DTR_INV", "RTS", "BREAK", "TX")) {
                if (method == klineMethod) continue
                usbManager.setBaudRate(10400)
                currentBaudRate = 10400
                delay(20)
                if (tryInitWithMethod(method, moduleAddress, probe = true)) {
                    learnedMethod = method
                    learnedBaud = 10400
                    _sessionState.value = KwpSessionState.CONNECTED
                    usbManager.updateKLineState(KLineState.Active)
                    logger.log("KLINE", "OK", "0x%02X @ 10400 (fallback method %s)".format(
                        moduleAddress, method))
                    return true
                }
            }
        }

        // Raw sniff — just listen for anything (last resort)
        Log.d(TAG, "All init methods exhausted — trying raw sniff for 0x%02X".format(moduleAddress))
        logger.log("KLINE", "SNIFF", "0x%02X — all methods failed, raw sniff".format(moduleAddress))
        val sniffData = rawSniff(1500)
        if (sniffData.isNotEmpty()) {
            Log.d(TAG, "Sniff got ${sniffData.size} bytes: ${sniffData.toHex()}")
            if (tryHandshakeFromSniff(sniffData)) {
                _sessionState.value = KwpSessionState.CONNECTED
                usbManager.updateKLineState(KLineState.Active)
                Log.d(TAG, "✓ 0x%02X (sniff+handshake)".format(moduleAddress))
                return true
            }
        }

        _sessionState.value = KwpSessionState.DISCONNECTED
        currentModuleAddress = 0
        try { usbManager.purgeBuffers() } catch (_: Exception) {}
        logger.log("KLINE", "FAIL", "0x%02X — all methods exhausted".format(moduleAddress))
        usbManager.updateKLineState(
            KLineState.Failed("0x%02X — ECU не ответил на init".format(moduleAddress)))
        Log.e(TAG, "✗ All methods failed for 0x%02X".format(moduleAddress))
        return false
    }

    // ==================== Init method helpers ====================

    /** Learned working method+baud from previous successful init */
    @Volatile private var learnedMethod: String? = null
    @Volatile private var learnedBaud: Int = 0

    /** Keyword response selected for the current complete slow-init attempt. */
    private var keywordResponseMode = KeywordResponseMode.KWP1281_SHORT
    /** Set only after valid sync plus an empty short-response read. */
    private var keywordRetryRequested = false

    /** Block received right after the slow-init handshake — some ECUs push the
     *  ID block immediately, without waiting for a CONNECT command. Consumed
     *  by readModuleInfo (ConnectionService). */
    @Volatile private var pendingIdBlock: ByteArray? = null

    /** Last raw ECU slow-init answer (… 0x55 key1 key2 …) captured during
     *  [detectSyncAndHandshake] / [tryHandshakeFromSniff] — kept for the
     *  Diagnostic Console's "Replay handshake" (no new connection needed). */
    @Volatile private var lastHandshakeRaw: ByteArray? = null
    @Volatile private var lastHandshakeAddress: Int = 0

    /** Last captured ECU handshake answer, or null if no slow-init ran yet. */
    fun getLastHandshakeRaw(): ByteArray? = lastHandshakeRaw

    /** Module address the last captured handshake answer belongs to. */
    fun getLastHandshakeAddress(): Int = lastHandshakeAddress

    /**
     * Re-run the keyword-response path against the LAST captured ECU answer
     * without touching the wire: short KWP1281 reply first, ISO14230_FULL
     * compatibility retry second, plus notes on the keyword window and any
     * early ECU data. Every step is logged to [DiagnosticLogger]. Returns a
     * human-readable summary (or null when no valid 0x55 triple was saved).
     */
    fun replayLastHandshake(): String? {
        val raw = lastHandshakeRaw ?: return null
        val replay = analyzeHandshakeReplay(raw, lastHandshakeAddress) ?: return null
        logger.log("REPLAY", "RAW", "0x%02X — %dB saved, sync@%d".format(
            replay.address, raw.size, replay.syncIndex))
        for (step in replay.steps) {
            logger.log("REPLAY", step.title, "${step.description}: ${step.bytes.toHex()}")
        }
        for (note in replay.notes) {
            logger.log("REPLAY", "NOTE", note)
        }
        if (replay.earlyBytes.isNotEmpty()) {
            logger.log("REPLAY", "EARLY", "${replay.earlyBytes.size}B: ${replay.earlyBytes.toHex()}")
        }
        // v3.16.0: summary rendering lives in the pure HandshakeReplay.summarize()
        // so the offline trace replay path renders identically (no USB needed).
        return replay.summarize()
    }

    /** Consume the block that arrived right after the slow-init handshake. */
    fun takePendingIdBlock(): ByteArray? {
        val b = pendingIdBlock
        pendingIdBlock = null
        return b
    }

    /** Parse a raw response block (e.g. one captured right after handshake). */
    fun parseResponse(raw: ByteArray): ParseResult = frame.parseBlock(raw)

    /**
     * Run a 5-baud init using [method] at the currently set baud rate.
     * The K-line control line is a cable property, so the same method is
     * reused across bauds and addresses. Caches the method+baud on success.
     */
    private suspend fun tryInitWithMethod(method: String, address: Int, probe: Boolean): Boolean =
        withContext(Dispatchers.IO) {
            val ok = when (method) {
                "DTR_INV" -> dtrInitInternal(address, inverted = true, probe)
                "RTS" -> rtsInitInternal(address, probe)
                "BREAK" -> breakInitInternal(address, probe)
                "TX" -> txInitInternal(address, probe)
                else -> dtrInitInternal(address, inverted = false, probe)
            }
            if (ok) {
                learnedMethod = method
                learnedBaud = currentBaudRate
            }
            ok
        }

    /**
     * Core DTR 5-baud init. Sends wakeup + address frame via DTR line.
     * @param inverted If true, DTR polarity is reversed (DTR=true → K-line HIGH)
     * @param probe If true, use shorter sync timeout (fast probing)
     */
    private suspend fun dtrInitInternal(address: Int, inverted: Boolean, probe: Boolean): Boolean {
        usbManager.resetEcho()
        usbManager.purgeBuffers()

        // In inverted mode: LOW = setDtr(false), HIGH = setDtr(true)
        fun setLine(low: Boolean) {
            if (inverted) usbManager.setDtr(!low) else usbManager.setDtr(low)
        }

        // W1: wakeup — pull K-line LOW for 35ms
        setLine(true)
        delay(35)
        setLine(false)

        // W0: idle HIGH for 25ms
        delay(25)

        // Send 10-bit frame at 5 baud via DTR toggling
        val bits = build5BaudFrame(address)
        for (bit in bits) {
            setLine(!bit) // bit=true→HIGH (idle), bit=false→LOW
            delay(KLineTiming.BAUD5_BIT_MS)
        }
        setLine(false) // Ensure idle HIGH
        delay(1)

        // Drain the 0x00 break noise generated by the 5-baud frame, THEN wait
        // for the ECU to switch baud. The drain must happen BEFORE the switch
        // delay: the ECU cannot reply until its stop bit completes (~200ms
        // later), while the noise arrives within ~20ms — draining after the
        // delay risked eating a fast ECU response.
        delay(20)
        usbManager.readCollected()
        delay(ECU_SWITCH_DELAY_MS - 20)

        return detectSyncAndHandshake(probe = probe)
    }

    /**
     * RTS-based 5-baud init. Some cables use RTS instead of DTR for K-line.
     */
    private suspend fun rtsInitInternal(address: Int, probe: Boolean): Boolean {
        usbManager.resetEcho()
        usbManager.purgeBuffers()

        // W1: wakeup via RTS
        usbManager.setRts(true)  // RTS=1 → transistor ON → K-line LOW
        delay(35)
        usbManager.setRts(false) // HIGH idle

        delay(25)

        // 5-baud via RTS toggling
        val bits = build5BaudFrame(address)
        for (bit in bits) {
            usbManager.setRts(!bit)
            delay(KLineTiming.BAUD5_BIT_MS)
        }
        usbManager.setRts(false)
        delay(1)

        // Drain the 0x00 break noise generated by the 5-baud frame, THEN wait
        // for the ECU to switch baud. The drain must happen BEFORE the switch
        // delay: the ECU cannot reply until its stop bit completes (~200ms
        // later), while the noise arrives within ~20ms — draining after the
        // delay risked eating a fast ECU response.
        delay(20)
        usbManager.readCollected()
        delay(ECU_SWITCH_DELAY_MS - 20)

        return detectSyncAndHandshake(probe = probe)
    }

    /**
     * BREAK-based 5-baud init (original method). Useful for genuine FTDI cables.
     */
    private suspend fun breakInitInternal(address: Int, probe: Boolean): Boolean {
        usbManager.resetEcho()
        usbManager.purgeBuffers()

        // W1: wakeup via BREAK (K-line LOW = BREAK on)
        usbManager.setBreak(true)
        delay(35)
        usbManager.setBreak(false)

        delay(25)

        // 5-baud via BREAK toggling
        val bits = build5BaudFrame(address)
        for (bit in bits) {
            usbManager.setBreak(!bit)
            delay(KLineTiming.BAUD5_BIT_MS)
        }
        usbManager.setBreak(false)
        delay(1)

        // Drain the 0x00 break noise generated by the 5-baud frame, THEN wait
        // for the ECU to switch baud. The drain must happen BEFORE the switch
        // delay: the ECU cannot reply until its stop bit completes (~200ms
        // later), while the noise arrives within ~20ms — draining after the
        // delay risked eating a fast ECU response.
        delay(20)
        usbManager.readCollected()
        delay(ECU_SWITCH_DELAY_MS - 20)

        return detectSyncAndHandshake(probe = probe)
    }

    /**
     * TX-5BAUD init — sends the 5-baud address frame as ORDINARY serial data.
     *
     * Works on cheap KKL cables where TX is the ONLY line wired to the
     * K-line driver (DTR/RTS/BREAK do nothing). The frame is sent at the
     * LOWEST baud rate the chip accepts (5/50/150/300), where each byte
     * takes ~200ms and thus represents one 5-baud bit:
     *
     *  - 5 baud:   a single 8N1 byte IS the 10-bit 5-baud frame (the 8th data
     *              bit carries the odd parity for the ECU).
     *  - 50 baud:  one byte per bit (CH340 supports 50 — byte = exactly 200ms).
     *  - 150 baud: three bytes per bit (mid-bit sampling lands mid-byte).
     *  - 300 baud: six bytes per bit — last resort, edge-detecting ECUs only.
     *
     * Timing: the ECU detects the start edge, samples bits on a 200ms clock,
     * waits W4, then answers at [currentBaudRate]. We switch back to
     * [currentBaudRate] just before the frame ends so the sync byte is caught.
     */
    private suspend fun txInitInternal(address: Int, probe: Boolean): Boolean {
        usbManager.resetEcho()
        usbManager.purgeBuffers()

        val txBaud = pickTxBaud()
        if (txBaud == null) {
            logger.log("KLINE", "TX_BAUD", "no low baud (5/50/150/300) supported by this chip")
            return false
        }

        val bytes = buildTxFrameBytes(address, txBaud) ?: return false

        logger.log("KLINE", "TX_5B",
            "0x%02X emulated at %d baud (%d bytes, ~%dms)".format(
                currentModuleAddress, txBaud, bytes.size, txDurationMs(bytes.size, txBaud)))

        try {
            // Longer USB timeout for low-baud TX: at 300 baud the frame is
            // 60 bytes ≈ 2s of physical transmission and small TX FIFOs
            // (CH340 = 32B) accept it gradually — the default 1000ms would
            // time out mid-frame.
            val timeoutMs = if (txBaud == 300) 3000 else 1000
            usbManager.write(bytes, timeoutMs)
        } catch (e: IOException) {
            Log.w(TAG, "TX-5baud write failed: ${e.message}")
            return false
        }
        val frameMs = txDurationMs(bytes.size, txBaud)

        // Wait until the ECU has sampled the stop bit (~9.5 bit times), then
        // drop the echo/break noise and switch to the ECU's data rate. The
        // ECU answers after W4 (25-50ms) — the sync timeout catches it.
        delay((frameMs - 100).coerceAtLeast(50))
        usbManager.resetEcho()
        usbManager.purgeBuffers()
        usbManager.setBaudRate(currentBaudRate)
        delay(20)

        return detectSyncAndHandshake(probe = probe)
    }

    /** Pick the lowest baud the chip accepts for TX-frame emulation (5→50→150→300). */
    private fun pickTxBaud(): Int? {
        for (b in TX_BAUDS) {
            if (usbManager.trySetBaudRate(b)) {
                logger.log("KLINE", "TX_BAUD", "chip accepts $b baud")
                return b
            }
        }
        return null
    }

    /**
     * Raw sniff: just listen on the serial port for any data.
     * Useful for diagnosing whether the cable/car connection works at all.
     */
    private suspend fun rawSniff(timeoutMs: Long): ByteArray {
        usbManager.resetEcho()
        usbManager.purgeBuffers()

        // Try wakeup to prompt ECU to talk
        usbManager.setKLine(true)
        delay(25)
        usbManager.setKLine(false)
        delay(100)

        return readRawUntilStable(timeoutMs)
    }

    /**
     * Try to complete handshake from sniffed data.
     * If we got lucky and captured a 0x55 sync pattern, try to complete.
     */
    private suspend fun tryHandshakeFromSniff(data: ByteArray): Boolean {
        val syncIdx = data.indexOf(SYNC_BYTE.toByte())
        if (syncIdx < 0 || data.size <= syncIdx + 2) return false

        val key1 = data[syncIdx + 1]
        val key2 = data[syncIdx + 2]
        lastHandshakeRaw = data
        lastHandshakeAddress = currentModuleAddress
        Log.d(TAG, "Handshake from sniff: key1=0x%02X key2=0x%02X".format(
            key1.toInt().and(0xFF), key2.toInt().and(0xFF)))

        return sendKeywordResponse(key1, key2, keywordResponseMode)
    }

    /**
     * Read bytes until a `0x55 key1 key2` sync triple is buffered, returning
     * as soon as it is complete rather than after a long "stability" gap.
     *
     * VASYA-DIAGNOST answers the keyword within ~30ms of key2 (KW2Delay=30);
     * the 120ms stability wait used by [readRawUntilStable] is too slow, which
     * makes a live ECU re-send its keyword (captured as `55 01 8A 55 01 8A`)
     * and the handshake then fails with ACK_TIMEOUT. Polling here keeps the
     * reply inside the keyword window while still tolerating a fragmented
     * response (0x55 first, key bytes later).
     */
    private suspend fun readSyncTriple(timeoutMs: Long): ByteArray {
        val buffer = mutableListOf<Byte>()
        val deadline = System.currentTimeMillis() + timeoutMs
        var lastDataAt = System.currentTimeMillis()
        while (System.currentTimeMillis() < deadline) {
            val chunk = usbManager.readCollected()
            if (chunk.isNotEmpty()) {
                buffer.addAll(chunk.toList())
                lastDataAt = System.currentTimeMillis()
                val idx = buffer.indexOf(SYNC_BYTE.toByte())
                if (idx >= 0 && buffer.size >= idx + 3) {
                    return buffer.toByteArray()
                }
            } else if (buffer.isNotEmpty() &&
                       System.currentTimeMillis() - lastDataAt >= 120) {
                // Stability gap with no 0x55 — exit fast instead of burning the
                // full timeout on a silent ECU (matches readRawUntilStable).
                break
            }
            delay(5)
        }
        return buffer.toByteArray()
    }

    /**
     * Read sync byte and complete handshake at the current baud rate.
     *
     * The ECU responds to 5-baud init with: 0x55 + key1 + key2. KWP1281
     * normally expects only `~key2`. Some legacy VAG ECUs remain silent after
     * that correct reply and accept the ISO 14230-style four-byte response;
     * that sequence is therefore a compatibility retry, never the first send.
     *
     * Key improvements:
     * - Uses readRawUntilStable for multi-burst responses
     * - Longer timeout (1200ms) for slow/old ECUs
     * - Probe mode uses shorter timeout (600ms) for fast scanning
     * - Handles fragmented responses (0x55 first, then key bytes later)
     * - Drains the full TX echo before reading any ECU response
     *
     * @param probe If true, use shorter timeout (fast probing mode)
     */
    private suspend fun detectSyncAndHandshake(probe: Boolean = false): Boolean {
        val timeout = if (probe) PROBE_SYNC_TIMEOUT_MS else SYNC_TIMEOUT_MS

        // Collect data and return the moment a `0x55 key1 key2` triple is
        // buffered, so the keyword is answered within its window. Waiting for
        // the full 120ms "stability" gap (readRawUntilStable) makes a live ECU
        // re-send its keyword and the handshake fails with ACK_TIMEOUT.
        val rawData = readSyncTriple(timeout)
        if (rawData.isEmpty()) {
            Log.d(TAG, "No response from ECU @ $currentBaudRate baud after 5-baud init")
            logger.log("KLINE", "NO_RESP", "0x%02X @ %d baud — no data within %dms".format(
                currentModuleAddress, currentBaudRate, timeout))
            return false
        }

        // Keep the answer for the Diagnostic Console's "Replay handshake".
        lastHandshakeRaw = rawData
        lastHandshakeAddress = currentModuleAddress

        Log.d(TAG, "Raw response @ $currentBaudRate baud (${rawData.size} bytes): ${rawData.toHex()}")
        logger.log("KLINE", "RAW", "${rawData.size}B @ %d: %s".format(currentBaudRate, rawData.toHex()))

        // Look for 0x55 sync byte — may be preceded by noise (0x00 or garbage)
        var syncIdx = rawData.indexOf(SYNC_BYTE.toByte())
        var effectiveData = rawData // Track combined data for accurate logging

        // If no 0x55 found in first batch, wait a bit more (some ECUs are slow)
        if (syncIdx < 0) {
            Log.d(TAG, "No 0x55 in first batch, waiting for more data...")
            delay(50)
            val extra = usbManager.readCollected()
            if (extra.isNotEmpty()) {
                Log.d(TAG, "Got ${extra.size} extra bytes: ${extra.toHex()}")
                effectiveData = rawData + extra
                lastHandshakeRaw = effectiveData
                syncIdx = effectiveData.indexOf(SYNC_BYTE.toByte())
                if (syncIdx >= 0 && effectiveData.size > syncIdx + 2) {
                    return completeHandshake(
                        effectiveData[syncIdx + 1], effectiveData[syncIdx + 2], effectiveData)
                }
            }
        }

        if (syncIdx < 0 || effectiveData.size <= syncIdx + 2) {
            // Bytes received but no valid 0x55 sync — log for diagnostics
            val preview = if (effectiveData.size <= 8) effectiveData.toHex() else effectiveData.take(8).toByteArray().toHex() + "..."
            Log.d(TAG, "No sync pattern 0x55 in response (got ${effectiveData.size} bytes: $preview)")
            logger.log("KLINE", "NO_SYNC",
                "0x%02X — no 0x55 in ${effectiveData.size}B @ %d baud: $preview".format(
                    currentModuleAddress, currentBaudRate))
            return false
        }

        val key1 = effectiveData[syncIdx + 1]
        val key2 = effectiveData[syncIdx + 2]

        return completeHandshake(key1, key2, effectiveData)
    }

    /**
     * Complete the KWP1281 handshake: validate keys and send complement.
     */
    internal suspend fun completeHandshake(key1: Byte, key2: Byte, rawData: ByteArray? = null): Boolean {
        val k1 = key1.toInt().and(0xFF)
        val k2 = key2.toInt().and(0xFF)

        // Per-byte handshake logging (INFO level) — the user sees the real
        // byte exchange in the log, so a "K-line is silent" vs "keys wrong"
        // distinction is visible without the cable.
        logger.log("KLINE", "SYNC_BYTE", "0x%02X — sync byte 0x55 found".format(currentModuleAddress))
        logger.log("KLINE", "KEY1", "0x%02X (key word LSB)".format(k1))
        logger.log("KLINE", "KEY2", "0x%02X (key word HSB)".format(k2))

        // Sanity check: key bytes should look reasonable (not 0x00 or 0xFF for both)
        if (k1 == 0x00 && k2 == 0x00) {
            Log.w(TAG, "Both key bytes are 0x00 — likely noise, not valid sync")
            logger.log("KLINE", "BAD_KEYS", "0x%02X — key1=0x00 key2=0x00 (noise?)".format(
                currentModuleAddress))
            return false
        }

        // Key bytes are complements: key1 + key2 should ≈ 0xFF (not always exact but close)
        val sum = k1 + k2
        if (sum != 0xFF && k1 != 0xFF - k2) {
            Log.d(TAG, "Key complement check: key1=0x%02X key2=0x%02X sum=0x%02X (not exact)".format(k1, k2, sum))
            // Don't reject — some ECUs have non-standard keys
        }

        Log.d(TAG, "Sync OK: key1=0x%02X key2=0x%02X".format(k1, k2))
        logger.log("KLINE", "SYNC", "0x%02X — 0x55 found, key1=0x%02X key2=0x%02X, total %dB".format(
            currentModuleAddress, k1, k2, rawData?.size ?: 0))

        // KWP1281's normal response is just ~key2. The FT232R / Golf 4 trace
        // reaches this point reliably but the cluster stays silent afterwards.
        // In that exact case, request a *fresh* slow init with the full
        // compatibility response. A second answer in the same exchange can be
        // too late because legacy ECUs time out their keyword window quickly.
        val responseMode = keywordResponseMode
        val early = readHandshakeResponse(key1, key2, responseMode)
        if (early.isEmpty() && responseMode == KeywordResponseMode.KWP1281_SHORT) {
            keywordRetryRequested = true
            logger.log("KLINE", "COMP_RETRY",
                "0x%02X — no ACK/ID after ~key2; reinitializing with full keyword response".format(
                    currentModuleAddress))
            return false
        }

        if (early.isNotEmpty()) {
            pendingIdBlock = early
            Log.d(TAG, "Early response after handshake (${early.size}B): ${early.toHex()}")
            logger.log("KLINE", "EARLY", "0x%02X — %dB after %s: %s".format(
                currentModuleAddress, early.size, responseMode.name, early.toHex()))

            // The ECU waits for an ack command block after its own block
            // (blafusel.de: without it the ECU drops the connection in ~500ms).
            // Acknowledging keeps the session alive; the ECU's ack reply (if
            // any) is harmless — the next sendBlock purges it.
            try {
                val ackBlock = frame.buildBlock(Kwp1281Constants.Kwp1281Titles.ACK)
                usbManager.resetEcho()
                usbManager.purgeBuffers()
                usbManager.write(ackBlock)
                waitForEcho(ackBlock.size)
                logger.log("KLINE", "EARLY_ACK", "ack command block sent (${ackBlock.size}B)")
            } catch (e: Exception) {
                Log.w(TAG, "Early ack block failed: ${e.message}")
            }
        }

        Log.d(TAG, "Handshake complete for 0x%02X using %s".format(
            currentModuleAddress, responseMode.name))
        return true
    }

    /** Send one keyword response, wait for its echo, then collect early ECU data. */
    private suspend fun readHandshakeResponse(
        key1: Byte,
        key2: Byte,
        mode: KeywordResponseMode
    ): ByteArray {
        // Answer the keyword within its window. The cluster sends its keyword
        // twice (~25ms apart) and only accepts ~key2 after the second copy:
        // 0-30ms → ACK_TIMEOUT, 50-80ms → ID block (measured live on a
        // Golf/Bora IV cluster over an FTDI KKL link). See KLineTiming.
        delay(KLineTiming.KEYWORD_RESPONSE_DELAY_MS)
        if (!sendKeywordResponse(key1, key2, mode)) return byteArrayOf()

        // Some ECUs respond with ACK (0x09) or ID data (0xF6) before CONNECT.
        // Read and acknowledge it before the next command purges the buffer.
        delay(10)
        return readWithAckProcessing(600)
    }

    /**
     * Send a keyword response with a clean echo counter. The byte-counted echo
     * path matters for FTDI KKL: reading before every echo returns can route the
     * ECU's first reply into the echo buffer and silently lose it.
     */
    private suspend fun sendKeywordResponse(
        key1: Byte,
        key2: Byte,
        mode: KeywordResponseMode
    ): Boolean {
        val response = buildKeywordResponse(key1, key2, mode)
        val description = response.toHex()
        logger.log("KLINE", "COMP", "sending ${mode.name}: $description")
        return try {
            usbManager.resetEcho()
            usbManager.write(response)
            waitForEcho(response.size)
            true
        } catch (e: IOException) {
            logger.log("KLINE", "COMP_ERR", "${mode.name}: ${e.message ?: "USB write failed"}")
            false
        }
    }

    /** Wait for the expected echoed TX bytes, with enough slack for USB buffering. */
    private suspend fun waitForEcho(expectedBytes: Int) {
        val timeoutMs = 100L + expectedBytes * 25L
        val echoDeadline = System.currentTimeMillis() + timeoutMs
        while (usbManager.echoPendingCount() > 0 && System.currentTimeMillis() < echoDeadline) {
            delay(2)
        }
        if (usbManager.echoPendingCount() > 0) {
            logger.log("KLINE", "ECHO_TIMEOUT",
                "${usbManager.echoPendingCount()}/$expectedBytes keyword echo bytes pending")
        }
    }

    /**
     * Read raw bytes from serial port, waiting until data stops arriving
     * or timeout is reached. Keeps collecting multi-burst responses.
     *
     * Strategy: poll every 10ms, accumulate all data. When no new data
     * arrives for 120ms (inter-byte gap, safe for very old ECUs),
     * consider the response complete.
     *
     * @param totalTimeoutMs Maximum total time to wait for data
     */
    private suspend fun readRawUntilStable(totalTimeoutMs: Long): ByteArray {
        val buffer = mutableListOf<Byte>()
        val deadline = System.currentTimeMillis() + totalTimeoutMs
        var consecutiveEmptyPolls = 0

        while (System.currentTimeMillis() < deadline) {
            val chunk = usbManager.readCollected()
            if (chunk.isNotEmpty()) {
                buffer.addAll(chunk.toList())
                consecutiveEmptyPolls = 0
            } else if (buffer.isNotEmpty()) {
                consecutiveEmptyPolls++
                // No new data for 120ms (12 × 10ms polls) — safer for old ECUs
                if (consecutiveEmptyPolls >= 12) {
                    break
                }
            }
            delay(10)
        }

        return buffer.toByteArray()
    }

    /**
     * Send a KWP1281 block and receive the response.
     *
     * Protocol flow:
     * 1. Build block (header + payload + 0x03 end marker)
     * 2. Reset echo counter (echoes are auto-routed to a separate buffer)
     * 3. Write block
     * 4. Read response with per-byte ACK processing
     *
     * Echo handling: the UsbManager routes echoed bytes (from our own
     * transmission on the single-wire K-Line) to a dedicated echo buffer
     * using a byte counter. ECU response bytes go to the data collector.
     * This is the standard approach used by VCDS-class tools.
     */
    suspend fun sendBlock(title: Byte, data: ByteArray = byteArrayOf()): ParseResult {
        if (_sessionState.value != KwpSessionState.CONNECTED) {
            return ParseResult.Error("Not connected to module")
        }

        return withContext(Dispatchers.IO) {
            try {
                val block = frame.buildBlock(title, data)
                Log.d(TAG, ">> ${block.toHex()}")
                logger.log("KLINE", "TX_BLOCK", "0x%02X — %s".format(
                    currentModuleAddress, block.toHex()))

                // Purge buffers and reset echo counter before sending
                usbManager.purgeBuffers()
                usbManager.resetEcho()

                // Send the block
                usbManager.write(block)

                // CRITICAL: wait for the FULL echo of our block before reading
                // the response. The K-line is half-duplex — while the echo of
                // our TX bytes is still pending (bytesEchoed < bytesSent), the
                // byte counter routes incoming RX bytes to the ECHO buffer,
                // which silently eats the first bytes of the ECU's response.
                // A 7-byte block takes ~7ms+USB latency to echo back, so the
                // old fixed delay(2) always lost the reply (ACK_TIMEOUT 0B).
                val echoDeadline = System.currentTimeMillis() + 300
                while (usbManager.echoPendingCount() > 0 && System.currentTimeMillis() < echoDeadline) {
                    delay(2)
                }
                delay(5) // Small settle for the echo counter to fully sync

                // Read response with ACK processing
                val response = readWithAckProcessing()

                if (response.isEmpty()) {
                    return@withContext ParseResult.Error("No response from module")
                }

                Log.d(TAG, "<< ${response.toHex()}")
                logger.log("KLINE", "RX_BLOCK", "0x%02X — %s".format(
                    currentModuleAddress, response.toHex()))
                frame.parseBlock(response)
            } catch (e: IOException) {
                Log.e(TAG, "Block send IO error: ${e.message}")
                _sessionState.value = KwpSessionState.DISCONNECTED
                ParseResult.Error("IO error: ${e.message}")
            } catch (e: Exception) {
                Log.e(TAG, "Block send failed: ${e.message}")
                ParseResult.Error("Error: ${e.message}")
            }
        }
    }

    /**
     * Read response bytes with proper ACK handling.
     *
     * KWP1281 protocol: for each byte received (except 0x03 end marker),
     * we must send its complement as acknowledgment. The ECU waits for
     * our ACK before sending the next byte.
     *
     * Echo handling: the echo counter in UsbManager automatically routes
     * our ACK echoes to the echo buffer. We only see ECU response bytes
     * in the data collector. A small delay after each ACK keeps the
     * counter in sync (echo arrives before the ECU's next byte).
     *
     * NOTE: 0x09 is NOT stripped here — in KWP1281 it is the *title* of an
     * "ack command" block (len=3, payload empty), not a standalone prefix.
     * parseBlock handles such blocks fine (payload empty → caller retries).
     */
    private suspend fun readWithAckProcessing(timeoutMs: Long = 3000): ByteArray {
        val result = mutableListOf<Byte>()
        val deadline = System.currentTimeMillis() + timeoutMs // 3s for old ECUs

        while (System.currentTimeMillis() < deadline) {
            val chunk = usbManager.readCollected()
            if (chunk.isEmpty()) {
                delay(5)
                continue
            }

            for (byte in chunk) {
                result.add(byte)

                // Check for end marker
                if (byte.toInt().and(0xFF) == 0x03) {
                    return result.toByteArray()
                }

                // Send ACK (complement of received byte)
                try {
                    usbManager.write(byteArrayOf(byte.complement()))
                } catch (_: IOException) {
                    Log.w(TAG, "ACK send failed for byte 0x%02X".format(byte))
                }

                // CRITICAL: wait for the ACK echo before reading the next byte.
                // The echo counter increments on write(), so without waiting the
                // ECU's response bytes get routed to the echo buffer and lost.
                // This was the root cause of "ACK_TIMEOUT 0B" on long ID blocks (~40B).
                val echoDeadline = System.currentTimeMillis() + 50
                while (usbManager.echoPendingCount() > 0 && System.currentTimeMillis() < echoDeadline) {
                    delay(2)
                }
            }
        }

        // Timeout — return whatever we collected
        Log.w(TAG, "readWithAckProcessing timeout after ${result.size} bytes")
        logger.log("KLINE", "ACK_TIMEOUT",
            "readWithAckProcessing timeout, got ${result.size} bytes")
        return result.toByteArray()
    }

    suspend fun disconnect() {
        if (_sessionState.value == KwpSessionState.CONNECTED) {
            try {
                usbManager.purgeBuffers()
                usbManager.resetEcho()
                sendBlock(Kwp1281Constants.Kwp1281Titles.DISCONNECT)
                delay(50)
            } catch (_: Exception) { }
        }
        frame.reset()
        _sessionState.value = KwpSessionState.DISCONNECTED
        currentModuleAddress = 0
        // Purge any remaining data after disconnect
        try { usbManager.purgeBuffers() } catch (_: Exception) {}
        try { usbManager.resetEcho() } catch (_: Exception) {}
    }

    /**
     * Read a measuring block group from the connected module.
     *
     * KWP1281 group reading returns 4 measuring values per group.
     * Each value is typically 1-2 bytes, presented as A,B,C,D fields.
     *
     * @param groupNumber Group number to read (1-255, typically 0-99 for engine)
     * @return Raw byte array of group data, or null on failure
     */
    suspend fun readGroup(groupNumber: Int): ByteArray? {
        if (_sessionState.value != KwpSessionState.CONNECTED) {
            Log.e(TAG, "Not connected — cannot read group")
            return null
        }

        return withContext(Dispatchers.IO) {
            try {
                // GROUP_READING (0x29) + group number byte
                val result = sendBlock(
                    Kwp1281Constants.Kwp1281Titles.GROUP_READING,
                    byteArrayOf(groupNumber.toByte())
                )

                when (result) {
                    is ParseResult.Data -> {
                        if (result.title == Kwp1281Constants.Kwp1281Titles.RESPONSE_GROUP_READING ||
                            result.title == Kwp1281Constants.Kwp1281Titles.GROUP_READING) {
                            result.payload
                        } else {
                            // Some modules respond with data under original title
                            result.payload
                        }
                    }
                    is ParseResult.Error -> {
                        Log.w(TAG, "Group read failed: ${result.message}")
                        null
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Group read error: ${e.message}")
                null
            }
        }
    }

    /**
     * Read multiple groups sequentially, returning parsed values.
     * Used for live data dashboards.
     *
     * Each group read includes echo drain inside sendBlock, so this
     * just sequences the reads with a small gap between them.
     */
    suspend fun readGroups(groupNumbers: IntArray): Map<Int, ByteArray?> {
        val results = mutableMapOf<Int, ByteArray?>()
        for (group in groupNumbers) {
            if (_sessionState.value != KwpSessionState.CONNECTED) break
            results[group] = readGroup(group)
            delay(80) // Gap between group reads — ECU needs time to process
        }
        return results
    }

    private fun ByteArray.toHex(): String = joinToString(" ") { "%02X".format(it) }

    fun cleanup() { /* resources cleaned up via disconnect() */ }
}
