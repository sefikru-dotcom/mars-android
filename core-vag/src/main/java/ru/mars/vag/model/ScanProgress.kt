package ru.mars.vag.model

/**
 * Tracks the progress of a full-vehicle scan.
 */
data class ScanProgress(
    /** Total number of addresses to scan */
    val total: Int = 0,
    /** Number of addresses scanned so far */
    val scanned: Int = 0,
    /** Address currently being scanned (0 = none) */
    val currentAddress: Int = 0,
    /** Human-readable name of the current module */
    val currentName: String = "",
    /** Status of the current scan step */
    val currentStatus: String = "",
    /** Whether the scan is active */
    val isScanning: Boolean = false,
    /** Log of scan events (newest last) */
    val log: List<String> = emptyList()
) {
    val progress: Float get() = if (total > 0) scanned.toFloat() / total else 0f

    fun addLog(msg: String): ScanProgress = copy(log = log + msg)
}
