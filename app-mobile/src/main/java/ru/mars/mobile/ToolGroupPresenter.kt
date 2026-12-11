package ru.mars.mobile

/** Как рисовать набор вызовов инструментов одного сообщения. */
enum class ToolGroupState {
    /** Группы нет: вызов один или их нет — карточки рисуются как раньше. */
    NONE,

    /** Группа свёрнута: одна строка-сводка, карточки НЕ создаются. */
    COLLAPSED,

    /** Группа развёрнута: строка-сводка плюс все карточки. */
    EXPANDED,
}

/**
 * Готовая модель группы инструментов одного сообщения.
 *
 * [cards] — ровно те вызовы, которые нужно построить. При [ToolGroupState.COLLAPSED]
 * список ПУСТ: Activity не должна ни инфлейтить карточки, ни прятать их через
 * `View.GONE` — плашку в дюжину карточек незачем даже создавать.
 */
data class ToolGroupModel(
    val state: ToolGroupState,
    /** Текст строки-сводки; пустая строка, когда группы нет. */
    val summary: String,
    /** Описание для TalkBack. */
    val summaryDescription: String,
    /** Строить ли строку-сводку. */
    val showsSummary: Boolean,
    /** Строить ли карточки вызовов. */
    val showsCards: Boolean,
    /** Иконка типа первого вызова (Activity мапит имя в res/drawable). */
    val iconToolName: String?,
    /** Шеврон свёрнутой группы указывает вниз, развёрнутой — вверх. */
    val chevronExpanded: Boolean,
    val cards: List<ToolExecution>,
    /**
     * Имя бегущего инструмента для сводки режима «Окно» («3 инструмента ·
     * выполняется read_file»): именно по нему человек видит, ГДЕ сейчас модель,
     * не раскрывая карточки. null — всё завершено или вызова нет.
     */
    val runningToolName: String? = null,
) {
    companion object {
        /** Ничего не рисуем: режим «Тишина» во время хода — ни плашек, ни сводки. */
        val HIDDEN = ToolGroupModel(
            state = ToolGroupState.NONE,
            summary = "",
            summaryDescription = "",
            showsSummary = false,
            showsCards = false,
            iconToolName = null,
            chevronExpanded = false,
            cards = emptyList(),
            runningToolName = null,
        )
    }
}

/**
 * Решает, как показать вызовы инструментов одного сообщения (A16, переработано
 * в волне 40-C: режимы должны быть РЕАЛЬНО разными, а не тремя копиями).
 *
 * Паритет с WebUI: там это `div.tool-call-group` со сводкой `tool-worklog-summary`,
 * классом `tool-call-group-collapsed` и ручным флагом разворота. В Android-клиенте
 * группы не было, поэтому ход с дюжиной вызовов рисовал дюжину плашек подряд.
 *
 * Правила по режимам (решения — в [ChatModePolicy], здесь — компоновка):
 * - **Всё**: группа развёрнута, все карточки с аргументами и результатами;
 * - **Окно**: сводка + ОДНА живая карточка бегущего вызова (видно, где модель),
 *   завершённые схлопнуты в сводку; тап по сводке разворачивает всё;
 * - **Тишина**: пока ход идёт — ничего вообще (ни сводки, ни карточек), после
 *   хода — одна неприметная строка-итог «12 шагов · 41с», раскрываемая тапом.
 * - ручное переключение пользователя ПЕРЕОПРЕДЕЛЯЕТ режим в любую сторону
 *   (как `data-mars-turn-manual` в WebUI).
 *
 * Класс без Android-импортов: вся логика проверяется JVM-тестами.
 */
object ToolGroupPresenter {

    /** Порог группировки: от двух вызовов набор превращается в сворачиваемую группу. */
    const val GROUP_THRESHOLD = 2

    /**
     * @param tools вызовы инструментов одного сообщения;
     * @param mode текущий режим активности (даёт НАЧАЛЬНОЕ состояние);
     * @param manualExpanded ручное переопределение: `true` — развёрнуто, `false` —
     *   свёрнуто, `null` — пользователь ещё не трогал группу этого сообщения;
     * @param turnRunning идёт ли ещё ход — меняет только текст статуса в сводке;
     * @param stats итог завершённого хода (шаги + длительность) для строки-итога
     *   режима «Тишина»; null — длительность неизвестна, показываем только шаги.
     */
    fun model(
        tools: List<ToolExecution>,
        mode: ActivityDisplayMode = ActivityDisplayMode.DEFAULT,
        manualExpanded: Boolean? = null,
        turnRunning: Boolean = false,
        stats: TurnStats? = null,
    ): ToolGroupModel {
        if (tools.isEmpty()) return ToolGroupModel.HIDDEN
        val running = turnRunning || tools.any { it.result == null }
        val runningTool = tools.lastOrNull { it.result == null }?.name

        // --- Тишина: режим чтения -------------------------------------------------
        // Пока ход идёт, работа инструментов человека не касается: НИ сводки, НИ
        // карточек — даже для одного вызова. После завершения хода появляется одна
        // неприметная строка-итог «12 шагов · 41с», которую можно раскрыть тапом.
        if (mode == ActivityDisplayMode.STREAM_QUIET) {
            if (!ChatModePolicy.toolGroupVisible(mode, running)) return ToolGroupModel.HIDDEN
            val expanded = manualExpanded == true
            return ToolGroupModel(
                state = if (expanded) ToolGroupState.EXPANDED else ToolGroupState.COLLAPSED,
                summary = quietSummary(tools.size, stats),
                summaryDescription = summaryDescription(tools.size, running = false, expanded = expanded),
                showsSummary = true,
                showsCards = expanded,
                iconToolName = tools.first().name,
                chevronExpanded = expanded,
                cards = if (expanded) tools else emptyList(),
                runningToolName = null,
            )
        }

        // Один вызов вне группы: карточка рисуется как раньше (раскрытость решает
        // ChatModePolicy.toolExpanded: «Всё» — раскрыта, «Окно» — только бегущая).
        if (tools.size < GROUP_THRESHOLD) {
            return ToolGroupModel(
                state = ToolGroupState.NONE,
                summary = "",
                summaryDescription = "",
                showsSummary = false,
                showsCards = true,
                iconToolName = tools.first().name,
                chevronExpanded = true,
                cards = tools,
                runningToolName = runningTool,
            )
        }

        // --- Всё / Окно: начальное состояние — из режима, ручное решение сильнее ---
        // Решение «раскрыта ли группа» принимает ChatModePolicy (только «Всё»),
        // ручное переключение человека перебивает режим в ЛЮБУЮ сторону — это
        // паритет с `data-mars-turn-manual` в WebUI.
        val expanded = manualExpanded ?: ChatModePolicy.toolGroupExpanded(mode)

        if (expanded) {
            // «Всё» (или человек сам раскрыл): группа целиком, все карточки.
            return ToolGroupModel(
                state = ToolGroupState.EXPANDED,
                summary = summaryText(tools.size, running),
                summaryDescription = summaryDescription(tools.size, running, expanded = true),
                showsSummary = true,
                showsCards = true,
                iconToolName = tools.first().name,
                chevronExpanded = true,
                cards = tools,
                runningToolName = runningTool,
            )
        }

        // «Окно» (или человек сам свернул): сводка с ИМЕНЕМ бегущего вызова плюс
        // ОДНА живая карточка этого вызова («3 инструмента · выполняется read_file»
        // + карточка с аргументами). Прошлые шаги схлопнуты — это и есть «видно,
        // где сейчас модель»: ровно один текущий шаг, а не весь журнал.
        // Человек, свернувший группу вручную, карточек не получает вовсе.
        val liveCards = if (manualExpanded == false) emptyList() else tools.filter { it.result == null }
        return ToolGroupModel(
            state = ToolGroupState.COLLAPSED,
            summary = windowSummary(tools.size, running, runningTool),
            summaryDescription = summaryDescription(tools.size, running, expanded = liveCards.isNotEmpty()),
            showsSummary = true,
            showsCards = liveCards.isNotEmpty(),
            iconToolName = tools.first().name,
            chevronExpanded = false,
            cards = liveCards,
            runningToolName = runningTool,
        )
    }

    /** Текст сводки: «6 инструментов · Готово» / «6 инструментов · выполняется». */
    fun summaryText(count: Int, running: Boolean): String =
        "$count ${plural(count)} · ${if (running) RUNNING_SUFFIX else DONE_SUFFIX}"

    /**
     * Сводка режима «Окно»: когда есть бегущий вызов, к статусу добавляется его
     * имя — человек читает «3 инструмента · выполняется read_file» и понимает,
     * где модель, не раскрывая карточки.
     */
    fun windowSummary(count: Int, running: Boolean, runningToolName: String?): String {
        val base = summaryText(count, running)
        val name = runningToolName?.trim().orEmpty()
        return if (running && name.isNotEmpty()) "$base · $name" else base
    }

    /**
     * Строка-итог режима «Тишина»: «12 шагов · 41с». Длительность есть только
     * тогда, когда хост передал снимок завершённого хода ([TurnStats]);
     * без него остаётся честное «12 шагов», а не выдуманные секунды.
     */
    fun quietSummary(count: Int, stats: TurnStats?): String {
        val steps = if (count > 0) count else stats?.steps ?: 0
        val duration = stats?.durationSec
        return if (duration != null && duration > 0) {
            ChatModePolicy.stepsSummary(steps, duration)
        } else {
            "$steps ${ChatModePolicy.stepsWord(steps)}"
        }
    }

    /** Описание сводки для TalkBack: счёт, статус и что сделает тап. */
    fun summaryDescription(count: Int, running: Boolean, expanded: Boolean): String {
        val status = if (running) "выполняется" else "завершено"
        val action = if (expanded) "свернуть список" else "развернуть список"
        return "Вызовы инструментов: $count ${plural(count)}, $status. Нажмите, чтобы $action."
    }

    /**
     * Русская форма слова «инструмент»: 1 инструмент, 2-4 инструмента, 5+ инструментов.
     * Исключения 11-14 обязаны учитываться, иначе выходит «11 инструмент».
     */
    fun plural(count: Int): String {
        val abs = kotlin.math.abs(count)
        val mod100 = abs % 100
        if (mod100 in 11..14) return "инструментов"
        return when (abs % 10) {
            1 -> "инструмент"
            2, 3, 4 -> "инструмента"
            else -> "инструментов"
        }
    }

    // Порядок объявления важен: `const val` в object инициализируется сверху вниз,
    // ссылка на объявленную ниже константу не компилируется.
    const val RUNNING_SUFFIX = "выполняется"
    const val DONE_SUFFIX = "Готово"
}
