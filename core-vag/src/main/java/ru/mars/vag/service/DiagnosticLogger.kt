package ru.mars.vag.service

import android.content.Context
import android.util.Log
import kotlinx.coroutines.*
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

/**
 * VAG-specific diagnostic logger.
 *
 * WAS: delegated core logging to `com.argo.common.ArgoLogger` (argo-common).
 * NOW: standalone — writes with [android.util.Log] only. The argo dependency was
 * removed so the module builds without argo-common; the public API and the
 * on-disk line format are unchanged, because the log parser
 * ([ru.mars.vag.protocol.HandshakeTraceLoader]) reads this exact shape:
 *
 *     [yyyy-MM-dd HH:mm:ss.SSS] [CAT] EVENT | detail
 *
 * File location: /data/data/<pkg>/files/vagdiag_log.txt
 * Pull via ADB: adb pull /data/data/<pkg>/files/vagdiag_log.txt
 */
class DiagnosticLogger constructor(
    private val context: Context
) {
    companion object {
        private const val LOG_FILE = "vagdiag_log.txt"
        private const val MAX_LOG_SIZE = 500_000L
        private const val TAG = "VAGLOG"
    }

    private val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val logFile: File get() = File(context.filesDir, LOG_FILE)
    private val writeLock = Any()

    init {
        // Startup banner — previously routed through ArgoLogger, now plain Log.
        Log.i(TAG, "VAG Diag v${getAppVersion()} started")
        Log.i(TAG, "Device: ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL} SDK=${android.os.Build.VERSION.SDK_INT}")
    }

    fun log(category: String, event: String, detail: String = "") {
        val timestamp = dateFormat.format(Date())
        val line = "[$timestamp] [$category] $event ${if (detail.isNotEmpty()) "| $detail" else ""}\n"

        Log.d(TAG, "[$category] $event $detail")

        scope.launch {
            synchronized(writeLock) {
                try {
                    if (logFile.exists() && logFile.length() > MAX_LOG_SIZE) {
                        val backup = File(context.filesDir, "$LOG_FILE.old")
                        backup.delete()
                        logFile.renameTo(backup)
                    }
                    java.io.FileWriter(logFile, true).use { it.append(line) }
                } catch (e: Exception) {
                    Log.e("DiagnosticLogger", "Failed to write log: ${e.message}")
                }
            }
        }
    }

    fun readLog(): String {
        return try {
            if (logFile.exists()) logFile.readText() else "(empty log)"
        } catch (e: Exception) {
            "Error reading log: ${e.message}"
        }
    }

    fun readLastLogLines(maxLines: Int = 80): String {
        return try {
            if (!logFile.exists()) return "(empty log)"
            val lines = logFile.readLines()
            if (lines.size <= maxLines) lines.joinToString("\n")
            else lines.takeLast(maxLines).joinToString("\n")
        } catch (e: Exception) {
            "Error reading log: ${e.message}"
        }
    }

    /** Get diagnostic summary for AI analysis of connection state */
    fun getConnectionSummary(): String {
        val log = readLastLogLines(120)
        val summary = StringBuilder()
        summary.appendLine("=== ДИАГНОСТИКА ПОДКЛЮЧЕНИЯ ===")

        val usbFound = log.contains("[USB] CONNECTED")
        val usbFailed = log.contains("[USB] NO_DRIVER") || log.contains("[USB] FIND_RESULT | Found 0")
        val klineMethod = Regex("\\[KLINE\\] METHOD_SEL \\| ([A-Z_]+)").find(log)?.groupValues?.get(1)
        val scanStarted = log.contains("[SCAN] START")
        val scanEnded = log.contains("[SCAN] END")
        val foundCount = Regex("found=(\\d+)").find(log)?.groupValues?.get(1)
        val noResponseCount = Regex("NO_RESP").findAll(log).count()
        val timeoutCount = Regex("TIMEOUT").findAll(log).count()
        val syncOk = log.contains("[KLINE] SYNC") || log.contains("[KLINE] OK")

        summary.appendLine("USB обнаружен: ${if (usbFound) "ДА" else "НЕТ"}")
        summary.appendLine("USB ошибка: ${if (usbFailed) "ДА" else "НЕТ"}")
        summary.appendLine("Метод K-Line: ${klineMethod ?: "не определён"}")
        summary.appendLine("Скан запускался: ${if (scanStarted) "ДА" else "НЕТ"}")
        summary.appendLine("Скан завершён: ${if (scanEnded) "ДА" else "НЕТ"}")
        summary.appendLine("Блоков найдено: ${foundCount ?: "?"}")
        summary.appendLine("Нет ответа (NO_RESP): $noResponseCount")
        summary.appendLine("Таймауты: $timeoutCount")
        summary.appendLine("Успешная синхронизация: ${if (syncOk) "ДА" else "НЕТ"}")
        summary.appendLine()
        summary.appendLine("Последние события:")
        summary.append(log)

        return summary.toString()
    }

    fun exportDiagnostics(): String {
        val sb = StringBuilder()
        sb.appendLine("DEVICE_MANUFACTURER=${android.os.Build.MANUFACTURER}")
        sb.appendLine("DEVICE_MODEL=${android.os.Build.MODEL}")
        sb.appendLine("ANDROID_SDK=${android.os.Build.VERSION.SDK_INT}")
        sb.appendLine()
        sb.append(getConnectionSummary())
        return sb.toString()
    }

    fun getLogFilePath(): String = logFile.absolutePath

    fun clearLog() {
        synchronized(writeLock) {
            try { logFile.delete() } catch (_: Exception) {}
        }
    }

    private fun getAppVersion(): String {
        return try {
            val pkgInfo = context.packageManager.getPackageInfo(context.packageName, 0)
            pkgInfo.versionName ?: "?"
        } catch (e: Exception) { "?" }
    }
}
