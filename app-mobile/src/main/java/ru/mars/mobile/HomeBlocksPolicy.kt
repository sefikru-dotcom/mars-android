package ru.mars.mobile

import org.json.JSONObject

/**
 * Чистая политика разбора метрик дашборда (https://marscore.ru/dashboard/api/metrics)
 * в модель блока «Хост» на главной. Без зависимостей от Android — покрывается
 * JVM-тестами (org.json доступен в unit-тестах).
 *
 * Блоки «Сервер» и «Бэкапы» с главной удалены, поэтому парсеры
 * [parseProjectsVitals]/[parseBackupVitals] из этой политики убраны;
 * остался только хост-витals и словарь тонов полосок.
 */
object HomeBlocksPolicy {

    /** Метрики хоста из блока «local». */
    data class HostVitals(
        val memPct: Int,
        val diskPct: Int,
        val memText: String,
        val diskText: String,
        val loadText: String,
    )

    /**
     * «local» -> [HostVitals]. null, если блока нет или данные битые
     * (нет pct у mem/disk — без процентов полоски не построить).
     */
    fun parseHostVitals(metrics: JSONObject): HostVitals? {
        val local = metrics.optJSONObject("local") ?: return null
        val mem = local.optJSONObject("mem") ?: return null
        val disk = local.optJSONObject("disk") ?: return null
        val memPct = (mem.opt("pct") as? Number)?.toInt() ?: return null
        val diskPct = (disk.opt("pct") as? Number)?.toInt() ?: return null
        return HostVitals(
            memPct = memPct,
            diskPct = diskPct,
            memText = mem.optString("text", ""),
            diskText = disk.optString("text", ""),
            loadText = local.optString("load", ""),
        )
    }

    /** Тон полоски-индикатора: 0 спокойно (<70), 1 внимание (70..84), 2 тревога (>=85). */
    fun vitalsTone(pct: Int): Int = when {
        pct >= 85 -> 2
        pct >= 70 -> 1
        else -> 0
    }
}
