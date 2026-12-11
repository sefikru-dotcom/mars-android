package ru.mars.mobile

import org.json.JSONObject
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/**
 * Чистая политика разбора метрик дашборда (https://marscore.ru/dashboard/api/metrics)
 * в модели живых блоков главной (Хост / Проекты / Бэкапы). Без зависимостей от
 * Android — покрывается JVM-тестами (org.json доступен в unit-тестах).
 */
object HomeBlocksPolicy {

    /** Состояния службы, которые считаются «здоровой». Поле http НЕ учитываем:
     * оно отдаёт '000' из-за проверки через прокси — ложные тревоги. */
    private val HEALTHY_STATES = setOf("active", "ok", "online", "running")

    private val BACKUP_DATE_FORMAT = DateTimeFormatter.ofPattern("dd.MM.yyyy")

    /** Метрики хоста из блока «local». */
    data class HostVitals(
        val memPct: Int,
        val diskPct: Int,
        val memText: String,
        val diskText: String,
        val loadText: String,
    )

    /** Сводка по прод-сервисам из «prod.services[]». */
    data class ProjectsVitals(
        val healthy: Int,
        val total: Int,
        /** Заголовки упавших сервисов (state не в HEALTHY_STATES). */
        val broken: List<String>,
    )

    /** Последняя резервная копия из «prod.backups[]» (первый элемент — самый свежий). */
    data class BackupVitals(
        val lastWhen: String,
        /** Дней с даты бэкапа до today; null — дату не удалось разобрать. */
        val ageDays: Int?,
        val services: Int,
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

    /**
     * «prod.services[]» -> [ProjectsVitals]. null, если массива нет вовсе
     * (пустой массив — валидный результат: total = 0). Здоровье — ТОЛЬКО по
     * полю state; поле http ('000' через прокси) игнорируется.
     */
    fun parseProjectsVitals(metrics: JSONObject): ProjectsVitals? {
        val prod = metrics.optJSONObject("prod") ?: return null
        val services = prod.optJSONArray("services") ?: return null
        var healthy = 0
        val broken = mutableListOf<String>()
        for (i in 0 until services.length()) {
            val item = services.optJSONObject(i) ?: continue
            val state = item.optString("state", "")
            if (state.lowercase() in HEALTHY_STATES) healthy++
            else broken += item.optString("title", item.optString("name", ""))
        }
        return ProjectsVitals(healthy = healthy, total = services.length(), broken = broken)
    }

    /**
     * «prod.backups[]» -> [BackupVitals] по ПЕРВОМУ элементу (сервер отдаёт
     * свежий первым). null при отсутствующем/пустом массиве или битой дате.
     * [todayMillis] — для вычисления возраста; по умолчанию текущее время.
     */
    fun parseBackupVitals(
        metrics: JSONObject,
        todayMillis: Long = System.currentTimeMillis(),
    ): BackupVitals? {
        val prod = metrics.optJSONObject("prod") ?: return null
        val backups = prod.optJSONArray("backups") ?: return null
        if (backups.length() == 0) return null
        val first = backups.optJSONObject(0) ?: return null
        val whenStr = first.optString("when", "")
        val parsed = runCatching { LocalDate.parse(whenStr, BACKUP_DATE_FORMAT) }.getOrNull() ?: return null
        val today = java.time.Instant.ofEpochMilli(todayMillis)
            .atZone(java.time.ZoneId.systemDefault()).toLocalDate()
        val ageDays = ChronoUnit.DAYS.between(parsed, today).toInt()
        return BackupVitals(
            lastWhen = whenStr,
            ageDays = ageDays,
            services = (first.opt("services") as? Number)?.toInt() ?: 0,
        )
    }

    /** Тон полоски-индикатора: 0 спокойно (<70), 1 внимание (70..84), 2 тревога (>=85). */
    fun vitalsTone(pct: Int): Int = when {
        pct >= 85 -> 2
        pct >= 70 -> 1
        else -> 0
    }

    /**
     * Одна строка для шапки блока проектов: «всё работает», если все службы
     * здоровы, иначе «N из M». Без проектов — пустая строка.
     */
    fun summaryLine(vitals: HostVitals?, projects: ProjectsVitals?): String {
        if (projects == null) return ""
        return if (projects.healthy == projects.total) "всё работает"
        else "${projects.healthy} из ${projects.total}"
    }
}
