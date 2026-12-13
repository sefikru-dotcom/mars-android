package ru.mars.vag.usb

import ru.mars.vag.model.ControlModule

/**
 * Represents the state of the USB-serial connection to the VAG KKL cable.
 */
sealed class UsbState {
    /** No USB device connected */
    data object Disconnected : UsbState()

    /** USB device detected, waiting for permission */
    data object PermissionRequired : UsbState()

    /** Connecting to the serial port */
    data object Connecting : UsbState()

    /** Serial port open and ready */
    data object Ready : UsbState()

    /** Connected to a specific module */
    data class ConnectedToModule(val module: ControlModule) : UsbState()

    /** Error state */
    data class Error(val message: String) : UsbState()

    val isReady: Boolean get() = this is Ready || this is ConnectedToModule
    val isConnected: Boolean get() = this is ConnectedToModule
}

/**
 * Real state of the K-Line — INDEPENDENT of [UsbState].
 *
 * UsbState.Ready only means "USB serial port is open". The K-line may still
 * be silent (cable not wired, not connected to a car, wrong control method),
 * which is exactly the "телефон видит шнур, но ECU не отвечает" case.
 * The UI must show KLineState, not UsbState, as the "diagnostics ready" signal.
 */
sealed class KLineState {
    /** Not tested yet (fresh USB connection, or USB disconnected) */
    data object Unknown : KLineState()

    /** USB ready but no K-line activity (idle HIGH, nothing detected yet) */
    data object Idle : KLineState()

    /** discoverKLineMethod / testKLineControl is running right now */
    data object Testing : KLineState()

    /** A control method was picked; verified = it was confirmed against RX feedback */
    data class MethodFound(val method: String, val verified: Boolean) : KLineState()

    /** ECU answered the 5-baud init + handshake — line is genuinely alive */
    data object Active : KLineState()

    /** Init attempted and failed (reason for the user) */
    data class Failed(val reason: String) : KLineState()
}

/**
 * Diagnostic event for the UI layer.
 */
sealed class DiagEvent {
    data class Log(val message: String) : DiagEvent()
    data class Error(val message: String) : DiagEvent()
    data object ScanStarted : DiagEvent()
    data object ScanCompleted : DiagEvent()
    data class ModuleFound(val module: ControlModule) : DiagEvent()
    data class ModuleTimeout(val address: Int) : DiagEvent()
}
