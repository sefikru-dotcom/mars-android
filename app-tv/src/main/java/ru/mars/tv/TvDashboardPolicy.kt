package ru.mars.tv

import ru.mars.tv.projects.TvHostMetrics
import ru.mars.tv.projects.TvProjectsMetrics
import ru.mars.tv.projects.TvServiceMetrics

/**
 * Что показывать на дашборде — чистые решения без Android.
 *
 * До этой волны дашборд был сеткой из одиннадцати одинаковых кнопок: часы и
 * now-playing, всё остальное — навигация. Владелец не мог узнать с дивана ни
 * состояния сервера, ни того, живы ли сервисы: чтобы понять «всё ли в порядке»,
 * надо было зайти в «Проекты», дождаться метрик и вернуться.
 *
 * Теперь дашборд отвечает на три вопроса сразу, и ответы — здесь:
 *  1. **Сколько сервисов живо.** Счётчик активных к «всего» и подпись состояния;
 *     проблема называется только по ФАКТУ состояния службы, а не по тревоге
 *     проверки страниц (та кричит «HTTP 000» и на здоровом сервере за прокси —
 *     показывать это как поломку значит врать).
 *  2. **Насколько нагружен хост.** Проценты RAM и диска из метрик, а не «онлайн».
 *  3. **Что играет.** Строка транспорта, если трек привязан.
 *
 * Почему политика, а не разметка в Activity: числа и формулировки обязаны
 * проверяться на JVM. Экран ТВ нельзя прогнать в JVM-тесте (GLSurfaceView и
 * Activity), а «5 из 5» против «4 из 5» — это именно та логика, где ошибка
 * невидима: обе строки выглядят правдоподобно.
 */
object TvDashboardPolicy {

    /** Сколько сервисов активно из общего числа. `total = 0` — данных ещё нет. */
    data class ServiceTally(val active: Int, val total: Int) {
        val allHealthy: Boolean get() = total > 0 && active == total
        val hasFailure: Boolean get() = total > 0 && active < total
        val known: Boolean get() = total > 0
    }

    /** Итог по службам прод-хоста. */
    fun tally(metrics: TvProjectsMetrics?): ServiceTally {
        val services = metrics?.services.orEmpty()
        return ServiceTally(
            active = services.count { it.active },
            total = services.size,
        )
    }

    /**
     * Подпись состояния сервисов для шапки блока.
     *
     * Формулировки различаются по существу, а не оттенком: «Все сервисы работают»,
     * «2 из 5 не работают», «5 из 5» — каждая отвечает на другой вопрос.
     */
    fun servicesLabel(tally: ServiceTally): String = when {
        !tally.known -> "нет данных"
        tally.allHealthy -> "все работают"
        tally.active == 0 -> "все остановлены"
        else -> "${tally.total - tally.active} из ${tally.total} не работают"
    }

    /** Тон блока сервисов: рубин только при реальной проблеме. */
    enum class Tone { NEUTRAL, GOOD, BAD }

    fun servicesTone(tally: ServiceTally): Tone = when {
        !tally.known -> Tone.NEUTRAL
        tally.allHealthy -> Tone.GOOD
        else -> Tone.BAD
    }

    /**
     * Одна строка о нагрузке хоста: только те величины, которые реально пришли.
     *
     * Пустая строка означает «показывать нечего» — экран прячет строку целиком,
     * а не рисует «RAM: —». Прочерк на дашборде читается как «сломано», хотя это
     * всего лишь «метрики ещё не приехали».
     */
    fun hostLine(host: TvHostMetrics?): String {
        if (host == null) return ""
        val parts = buildList {
            compact(host.ram)?.let { add("RAM $it") }
            compact(host.cpu)?.let { add("CPU $it") }
            compact(host.disk)?.let { add("Диск $it") }
        }
        return parts.joinToString(DETAIL_SEPARATOR)
    }

    /**
     * Компактная форма нагрузки: сервер отдаёт подробный текст
     * («9.0 ГБ из 15.6 ГБ (57%)», «Занято 47G из 79G (63%), свободно 28G»), и целиком
     * он на строке дашборда не помещается рядом с часами. Берём процент из скобок —
     * этого достаточно, чтобы с дивана понять «всё в порядке» или «диск заполнен».
     *
     * Если процента в тексте нет, отдаём исходную строку: выдумывать число нельзя.
     * Прочерк ([TvProjectsMetricsParser.MISSING]) — это отсутствие данных, а не «0%»:
     * такой компонент выпадает из строки целиком.
     */
    fun compact(value: String): String? {
        val v = value.trim()
        if (v.isEmpty() || v == TV_MISSING) return null
        PERCENT_RE.find(v)?.let { return it.groupValues[1] + "%" }
        return v
    }

    /**
     * Строка списка сервисов: имя, порт (если он есть в описании) и состояние.
     *
     * Порт остаётся в описании, а не вытаскивается регуляркой: описание приходит
     * от сервера готовым текстом, и второй парсер тех же данных — источник
     * расхождений между дашбордом и экраном «Проекты».
     */
    fun serviceRow(service: TvServiceMetrics): String {
        val state = when {
            service.active -> "работает"
            service.state.isBlank() -> "состояние неизвестно"
            else -> service.state
        }
        val uptime = service.uptime.takeIf { it.isNotBlank() && service.active }
        return if (uptime != null) "$state$DETAIL_SEPARATOR$uptime" else state
    }

    /** Показывать ли блок сервисов вообще (данных нет — блок скрыт, а не пуст). */
    fun showServices(metrics: TvProjectsMetrics?): Boolean =
        metrics != null && metrics.services.isNotEmpty()

    /**
     * Строка состояния транспорта для плашки now-playing.
     * `null` — трек не привязан, плашка скрыта (решение принимает [TvMiniPlayerSpec]).
     */
    fun nowPlayingCaption(title: String?, artist: String?): String? {
        val t = title?.takeIf { it.isNotBlank() } ?: return null
        val a = artist?.takeIf { it.isNotBlank() }
        return if (a != null) "$t$DETAIL_SEPARATOR$a" else t
    }

    /** Разделитель подписей — та же грамматика, что в остальных экранах. */
    const val DETAIL_SEPARATOR = " · "

    /** Прочерк парсера: «данных нет», а не числовое значение. */
    private const val TV_MISSING = "—"

    /** Процент в скобках: «(57%)», «(63%)». Группа 1 — само число. */
    private val PERCENT_RE = Regex("""\((\d{1,3})\s*%\)""")
}
