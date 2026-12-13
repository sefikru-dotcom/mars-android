package ru.mars.vag.service

import android.content.Context
import android.content.Intent
import ru.mars.vag.model.ControlModule
import ru.mars.vag.model.DtcRecord
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Generates and saves diagnostic reports in human-readable format.
 */
class ReportService constructor(
    private val context: Context
) {
    private val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
    private val fileDateFormat = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault())

    /**
     * Generate a full diagnostic report from scan results.
     */
    fun generateReport(
        platformName: String,
        modules: List<ControlModule>,
        dtcsByModule: Map<Int, List<DtcRecord>> = emptyMap()
    ): String {
        val sb = StringBuilder()
        sb.appendLine("=" .repeat(60))
        sb.appendLine("  VAG ДИАГНОСТ — ОТЧЁТ")
        sb.appendLine("=".repeat(60))
        sb.appendLine("Дата: ${dateFormat.format(Date())}")
        sb.appendLine("Платформа: $platformName")
        sb.appendLine("Найдено блоков: ${modules.size}")
        sb.appendLine("-".repeat(60))

        for (module in modules.sortedBy { it.address }) {
            sb.appendLine()
            sb.appendLine("Блок 0x%02X — %s".format(module.address, module.name))
            sb.appendLine("  Протокол: ${module.protocol}")

            if (module.partNumber != null) {
                sb.appendLine("  Номер детали: ${module.partNumber}")
            }
            if (module.identification != null) {
                sb.appendLine("  Идентификация: ${module.identification}")
            }
            if (module.coding != null) {
                sb.appendLine("  Кодировка: ${module.coding}")
            }
            if (module.wsc != null) {
                sb.appendLine("  WSC: ${module.wsc}")
            }

            // DTCs for this module
            val dtcs = dtcsByModule[module.address]
            if (dtcs != null && dtcs.isNotEmpty()) {
                sb.appendLine("  Ошибки (${dtcs.size}):")
                for (dtc in dtcs) {
                    val status = when {
                        dtc.isActive && dtc.isSporadic -> "Активная/Спорадическая"
                        dtc.isActive -> "Активная"
                        dtc.isSporadic -> "Спорадическая"
                        else -> "Пассивная"
                    }
                    sb.appendLine("    [${dtc.vagCode}] ${dtc.obdCode ?: ""} — $status")
                    if (dtc.description != null) {
                        sb.appendLine("    ${dtc.description}")
                    }
                }
            } else {
                sb.appendLine("  Ошибок не обнаружено")
            }
        }

        sb.appendLine()
        sb.appendLine("=".repeat(60))
        sb.appendLine("  Конец отчёта")
        sb.appendLine("=".repeat(60))

        return sb.toString()
    }

    /**
     * Generate a simple DTC-only report for a single module.
     */
    fun generateDtcReport(moduleName: String, moduleAddress: Int, dtcs: List<DtcRecord>): String {
        val sb = StringBuilder()
        sb.appendLine("Ошибки блока $moduleName (0x%02X)".format(moduleAddress))
        sb.appendLine("Дата: ${dateFormat.format(Date())}")
        sb.appendLine("-".repeat(40))

        if (dtcs.isEmpty()) {
            sb.appendLine("Ошибок не обнаружено")
        } else {
            for (dtc in dtcs) {
                val status = when {
                    dtc.isActive && dtc.isSporadic -> "Акт/Спор"
                    dtc.isActive -> "Активная"
                    dtc.isSporadic -> "Спор"
                    else -> "Пасс"
                }
                sb.appendLine("[${dtc.vagCode}] ${dtc.obdCode ?: "——"} | $status | ${dtc.description ?: "Нет описания"}")
            }
        }
        return sb.toString()
    }

    /**
     * Share report via Android share sheet.
     */
    fun shareReport(report: String) {
        try {
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, report)
                putExtra(Intent.EXTRA_SUBJECT, "VAG Диагност — Отчёт")
            }
            context.startActivity(Intent.createChooser(shareIntent, "Поделиться отчётом"))
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }
}
