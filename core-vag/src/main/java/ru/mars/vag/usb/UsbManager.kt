package ru.mars.vag.usb

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager as AndroidUsbManager
import android.util.Log
import com.hoho.android.usbserial.driver.CdcAcmSerialDriver
import com.hoho.android.usbserial.driver.Ch34xSerialDriver
import com.hoho.android.usbserial.driver.Cp21xxSerialDriver
import com.hoho.android.usbserial.driver.FtdiSerialDriver
import com.hoho.android.usbserial.driver.ProlificSerialDriver
import com.hoho.android.usbserial.driver.UsbSerialDriver
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.driver.UsbSerialProber
import com.hoho.android.usbserial.util.SerialInputOutputManager
import ru.mars.vag.service.DiagnosticLogger
import ru.mars.vag.util.KLineMethodSelector
import ru.mars.vag.util.KLineTiming
import ru.mars.vag.util.LineProbeResult
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

class UsbManager constructor(
    private val context: Context,
    private val logger: DiagnosticLogger
) {
    companion object {
        private const val ACTION_USB_PERMISSION = "ru.mars.vag.USB_PERMISSION"
        private const val READ_BUFFER_SIZE = 4096
    }

    private val androidUsbManager: AndroidUsbManager =
        context.getSystemService(Context.USB_SERVICE) as AndroidUsbManager

    private var usbPort: UsbSerialPort? = null
    private var serialIoManager: SerialInputOutputManager? = null
    private var ioScope: CoroutineScope? = null

    private val _usbState = MutableStateFlow<UsbState>(UsbState.Disconnected)
    val usbState: StateFlow<UsbState> = _usbState.asStateFlow()

    /**
     * Real K-line state — separate from [usbState] (UsbState.Ready only means
     * the USB port is open; the K-line may still be dead). Updated by
     * discoverKLineMethod / testKLineControl / Kwp1281Interface.initModule.
     */
    private val _klineState = MutableStateFlow<KLineState>(KLineState.Unknown)
    val klineState: StateFlow<KLineState> = _klineState.asStateFlow()

    /** Chip name ("FTDI", "CH340", "CP210x", "PL2303", ...) for the UI console. */
    @Volatile private var chipType: String? = null

    private val _events = MutableSharedFlow<DiagEvent>(extraBufferCapacity = 100)
    val events: SharedFlow<DiagEvent> = _events.asSharedFlow()

    // Echo tracking — AtomicInteger for thread safety between IO callback and coroutine context
    private val bytesSent = AtomicInteger(0)
    private val bytesEchoed = AtomicInteger(0)
    @Volatile private var echoBuffer = mutableListOf<Byte>()
    // Thread-safe: written by IO callback, read+cleared by coroutine context
    private val dataCollector = mutableListOf<Byte>()
    private val dataLock = Any()

    private val permissionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (ACTION_USB_PERMISSION == intent.action) {
                val device = intent.usbDeviceExtra(AndroidUsbManager.EXTRA_DEVICE)
                if (intent.getBooleanExtra(AndroidUsbManager.EXTRA_PERMISSION_GRANTED, false) && device != null) {
                    connectToDevice(device)
                } else {
                    _usbState.value = UsbState.Error("USB permission denied")
                }
            }
        }
    }

    /**
     * Detach is delivered dynamically because the activity is not exported.
     * Closing here promptly stops SerialInputOutputManager before the USB
     * endpoint disappears, preventing stale Ready state and UsbRequest leaks.
     */
    private val detachReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (AndroidUsbManager.ACTION_USB_DEVICE_DETACHED == intent.action) {
                logger.log("USB", "DETACHED", "USB device removed")
                disconnect()
            }
        }
    }

    init {
        registerNotExported(context, permissionReceiver, IntentFilter(ACTION_USB_PERMISSION))
        registerNotExported(
            context,
            detachReceiver,
            IntentFilter(AndroidUsbManager.ACTION_USB_DEVICE_DETACHED)
        )
    }

    /**
     * Порт-совместимость: `registerReceiver(view, filter, RECEIVER_NOT_EXPORTED)` и
     * `getParcelableExtra(name, Class)` появились только в API 33, а minSdk модуля — 28.
     * Без ветки на 28–32 первый же вызов в init падал бы с NoSuchMethodError.
     * На API 33+ поведение прежнее, приёмники по-прежнему NOT_EXPORTED.
     */
    private fun registerNotExported(
        ctx: Context,
        receiver: BroadcastReceiver,
        filter: IntentFilter
    ) {
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            ctx.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            ctx.registerReceiver(receiver, filter)
        }
    }

    /** То же для извлечения UsbDevice: типизированный API есть лишь с API 33. */
    private fun Intent.usbDeviceExtra(name: String): UsbDevice? =
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            getParcelableExtra(name, UsbDevice::class.java)
        } else {
            @Suppress("DEPRECATION")
            getParcelableExtra(name)
        }

    fun findAndConnect() {
        logger.log("USB", "FIND", "Searching for USB devices...")
        try {
            val availableDrivers = UsbSerialProber.getDefaultProber().findAllDrivers(androidUsbManager)
            logger.log("USB", "FIND_RESULT", "Found ${availableDrivers.size} driver(s)")

            if (availableDrivers.isEmpty()) {
                // Try to list all USB devices for debugging
                val allDevices = androidUsbManager.deviceList
                logger.log("USB", "NO_DRIVER", "No serial drivers found. Total USB devices: ${allDevices.size}")
                allDevices.forEach { (name, device) ->
                    logger.log("USB", "USB_DEV", "name=$name vid=0x${device.vendorId.toString(16)} pid=0x${device.productId.toString(16)} class=${device.deviceClass}")
                }
                _usbState.value = UsbState.Error("Кабель VAG KKL не найден. Проверьте USB-OTG подключение.")
                _klineState.value = KLineState.Failed("USB кабель не найден")
                _events.tryEmit(DiagEvent.Error("USB устройство не найдено. Подключите кабель через OTG."))
                return
            }

            val driver = availableDrivers.first()
            val device = driver.device
            logger.log("USB", "FOUND", "vid=0x${device.vendorId.toString(16)} pid=0x${device.productId.toString(16)} name=${device.productName}")

            if (!androidUsbManager.hasPermission(device)) {
                _usbState.value = UsbState.PermissionRequired
                logger.log("USB", "PERM", "Requesting permission for ${device.deviceName}")
                val permissionIntent = PendingIntent.getBroadcast(
                    context, 0,
                    Intent(ACTION_USB_PERMISSION),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
                androidUsbManager.requestPermission(device, permissionIntent)
                return
            }

            logger.log("USB", "PERM", "Permission already granted, connecting...")
            connectToDevice(device)
        } catch (e: Exception) {
            // Keep the state machine alive on any USB API failure (bad cable,
            // USB stack error) — a crash here would strand the UI forever.
            _usbState.value = UsbState.Error("USB scan error: ${e.message}")
            _klineState.value = KLineState.Failed("USB скан упал: ${e.message}")
            _events.tryEmit(DiagEvent.Error("Ошибка поиска USB: ${e.message}"))
            logger.log("USB", "ERROR", "findAndConnect failed: ${e.message}")
        }
    }

    /**
     * Connect to a specific USB device. Public for intent-based auto-connect.
     */
    fun connectToDevice(device: UsbDevice) {
        _usbState.value = UsbState.Connecting

        try {
            val drivers = UsbSerialProber.getDefaultProber().findAllDrivers(androidUsbManager)
            val driver = drivers.find { it.device.deviceId == device.deviceId }
                ?: run {
                    _usbState.value = UsbState.Error("USB driver not found")
                    return
                }

            val connection = androidUsbManager.openDevice(device)
                ?: run {
                    _usbState.value = UsbState.Error("Failed to open USB device")
                    return
                }

            val port = driver.ports.firstOrNull()
                ?: run {
                    _usbState.value = UsbState.Error("No serial port found on USB device")
                    return
                }

            port.open(connection)
            // K-Line is 3-wire (TX/RX/GND); library defaults to no flow control
            port.setParameters(10400, UsbSerialPort.DATABITS_8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)

            // Set control lines to a known state:
            // K-Line idle = HIGH. DTR/RTS released (false) → transistor OFF → line HIGH.
            try { port.setDTR(false) } catch (_: Exception) {}
            try { port.setRTS(false) } catch (_: Exception) {}

            usbPort = port
            chipType = detectChipType(driver)
            logger.log("USB", "CHIP", chipType ?: "unknown")
            ioScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
            serialIoManager = SerialInputOutputManager(port, object : SerialInputOutputManager.Listener {
                override fun onNewData(data: ByteArray) {
                    handleIncomingData(data)
                }

                override fun onRunError(e: Exception) {
                    _events.tryEmit(DiagEvent.Error("USB read error: ${e.message}"))
                }
            }).apply {
                readBufferSize = READ_BUFFER_SIZE
                ioScope?.launch { start() }
            }

            resetKLineMethod()
            _usbState.value = UsbState.Ready
            _klineState.value = KLineState.Unknown
            _events.tryEmit(DiagEvent.Log("USB кабель подключён и готов"))
            logger.log("USB", "CONNECTED", "port opened, baud=10400, chip=${chipType}")
        } catch (e: Exception) {
            _usbState.value = UsbState.Error("Connection error: ${e.message}")
            _events.tryEmit(DiagEvent.Error("Ошибка подключения: ${e.message}"))
            logger.log("USB", "ERROR", "connect failed: ${e.message}")
        }
    }

    /** Map the driver class to a human-readable chip name (for the diagnostic console). */
    private fun detectChipType(driver: UsbSerialDriver): String = when (driver) {
        is FtdiSerialDriver -> "FTDI (FT232R/FT2232)"
        is Ch34xSerialDriver -> "CH340/CH341"
        is Cp21xxSerialDriver -> "CP210x"
        is ProlificSerialDriver -> "PL2303"
        is CdcAcmSerialDriver -> "CDC-ACM (generic)"
        else -> driver.javaClass.simpleName.removeSuffix("SerialDriver")
    }

    fun getChipType(): String? = chipType

    /** Set the observable K-line state (called by Kwp1281Interface and self-tests). */
    fun updateKLineState(state: KLineState) {
        _klineState.value = state
    }

    private fun handleIncomingData(data: ByteArray) {
        for (byte in data) {
            if (bytesEchoed.get() < bytesSent.get()) {
                synchronized(dataLock) { echoBuffer.add(byte) }
                bytesEchoed.incrementAndGet()
            } else {
                synchronized(dataLock) { dataCollector.add(byte) }
            }
        }
    }

    fun resetEcho() {
        bytesSent.set(0)
        bytesEchoed.set(0)
        synchronized(dataLock) {
            echoBuffer.clear()
            dataCollector.clear()
        }
    }

    /**
     * Number of TX bytes whose echo has NOT arrived yet on RX.
     *
     * While this is > 0, incoming RX bytes are treated as echo and routed to
     * the echo buffer — including the ECU's response, if it arrives before the
     * echo of our last block completes. Callers must wait for this to reach 0
     * (or a short timeout) AFTER writing a block and BEFORE reading the
     * response, otherwise the first response bytes are silently lost.
     */
    fun echoPendingCount(): Int = bytesSent.get() - bytesEchoed.get()

    suspend fun write(data: ByteArray): Int {
        val port = usbPort ?: throw IOException("USB not connected")
        withContext(Dispatchers.IO) {
            port.write(data, 1000)
        }
        bytesSent.addAndGet(data.size)
        return data.size
    }

    /**
     * Write with a custom USB bulk-transfer timeout.
     * Needed by the TX-5baud init: at 300 baud the frame is 60 bytes ≈ 2s of
     * physical transmission, and small TX FIFOs accept it gradually.
     */
    suspend fun write(data: ByteArray, timeoutMs: Int): Int {
        val port = usbPort ?: throw IOException("USB not connected")
        withContext(Dispatchers.IO) {
            port.write(data, timeoutMs)
        }
        bytesSent.addAndGet(data.size)
        return data.size
    }

    suspend fun writeByte(byte: Byte) {
        write(byteArrayOf(byte))
    }

    /**
     * Set or clear the BREAK condition on the serial line.
     * Used for 5-baud init: BREAK = line low (logic 0).
     * Returns true if BREAK was successfully applied.
     */
    fun setBreak(enabled: Boolean): Boolean {
        val port = usbPort ?: return false
        return try {
            port.setBreak(enabled)
            true
        } catch (e: Exception) {
            Log.w("UsbManager", "setBreak($enabled) failed: ${e.message}")
            false
        }
    }

    /**
     * Set DTR line (connected to K-line transistor on KKL cables).
     * For typical NPN transistor driver: DTR=1 → transistor ON → K-line LOW.
     * So setDtr(low=true) sets DTR=1 to pull K-line LOW.
     */
    fun setDtr(low: Boolean): Boolean {
        val port = usbPort ?: return false
        return try {
            port.setDTR(low) // DTR=1 → transistor ON → K-line LOW
            true
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Set RTS line (alternative K-line control).
     * Same polarity as DTR for typical cables.
     */
    fun setRts(low: Boolean): Boolean {
        val port = usbPort ?: return false
        return try {
            port.setRTS(low)
            true
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Pull K-line LOW or HIGH using the VERIFIED method (see [discoverKLineMethod]).
     *
     * The method is chosen by [discoverKLineMethod] — a STRICT verification
     * that the line actually goes LOW: real RX break bytes (0x00) while the
     * line is asserted, or a confirmed TX echo for "TX". Modem-status flag
     * changes and arbitrary RX activity do NOT qualify.
     * setDtr()/setRts() can report success (no exception) even when the
     * control line isn't wired to the K-line transistor driver — observed on
     * FT232R KKL cables where only BREAK pulls the line low.
     * Call discoverKLineMethod() before using setKLine() for 5-baud init.
     *
     * Without a discovered method this returns null — there is deliberately
     * no blind DTR fallback (it hid a dead cable behind 21 timeouts).
     *
     * For "DTR_INV" the polarity is reversed (DTR=0 → K-line LOW, inverting
     * transceiver). For "TX" the line cannot be held statically low — the
     * 5-baud frame is sent as serial data via txInitInternal (Kwp1281Interface),
     * so only the idle-HIGH (release) direction is supported here.
     *
     * Returns the method used (or null if nothing is verified).
     */
    @Volatile private var kLineMethodCache: String? = null
    @Volatile private var kLineMethodTested: Boolean = false

    fun setKLine(low: Boolean): String? {
        // No discovered method = no line control. Never fall back to DTR
        // blindly: on an FT232R KKL cable that silently produces 21 empty
        // timeouts while looking like "the ECU is not answering".
        val method = kLineMethodCache ?: return null
        return when (method) {
            "DTR" -> if (setDtr(low)) "DTR" else null
            "DTR_INV" -> if (setDtr(!low)) "DTR_INV" else null
            "RTS" -> if (setRts(low)) "RTS" else null
            "BREAK" -> if (setBreak(low)) "BREAK" else null
            "TX" -> {
                if (low) {
                    null // TX cannot hold the line low statically — txInitInternal handles it
                } else {
                    // Idle HIGH = release all control lines; UART TX idle is HIGH.
                    try { setDtr(false) } catch (_: Exception) {}
                    try { setRts(false) } catch (_: Exception) {}
                    try { setBreak(false) } catch (_: Exception) {}
                    "TX"
                }
            }
            else -> null
        }
    }

    /** Get the currently active K-line control method (or null if not discovered) */
    fun getKLineMethod(): String? = kLineMethodCache

    /** Whether the current method was verified against real RX feedback */
    fun isKLineMethodVerified(): Boolean = kLineMethodTested

    /** Reset K-line method cache (call when reconnecting USB) */
    fun resetKLineMethod() {
        kLineMethodCache = null
        kLineMethodTested = false
    }

    /**
     * Discover which control line ACTUALLY drives the K-line LOW.
     *
     * Selection is strict: [testKLineControl] is the single source of truth
     * (real 0x00 break bytes on RX while the line is held LOW), and
     * [KLineMethodSelector] applies the priority BREAK → DTR → DTR_INV → RTS,
     * then TX (echo confirmed). BREAK goes first: on genuine FTDI KKL cables
     * it is the only pin wired to the driver stage, and TX_ECHO confirms the
     * TX→K-line→RX path.
     *
     * Weak evidence does NOT select a method. Observed live on an FT232R:
     * "VERIFY_RTS | K-line LOW visible: 0B [] break=false ctrlChanged=true"
     * was accepted as VERIFIED because only modem-status flags changed —
     * RTS was cached, and all 21 addresses timed out while BREAK (proven
     * working by the strict test) was never used.
     *
     * The result is cached per USB connection (the control line is a cable
     * property) and cleared by [resetKLineMethod].
     *
     * @return the chosen method, or null when nothing reacts — callers must
     *         treat null as "кабель не реагирует" and skip the scan.
     * @param preTested results of a [testKLineControl] the caller already ran
     *        (avoids a second 1-second self-test in the same scan start).
     */
    suspend fun discoverKLineMethod(preTested: Map<String, Boolean>? = null): String? {
        val cached = kLineMethodCache
        if (cached != null) return cached

        _klineState.value = KLineState.Testing

        try {
            restoreKLineIdleAll()

            // Strict self-test: per-line held-LOW visibility on RX (0x00
            // break bytes only) + TX echo. A caller that already ran it
            // (ConnectionService before the scan) passes the map in.
            val results = preTested ?: testKLineControl()

            when (val decision = KLineMethodSelector.decide(results)) {
                is KLineMethodSelector.Decision.Chosen -> {
                    kLineMethodCache = decision.method
                    kLineMethodTested = true
                    _klineState.value = KLineState.MethodFound(decision.method, verified = true)
                    restoreKLineIdle(decision.method)
                    logger.log("KLINE", "METHOD_SEL",
                        "${decision.method} (VERIFIED — pulls K-line LOW, results=$results)")
                    // Idle listen: separates "cable dead" from "ECU asleep /
                    // ignition off". Logged at INFO — Log.d never reaches the
                    // release log buffer.
                    probeIdleLine()
                    return decision.method
                }
                is KLineMethodSelector.Decision.Failed -> {
                    // Nothing confirmed → explicit failure, no blind DTR
                    // fallback and no 21-address scan on a dead line.
                    kLineMethodCache = null
                    kLineMethodTested = false
                    _klineState.value = KLineState.Failed(decision.reason)
                    logger.log("KLINE", "METHOD_SEL",
                        "NONE — ${decision.reason} (results=$results)")
                    Log.i("UsbManager", "[KLINE] METHOD_SEL | NONE — ${decision.reason}")
                    return null
                }
            }
        } catch (e: Exception) {
            // A USB hiccup during verification must not crash the init
            // coroutine; report it as a failure instead of guessing a method.
            logger.log("KLINE", "METHOD_ERR", "discoverKLineMethod error: ${e.message}")
            kLineMethodCache = null
            kLineMethodTested = false
            _klineState.value = KLineState.Failed("ошибка проверки K-line: ${e.message}")
            return null
        }
    }

    /** Release every control line — K-line idle HIGH. */
    private fun restoreKLineIdleAll() {
        try { setDtr(false) } catch (_: Exception) {}
        try { setRts(false) } catch (_: Exception) {}
        try { setBreak(false) } catch (_: Exception) {}
    }

    /**
     * Listen to an idle line for 300ms and log `PROBE_IDLE | bytes=N`.
     *
     * bytes > 0 with a verified method means the cable works and the ECU (or
     * something on the bus) is talking; bytes = 0 means the line is silent —
     * ECU asleep, ignition off, or K-line not connected to the car.
     */
    private suspend fun probeIdleLine() {
        try {
            resetEcho()
            purgeBuffers()
            delay(300)
            val idle = readCollected()
            val n = idle.size
            Log.i("UsbManager", "[KLINE] PROBE_IDLE | bytes=$n")
            logger.log("KLINE", "PROBE_IDLE", "bytes=$n" +
                if (n > 0) " [" + idle.take(6).joinToString(" ") { "%02X".format(it) } + "]" else "")
            resetEcho()
            purgeBuffers()
        } catch (e: Exception) {
            Log.w("UsbManager", "probeIdleLine error: ${e.message}")
        }
    }

    /** Return the K-line to idle HIGH according to the discovered method. */
    private fun restoreKLineIdle(method: String) {
        when (method) {
            "DTR" -> setDtr(false)
            "DTR_INV" -> setDtr(true)
            "RTS" -> setRts(false)
            "BREAK" -> setBreak(false)
            else -> { /* TX: idle = released lines + UART idle HIGH */ }
        }
    }

    /**
     * Assert a control line LOW and report what RX actually saw.
     *
     * The ONLY accepted proof that the line drives the K-line down is a real
     * break byte (0x00) arriving on RX while the line is held low — see
     * [LineProbeResult.provesLow]. Modem-status flag changes (ctrlChanged)
     * and arbitrary RX activity are recorded for diagnostics but never
     * count: a live FT232R reported `0B [] break=false ctrlChanged=true` for
     * RTS, and accepting that selected a line that does not touch the K-line.
     */
    private suspend fun testPullsLow(name: String, setLow: (Boolean) -> Boolean): LineProbeResult {
        return try {
            resetEcho()
            purgeBuffers()
            val ctrlBefore = readControlLines()
            if (!setLow(true)) {
                Log.w("UsbManager", "testPullsLow($name): setter returned false")
                return LineProbeResult(ByteArray(0), ctrlChanged = false)
            }
            delay(120)
            val data = readCollected()
            val ctrlAfter = readControlLines()
            val ctrlChanged = ctrlBefore.isNotEmpty() && ctrlAfter.isNotEmpty() && ctrlBefore != ctrlAfter
            setLow(false) // Release → idle HIGH
            delay(30)
            resetEcho()
            purgeBuffers()
            val result = LineProbeResult(data, ctrlChanged)
            if (result.provesLow) {
                logger.log("CABLE", "VERIFY_$name",
                    "K-line LOW visible: ${data.size}B [${result.preview()}] break=true")
            } else {
                logger.log("CABLE", "VERIFY_$name",
                    "no reaction (${data.size}B, ctrlChanged=$ctrlChanged — not proof)")
            }
            result
        } catch (e: Exception) {
            Log.w("UsbManager", "testPullsLow($name) error: ${e.message}")
            LineProbeResult(ByteArray(0), ctrlChanged = false)
        }
    }

    /** Read modem input states (CD/CTS/DSR/RI) if the driver supports them. */
    private fun readControlLines(): String {
        val port = usbPort ?: return ""
        return try {
            val lines = port.getControlLines()
            lines.joinToString(",") { it.name }
        } catch (e: Exception) {
            ""
        }
    }

    /**
     * Verify the TX→K-line→RX path: write one byte and check that it echoes
     * back. On a KKL cable the transceiver (or the shorted TX/RX of cheap
     * AliExpress cables) returns our own transmission on RX. This is the
     * precondition for the TX-5baud init method.
     */
    private suspend fun testTxEcho(): Boolean {
        if (usbPort == null) return false
        return try {
            resetEcho()
            purgeBuffers()
            write(byteArrayOf(0x55))
            // Wait for the echo to be routed by the byte counter.
            val deadline = System.currentTimeMillis() + 250
            while (echoPendingCount() > 0 && System.currentTimeMillis() < deadline) {
                delay(5)
            }
            val echoed = synchronized(dataLock) { echoBuffer.size }
            resetEcho()
            purgeBuffers()
            if (echoed > 0) {
                logger.log("CABLE", "TX_ECHO", "echo OK (${echoed}B) — TX drives K-line")
            } else {
                logger.log("CABLE", "TX_ECHO", "no echo — TX not wired to K-line")
            }
            echoed > 0
        } catch (e: Exception) {
            Log.w("UsbManager", "testTxEcho error: ${e.message}")
            false
        }
    }

    /**
     * Self-test the K-line control path — the SINGLE source of truth for
     * method selection ([discoverKLineMethod] consumes exactly this map).
     *
     * For each control line: assert it LOW, collect RX, release, collect RX.
     * A line counts ONLY if real break bytes (0x00) arrived while it was held
     * LOW (see [LineProbeResult.provesLow]); an idle line on release is NOT
     * proof. "TX" reports whether the TX echo path works.
     *
     * Returns "DTR"/"DTR_INV"/"RTS"/"BREAK"/"TX" -> verified.
     */
    suspend fun testKLineControl(): Map<String, Boolean> {
        val previous = _klineState.value
        _klineState.value = KLineState.Testing
        val results = mutableMapOf<String, Boolean>()
        if (usbPort == null) {
            _klineState.value = previous
            return results
        }

        suspend fun run(name: String, setLow: (Boolean) -> Boolean, setHigh: () -> Boolean) {
            try {
                val low = testPullsLow(name, setLow)
                val sawLow = low.provesLow

                resetEcho()
                purgeBuffers()
                setHigh() // K-line HIGH
                delay(120)
                val highData = readCollected()
                val sawIdle = highData.isEmpty() ||
                    highData.all { it.toInt().and(0xFF) == 0xFF }

                results[name] = sawLow
                logger.log("CABLE", "TEST_$name",
                    "lowBytes=${low.rxBytes.size} highBytes=${highData.size} " +
                        "sawLow=$sawLow sawIdle=$sawIdle ctrlChanged=${low.ctrlChanged} ok=$sawLow")
            } catch (e: Exception) {
                results[name] = false
                logger.log("CABLE", "TEST_${name}_ERR", e.message ?: "?")
            }
        }

        run("DTR", { setDtr(true) }, { setDtr(false) })
        run("DTR_INV", { setDtr(false) }, { setDtr(true) })
        run("RTS", { setRts(true) }, { setRts(false) })
        run("BREAK", { setBreak(true) }, { setBreak(false) })
        results["TX"] = testTxEcho()

        // Restore idle state
        restoreKLineIdleAll()
        resetEcho()
        purgeBuffers()

        _klineState.value = previous
        return results
    }

    /**
     * Change the serial baud rate. Used for baud rate detection after 5-baud init.
     */
    fun setBaudRate(baud: Int) {
        val port = usbPort ?: return
        try {
            port.setParameters(baud, UsbSerialPort.DATABITS_8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)
        } catch (_: Exception) { }
    }

    /**
     * Try to set a baud rate; returns false if the driver/chip rejects it.
     * Used by the TX-5baud init to probe which low baud rates (5/50/150/300)
     * this chip supports. Unlike [setBaudRate] it does not swallow the error.
     */
    fun trySetBaudRate(baud: Int): Boolean {
        val port = usbPort ?: return false
        return try {
            port.setParameters(baud, UsbSerialPort.DATABITS_8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)
            true
        } catch (e: Exception) {
            Log.w("UsbManager", "setParameters($baud) rejected: ${e.message}")
            false
        }
    }

    /**
     * Purge the serial buffers (flush input/output).
     */
    fun purgeBuffers() {
        val port = usbPort ?: return
        try {
            port.purgeHwBuffers(true, true)
        } catch (_: Exception) { }
    }

    fun readCollected(): ByteArray {
        synchronized(dataLock) {
            val result = dataCollector.toByteArray()
            dataCollector.clear()
            return result
        }
    }

    /**
     * Drain echo bytes after a write operation.
     *
     * After writing to the serial port, the transmitted bytes are echoed back
     * on the RX line (K-line is half-duplex, single-wire). We must drain these
     * echo bytes before reading the ECU's response.
     *
     * Strategy: wait for the echo to settle, then discard exactly the expected
     * number of bytes. Uses a timeout to avoid hanging if fewer echoes arrive.
     *
     * @param expectedBytes Number of bytes that were written (expected echo count)
     * @param timeoutMs Maximum time to wait for echoes (default 300ms)
     */
    suspend fun drainEcho(expectedBytes: Int, timeoutMs: Long = 300) {
        if (expectedBytes <= 0) return
        val deadline = System.currentTimeMillis() + timeoutMs
        var drained = 0
        while (drained < expectedBytes && System.currentTimeMillis() < deadline) {
            val chunk = readCollected()
            drained += chunk.size
            if (chunk.isEmpty()) delay(5)
        }
        // Reset echo counters — remaining data after drain is ECU response.
        // The IO callback can append concurrently, so clear both collectors
        // under the same lock used by handleIncomingData/readCollected.
        bytesSent.set(0)
        bytesEchoed.set(0)
        synchronized(dataLock) { echoBuffer.clear() }
    }

    suspend fun readWithTimeout(timeoutMs: Long = KLineTiming.RESPONSE_TIMEOUT_MS): ByteArray {
        val startTime = System.currentTimeMillis()
        while (System.currentTimeMillis() - startTime < timeoutMs) {
            if (dataCollector.isNotEmpty()) {
                delay(10)
                return readCollected()
            }
            delay(10)
        }
        return readCollected()
    }

    fun isReady(): Boolean = usbState.value.isReady

    @Synchronized
    fun disconnect() {
        // stop()/close() can throw while Android is already tearing down a
        // detached USB endpoint. Always release every local resource and put
        // the UI into Disconnected instead of leaving a stale Ready state.
        try { serialIoManager?.stop() } catch (_: Exception) { }
        serialIoManager = null
        try { ioScope?.cancel() } catch (_: Exception) { }
        ioScope = null
        try { usbPort?.close() } catch (_: Exception) { }
        usbPort = null
        bytesSent.set(0)
        bytesEchoed.set(0)
        synchronized(dataLock) {
            echoBuffer.clear()
            dataCollector.clear()
        }
        _usbState.value = UsbState.Disconnected
        _klineState.value = KLineState.Unknown
        _events.tryEmit(DiagEvent.Log("USB кабель отключён"))
        logger.log("USB", "DISCONNECTED")
    }

    fun cleanup() {
        disconnect()
        try {
            context.unregisterReceiver(permissionReceiver)
        } catch (_: Exception) { }
        try {
            context.unregisterReceiver(detachReceiver)
        } catch (_: Exception) { }
    }
}
