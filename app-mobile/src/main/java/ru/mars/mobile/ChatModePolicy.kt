package ru.mars.mobile

/**
 * Единственная правда о том, ЧТО показывать в каждом режиме активности чата
 * (волна 40-C). Вся логика «что видно» живёт здесь в чистых функциях —
 * Activity/View только применяют результат, поэтому поведение покрыто
 * JVM-тестами ([ChatModePolicyTest]).
 *
 * Смысл режимов (а не три копии одного поведения):
 * - [ActivityDisplayMode.STREAM_FULL] «Всё» — режим инженера: мысли развёрнуты,
 *   каждый вызов инструмента раскрыт с аргументами и результатом, статусная
 *   строка подробная (фаза + шаги + время + контекст).
 * - [ActivityDisplayMode.STREAM_WINDOW] «Окно» — сбалансированный дефолт: видно
 *   «где сейчас модель» — бегущий инструмент раскрыт, в сводке группы стоит его
 *   имя, фаза сервера видна в статусе, мысли свёрнуты в чип «N фрагментов».
 * - [ActivityDisplayMode.STREAM_QUIET] «Тишина» — режим чтения: во время хода
 *   ни мыслей, ни плашек инструментов, ни плашки live-run; статус — короткое
 *   «Марс работает…», после хода — одна неприметная строка-итог
 *   «12 шагов · 41с» внизу карточки ответа.
 */
object ChatModePolicy {

    /** Насколько подробная статусная строка над композером. */
    enum class StatusVerbosity {
        /** FULL: фаза сервера + полный текст статуса («Марс: выполняет команду…»). */
        DETAIL,
        /** WINDOW: фаза тоже видна, но компактнее — детальный режим не нужен. */
        PHASE,
        /** QUIET: только «Марс работает…» / итог хода одной строкой. */
        MINIMAL,
    }

    /** Авто-раскрытие карточки мыслей: только в режиме «Всё». */
    fun thoughtsAutoExpanded(mode: ActivityDisplayMode): Boolean =
        mode == ActivityDisplayMode.STREAM_FULL

    /**
     * Живёт ли карточка мыслей на экране ВООБЩЕ.
     *
     * «Тишина» — режим чтения: ни заголовка «Размышления Марса», ни чипа. Это
     * не свёрнутость, а отсутствие: строка служебного текста между человеком и
     * ответом — ровно то, от чего режим избавляет. Механизм — [ChatUiState]
     * оставляет список мыслей пустым, тексты ждут в [ChatMessage.quietThoughts];
     * рендереру не нужно ничего решать, поэтому и флага в нём нет.
     */
    fun thoughtsVisible(mode: ActivityDisplayMode): Boolean =
        mode != ActivityDisplayMode.STREAM_QUIET

    /**
     * Раскрыт ли одиночный вызов инструмента (для карточки вне группы):
     * FULL — всегда (инженер видит аргументы и результат), WINDOW — пока
     * инструмент ещё бежит (result == null), QUIET — никогда (режим чтения).
     */
    fun toolExpanded(tool: ToolExecution, mode: ActivityDisplayMode): Boolean = when (mode) {
        ActivityDisplayMode.STREAM_FULL -> true
        ActivityDisplayMode.STREAM_WINDOW -> tool.result == null
        ActivityDisplayMode.STREAM_QUIET -> false
    }

    /**
     * Разворачивать ли ГРУППУ из двух и более вызовов (карточки строить).
     * Только FULL — инженерный режим. В WINDOW группа всегда свёрнута в сводку
     * (там видно бегущий инструмент по имени в самой сводке), в QUIET —
     * см. [toolGroupVisible].
     */
    fun toolGroupExpanded(mode: ActivityDisplayMode): Boolean =
        mode == ActivityDisplayMode.STREAM_FULL

    /**
     * Видна ли сводка группы инструментов вообще. В QUIET во время хода —
     * НЕТ: режим чтения не должен показывать плашки, пока идёт работа; после
     * завершения хода появляется одна строка-итог (см. [stepsSummary]).
     * Ручной тап пользователя (manualExpanded) всегда побеждает —
     * см. [ToolGroupPresenter].
     */
    fun toolGroupVisible(mode: ActivityDisplayMode, turnRunning: Boolean): Boolean =
        !(mode == ActivityDisplayMode.STREAM_QUIET && turnRunning)

    /** Подробность статусной строки над композером. */
    fun statusVerbosity(mode: ActivityDisplayMode): StatusVerbosity = when (mode) {
        ActivityDisplayMode.STREAM_FULL -> StatusVerbosity.DETAIL
        ActivityDisplayMode.STREAM_WINDOW -> StatusVerbosity.PHASE
        ActivityDisplayMode.STREAM_QUIET -> StatusVerbosity.MINIMAL
    }

    /** Короткий статус во время хода в режиме «Тишина». */
    const val QUIET_RUNNING_STATUS = "Марс работает…"

    /**
     * Итог завершённого хода одной строкой: «1 шаг · 5с», «3 шага · 12с»,
     * «12 шагов · 41с». Показывается в QUIET после Done — единственный след
     * работы инструментов в режиме чтения.
     */
    fun stepsSummary(steps: Int, durationSec: Long): String =
        "$steps ${stepsWord(steps)} · ${durationSec}с"

    /** Русская форма слова «шаг» (ходы инструментов): 1 шаг, 2-4 шага, 5+ шагов, ловушка 11-14. */
    fun stepsWord(n: Int): String {
        val abs = kotlin.math.abs(n)
        val mod100 = abs % 100
        if (mod100 in 11..14) return "шагов"
        return when (abs % 10) {
            1 -> "шаг"
            2, 3, 4 -> "шага"
            else -> "шагов"
        }
    }
}
