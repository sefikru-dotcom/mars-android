package ru.mars.mobile

/**
 * Чистая политика блока «Проекты» на главной (без Android — JVM-тесты
 * `HomeProjectsPolicyTest`).
 *
 * Блок — компактный список реальных проектов с быстрым переходом в карточку
 * [ProjectsDetailActivity]: не строка-оповещение, а до [MAX_ROWS] строк
 * «имя + статус». Экран только рисует готовые строки и мапит тап в Intent.
 *
 * Правила:
 * - упавшие проекты (!healthy) идут первыми — на главной важнее увидеть
 *   проблему, чем здоровый хвост;
 * - внутри группы порядок по названию без учёта регистра — список не
 *   прыгает от перерисовки к перерисовке;
 * - всего проектов больше, чем строк, — в шапке счётчик «N проектов»;
 * - пустой каталог — блок вообще не рисуется (пустая карточка хуже отсутствия),
 *   это решает экран по [Block.rows].isEmpty().
 */
object HomeProjectsPolicy {

    /** Сколько проектов показываем строками (остальное — счётчиком). */
    const val MAX_ROWS = 4

    /** Одна строка блока «Проекты». */
    data class Row(
        val key: String,
        val title: String,
        /** Подпись статуса для строки («Работает» / «Остановлен» / своя). */
        val statusLabel: String,
        val healthy: Boolean,
    )

    /** Снимок блока «Проекты». */
    data class Block(
        val title: String,
        val rows: List<Row>,
        /** «6 проектов» в шапке; пусто при пустом каталоге. */
        val countLabel: String,
        /** Сколько проектов требует внимания (не healthy). */
        val attention: Int,
    )

    /** Строит блок из каталога проектов дашборда. */
    fun block(projects: List<DashboardProject>): Block {
        val ordered = projects.sortedWith(
            compareBy<DashboardProject> { it.healthy }.thenBy { it.title.lowercase() }
        )
        val rows = ordered.take(MAX_ROWS).map { it.toRow() }
        return Block(
            title = "Проекты",
            rows = rows,
            countLabel = if (projects.isEmpty()) "" else "${projects.size} ${pluralProjects(projects.size)}",
            attention = projects.count { !it.healthy },
        )
    }

    private fun DashboardProject.toRow() = Row(
        key = key,
        title = title.ifBlank { key },
        statusLabel = stateLabel.ifBlank { if (healthy) "Работает" else "Нет данных" },
        healthy = healthy,
    )

    /** Русское склонение «проект/проекта/проектов». */
    fun pluralProjects(n: Int): String {
        val mod10 = Math.abs(n) % 10
        val mod100 = Math.abs(n) % 100
        return when {
            mod10 == 1 && mod100 != 11 -> "проект"
            mod10 in 2..4 && mod100 !in 12..14 -> "проекта"
            else -> "проектов"
        }
    }
}
