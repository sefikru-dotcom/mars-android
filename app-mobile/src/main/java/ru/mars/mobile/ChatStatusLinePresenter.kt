package ru.mars.mobile

/**
 * Входные данные для режимной части статусной строки над композером. Плоские
 * значения вместо ссылки на [ChatUiState]: политика чистая и проверяется
 * JVM-тестами без Android.
 *
 * Вход НЕ содержит «явного статуса», голосовой подписи и строки контекста:
 * они сильнее любой режимной строки и выбираются в Activity ДО вызова политики
 * (`explicitStatus ?: voiceStatusLabel() ?: contextStatusLine ?: <эта строка>`).
 * Один источник правды на приоритеты — цепочка в [ChatStatusSection], а не две
 * её копии.
 */
data class ChatStatusInput(
    val mode: ActivityDisplayMode = ActivityDisplayMode.DEFAULT,
    val status: ChatStatus = ChatStatus.IDLE,
    /** Сырая фаза сервера (`tool`, `think`…); null — не сообщалась. */
    val phase: String? = null,
    /** Готовая строка задач из todo-снимка («Задачи: 2/5 — …»); null — доски нет. */
    val todoLine: String? = null,
    /** Готовая строка ожидания подтверждения/уточнения; null — ожидания нет. */
    val attentionLine: String? = null,
    /** У пользователя есть буферизованное сообщение, ждущее запуска хода. */
    val hasPendingUserMessage: Boolean = false,
    /** Итог последнего завершённого хода (для итога режима «Тишина»). */
    val lastTurnStats: TurnStats? = null,
    /** Последний ответ завершился ошибкой. */
    val lastTurnFailed: Boolean = false,
    /** Сколько вызовов инструментов уже сделано в текущем ходе (подробный статус). */
    val stepsSoFar: Int = 0,
    /** Заполнение контекста в процентах; null — сервер не сообщил (не «0%»). */
    val contextPercent: Int? = null,
    /** Сколько секунд идёт текущий ход; null — ход не идёт. */
    val elapsedSec: Long? = null,
)

/**
 * Строит статусную строку РАЗНОЙ подробности в зависимости от режима чтения
 * (волна 40-C). Раньше режим менял только одну фразу («Марс работает…» против
 * «Марс печатает…») — разницы на экране почти не было.
 *
 * Режимные строки:
 * - **Всё** — подробно: «Выполняет команду… · 7 шагов · 12с · контекст 25%»;
 * - **Окно** — только фаза: «Марс: выполняет команду…», без чисел;
 * - **Тишина** — «Марс работает…» пока идёт ход (без фаз и счётчиков), после
 *   хода — итог «12 шагов · 41с»; ошибка видна всегда.
 *
 * Ожидание человека (подтверждение/уточнение) и очередь сообщения показываются
 * во ВСЕХ режимах, включая «Тишину»: это требование действия, а не метрика —
 * спрятать его значит дать ходу молча повиснуть.
 */
object ChatStatusLinePresenter {

    fun line(input: ChatStatusInput): String {
        val typing = input.status == ChatStatus.TYPING
        val verbosity = ChatModePolicy.statusVerbosity(input.mode)

        // Ожидание человека — сильнее любых метрик и режима.
        if (!typing) {
            input.attentionLine?.takeIf { it.isNotBlank() }?.let { return it }
            if (input.hasPendingUserMessage) return PENDING_QUEUE_LABEL
        }

        if (typing) {
            // Режим чтения: ни фаз, ни счётчиков — только «работаю».
            if (verbosity == ChatModePolicy.StatusVerbosity.MINIMAL) return ChatModePolicy.QUIET_RUNNING_STATUS
            input.todoLine?.takeIf { verbosity == ChatModePolicy.StatusVerbosity.DETAIL }?.let { return it }
            if (verbosity == ChatModePolicy.StatusVerbosity.DETAIL) return detailRunningLine(input)
            // «Окно»: фаза, если сервер её назвал, иначе обычное «печатает».
            return input.phase?.let { phaseLine(it) } ?: TYPING_LABEL
        }

        // Ход не идёт — «печатает» показывать нечего; что вместо неё, решает режим.
        if (verbosity == ChatModePolicy.StatusVerbosity.MINIMAL) {
            // «Тишина»: после хода строка пуста. Итог («12 шагов · 41с») живёт
            // одной неприметной плашкой внизу карточки ответа, а не здесь —
            // строка статуса лишь повторяла бы его тем же числом.
            return if (input.lastTurnFailed) ERROR_LABEL else ""
        }

        if (verbosity == ChatModePolicy.StatusVerbosity.DETAIL) {
            input.todoLine?.takeIf { it.isNotBlank() }?.let { return it }
            // Завершённый ход в «Всё» тоже отчитывается счётчиком шагов: инженер
            // видит цену ответа, не раскрывая карточки.
            val stats = input.lastTurnStats
            if (input.status != ChatStatus.ERROR && stats != null && stats.steps > 0) {
                return "${RECEIVED_LABEL}$SEPARATOR${ChatModePolicy.stepsSummary(stats.steps, stats.durationSec)}"
            }
        }
        input.phase?.let { return phaseLine(it) }
        return when (input.status) {
            ChatStatus.RECEIVED -> RECEIVED_LABEL
            ChatStatus.ERROR -> ERROR_LABEL
            else -> ""
        }
    }

    /**
     * Подробная строка режима «Всё»: фаза (или «печатает») + счётчики шагов,
     * времени и заполнения контекста — инженер видит, где модель и сколько это
     * стоит. Каждый счётчик добавляется только когда он известен: «0 шагов» и
     * выдуманные секунды запрещены.
     */
    fun detailRunningLine(input: ChatStatusInput): String {
        val parts = mutableListOf<String>()
        parts += input.phase?.let { phaseText(it) } ?: TYPING_LABEL
        if (input.stepsSoFar > 0) parts += "${input.stepsSoFar} ${ChatModePolicy.stepsWord(input.stepsSoFar)}"
        input.elapsedSec?.let { parts += "${it}с" }
        input.contextPercent?.let { parts += "контекст $it%" }
        return parts.joinToString(SEPARATOR)
    }

    /** Разделитель частей подробной строки. */
    const val SEPARATOR = " · "
    const val TYPING_LABEL = "Марс печатает…"
    const val RECEIVED_LABEL = "Ответ получен"
    const val ERROR_LABEL = "Ошибка сети"
    const val PENDING_QUEUE_LABEL = "Сообщение в очереди — ждём запуска хода"

    /** Строка фазы: «Марс: выполняет команду…». */
    fun phaseLine(raw: String): String = "Марс: ${phaseText(raw)}"

    /** Человеческая форма сырой серверной фазы (`tool` → «Выполняет команду…»). */
    fun phaseText(raw: String): String = when {
        raw.contains("tool", true) || raw.contains("command", true) -> "Выполняет команду…"
        raw.contains("think", true) || raw.contains("reason", true) -> "Анализирует задачу…"
        else -> raw
    }
}
