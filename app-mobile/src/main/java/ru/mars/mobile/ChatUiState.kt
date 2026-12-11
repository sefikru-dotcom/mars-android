package ru.mars.mobile

import ru.mars.network.model.ActiveTurnInfo
import ru.mars.network.model.ApprovalPayload
import ru.mars.network.model.ChatEvent
import ru.mars.network.model.ClarifyPayload
import ru.mars.network.model.SessionAttention
import ru.mars.network.model.SessionItem
import ru.mars.network.model.SubagentStatus
import ru.mars.network.model.SubagentUpdate
import ru.mars.network.model.TodoSnapshot
import ru.mars.network.repository.StreamBufferGuard
import ru.mars.network.repository.SubagentStatusPolicy

/** UI model for the rich chat transcript. Kept platform independent for unit tests. */
enum class ChatStatus { IDLE, TYPING, RECEIVED, ERROR }
enum class MessageStatus { PENDING, STREAMING, COMPLETE, ERROR }

data class ToolExecution(
    val id: String?,
    val name: String,
    val arguments: String,
    val result: String? = null,
    val expanded: Boolean = false,
)

data class ChatMessage(
    val role: String,
    val text: String = "",
    val attachments: List<String> = emptyList(),
    val thoughts: List<String> = emptyList(),
    val thoughtsExpanded: Boolean = false,
    val tools: List<ToolExecution> = emptyList(),
    val timestamp: Long = System.currentTimeMillis(),
    val status: MessageStatus = MessageStatus.COMPLETE,
    /**
     * Якорь «старые сообщения подрезаны» ([TranscriptCapPolicy.capMessages]):
     * служебная строка вместо скрытой головы транскрипта, не обычная карточка.
     */
    val isTrimAnchor: Boolean = false,
    /** Сколько сообщений скрыто над якорем — для его подписи. */
    val trimmedCount: Int = 0,
    /**
     * Фактическая модель хода (turn-start attribution, волна C): серверное значение —
     * ранний кадр `context_status` (`model`), фоллбэк — `effective_model` HTTP-ответа
     * chat/start. null = сервер не сообщил; локальный выбор пикера сюда не пишется
     * никогда (подпись — [TurnModelPolicy]). Живёт на пузыре СВОЕГО хода: новый ход
     * открывает чистый пузырь, прежний штамп в него не протекает.
     */
    val model: String? = null,
    /** Провайдер фактической модели хода (`model_provider`); null = сервер не сообщил. */
    val modelProvider: String? = null,
    /**
     * Итог ЭТОГО хода (шаги + длительность), волна 40-C. Заполняется на
     * `Done`; в режиме «Тишина» из него строится строка-итог под ответом
     * («12 шагов · 41с»). null — ход ещё идёт или история пришла из
     * серверного транскрипта (там длительности нет — выдумывать нельзя).
     */
    val turnStats: TurnStats? = null,
    /**
     * Мысли, скрытые режимом «Тишина» (волна 40-C).
     *
     * Почему отдельный список, а не флаг: карточку мыслей строит
     * [ChatMessageCardRenderer], и единственный способ убрать её из режима
     * чтения ЦЕЛИКОМ (вместе с заголовком «Размышления Марса», который иначе
     * занимает строку над ответом) — оставить [thoughts] пустым. Сами тексты
     * не теряются: они лежат здесь, и смена режима возвращает их в [thoughts]
     * без запроса к серверу.
     */
    val quietThoughts: List<String> = emptyList(),
    /**
     * Вызовы инструментов, скрытые режимом «Тишина» во время хода (волна 40-C).
     *
     * Тот же приём, что и [quietThoughts]: плашки строит
     * [ChatMessageCardRenderer] из [tools], поэтому «ни одной плашки, пока
     * модель работает» достижимо только отсутствием данных. Завершённый ход
     * возвращает их в [tools] (там их ждёт строка-итог группы), смена режима —
     * тоже; сервер об этом ничего не узнает, запросов нет.
     */
    val quietTools: List<ToolExecution> = emptyList(),
    /**
     * Доска живых статусов субагентов хода (волна C, фича B): результат редьюсера
     * [ru.mars.network.repository.SubagentStatusPolicy] — childId -> состояние.
     * Пустая карта = детей не было. Живёт на пузыре СВОЕГО хода (новый ход
     * открывает чистую доску); презентация — [SubagentBoardPresenter].
     */
    val subagents: Map<String, SubagentStatus> = emptyMap(),
)

/** Telemetry of the last finished turn, shown as the one-line summary in quiet mode. */
data class TurnStats(
    /** Number of tool calls the turn made. */
    val steps: Int,
    /** Wall-clock duration of the turn, seconds. */
    val durationSec: Long,
)

class ChatUiState(
    /**
     * Hard memory limits for streamed text accumulation (frame clamp + sliding window with
     * a single truncation marker). Injectable for tests; production uses the defaults:
     * скользящее окно ужато до [TranscriptCapPolicy.MAX_BUBBLE_CHARS] (96K вместо 256K) —
     * один пузырь больше не может держать сотни КБ текста, рвущие рендер и кучу.
     */
    private val bufferGuard: StreamBufferGuard = StreamBufferGuard(
        maxAccumulatedChars = TranscriptCapPolicy.MAX_BUBBLE_CHARS,
    ),
    /**
     * Источник времени для длительности хода ([lastTurnStats]). Инъекция нужна
     * тестам: «41с» хода нельзя проверить, если часы системные. Продакшен —
     * системные часы.
     */
    private val clock: () -> Long = System::currentTimeMillis,
) {
    var status: ChatStatus = ChatStatus.IDLE
        private set
    val messages: MutableList<ChatMessage> = mutableListOf()
    var activeSessionId: String? = null
        private set
    var sessionTitle: String? = null
    var sessions: List<SessionItem> = emptyList()
        private set
    var phase: String? = null
        private set
    /** Approval prompt awaiting the user's decision (dialog is driven by InteractiveRequestController). */
    var pendingApproval: ApprovalPayload? = null
        private set
    /** Clarify prompt awaiting the user's answer (dialog is driven by InteractiveRequestController). */
    var pendingClarify: ClarifyPayload? = null
        private set
    /** Streaming activity display mode (WebUI parity: stream_full / stream_window / stream_quiet). */
    var activityMode: ActivityDisplayMode = ActivityDisplayMode.DEFAULT
        private set
    /**
     * Итог последнего завершённого хода (шаги + длительность). Показывается
     * одной строкой в режиме «Тишина» (см. ChatModePolicy.stepsSummary) —
     * единственный след работы инструментов в режиме чтения. null, пока
     * ход не завершался. Сбрасывается на границе хода/сессии.
     */
    var lastTurnStats: TurnStats? = null
        private set
    /** Момент старта текущего хода (для длительности в [lastTurnStats]); тесты задают явно. */
    var turnStartedAtMillis: Long = 0
        private set
    /** Latest context-window fill level from `metering` frames; null until the server reports one. */
    var contextUsage: ChatEvent.ContextUsage? = null
        private set

    /** Latest todo snapshot, shared by cold session load and live SSE updates. */
    var todoState: TodoSnapshot? = null
        private set

    fun setTodoState(snapshot: TodoSnapshot?) { todoState = snapshot }

    /**
     * Сколько секунд идёт текущий ход; null — ход не идёт или старт неизвестен.
     * Нужно подробной статусной строке режима «Всё» («… · 12с»): инженер видит,
     * сколько уже крутится модель. Считается от [turnStartedAtMillis] того же
     * инжектированного [clock], что и [lastTurnStats], — цифры не разъезжаются.
     */
    fun elapsedSec(): Long? {
        if (status != ChatStatus.TYPING || turnStartedAtMillis <= 0) return null
        return ((clock() - turnStartedAtMillis).coerceAtLeast(0L)) / 1000L
    }

    /**
     * Session-scoped autonomy mode (the agent runs without blocking confirmations). Mirrors the
     * server-side per-session flag (toggle endpoint mapped by the core-network wire adapter);
     * never persisted locally and reset on every session switch/new chat — exactly the WebUI
     * session-flag lifecycle.
     */
    var autonomyEnabled: Boolean = false
        private set

    /** Applies the settled autonomy state reported by the server (toggle result or fresh lookup). */
    fun setAutonomyEnabled(value: Boolean) { autonomyEnabled = value }

    /**
     * Active-turn metadata of the loaded session (`GET /api/session` → `activeTurn`):
     * a server-side attention request (approval/clarify waiting) and a queued user message
     * that has not reached the runtime yet. Cleared on every session swap/turn settle so a
     * stale banner never survives the state it describes.
     */
    var attention: SessionAttention? = null
        private set
    var hasPendingUserMessage: Boolean = false
        private set

    /** True while the transcript streams a REATTACHED turn (vs one started from this device). */
    var reattachedTurn: Boolean = false

    /**
     * A9: серверный набор инструментов открытого диалога (`enabled_toolsets`).
     * `null` — набор по умолчанию, это НЕ пустой набор: пустой список сервер отвергает.
     * Источник истины — ответ сервера, локальный выбор до подтверждения не показывается.
     */
    var enabledToolsets: List<String>? = null

    /** A9: применяет серверное значение набора инструментов. */
    fun applyEnabledToolsets(value: List<String>?) { enabledToolsets = value }

    /**
     * Telemetry for the current turn: how many streamed characters were dropped by
     * [bufferGuard] (frame clamp + window slide). Reset on every turn/session boundary.
     */
    var streamDroppedChars: Long = 0
        private set

    /** Projects the loaded session's [ActiveTurnInfo] into the banner state. */
    fun setActiveTurn(turn: ActiveTurnInfo) {
        attention = turn.attention
        hasPendingUserMessage = turn.hasPendingUserMessage
    }

    /**
     * Opens the streaming bubble for a reattached active turn (no user message is appended —
     * the prompt already lives in the loaded history). Returns false when a turn is already
     * streaming so a double attach can never create two bubbles.
     */
    fun beginReattachedTurn(): Boolean {
        if (status == ChatStatus.TYPING) return false
        status = ChatStatus.TYPING
        reattachedTurn = true
        turnStartedAtMillis = clock()
        streamDroppedChars = 0
        clearSubagentBoard()
        messages += ChatMessage("assistant", status = MessageStatus.STREAMING)
        return true
    }

    /**
     * Abandons a reattached turn that died before delivering anything (e.g. the stream 404'd
     * and settled history is about to replace the transcript): the placeholder bubble is
     * removed when still empty, otherwise it is finalized so no content is lost.
     */
    fun cancelReattachedTurn() {
        val index = messages.indexOfLast { it.role == "assistant" }
        if (reattachedTurn && index >= 0) {
            val bubble = messages[index]
            if (bubble.status == MessageStatus.STREAMING &&
                bubble.text.isBlank() && bubble.thoughts.isEmpty() && bubble.tools.isEmpty()
            ) {
                messages.removeAt(index)
            } else {
                messages[index] = bubble.copy(status = MessageStatus.COMPLETE)
            }
        }
        reattachedTurn = false
        status = ChatStatus.IDLE
        phase = null
        clearPendingInteractive()
    }

    /**
     * Expanded long code listings, keyed «messageIndex:blockIndex». Long blocks are
     * collapsed by default (CodeBlockPresenter); a tap on the toggle flips the key.
     * Cleared on every session swap so indices never leak across transcripts.
     */
    private val expandedCodeBlocks = mutableSetOf<String>()

    fun isCodeBlockExpanded(messageIndex: Int, blockIndex: Int): Boolean =
        "$messageIndex:$blockIndex" in expandedCodeBlocks

    fun toggleCodeBlock(messageIndex: Int, blockIndex: Int) {
        val key = "$messageIndex:$blockIndex"
        if (!expandedCodeBlocks.remove(key)) expandedCodeBlocks.add(key)
    }

    /**
     * Ручные переопределения разворота ГРУППЫ инструментов, ключ — индекс сообщения.
     *
     * Наличие ключа означает «пользователь сам решил»: `true` держит группу
     * развёрнутой, `false` — свёрнутой, независимо от режима активности (паритет с
     * `data-mars-turn-manual` в WebUI). Отсутствие ключа отдаёт начальное состояние
     * режиму ([ToolGroupPresenter]). Чистится при смене сессии, чтобы индексы не
     * переезжали на другой транскрипт.
     */
    private val expandedToolGroups = mutableMapOf<Int, Boolean>()

    fun isToolGroupExpanded(messageIndex: Int): Boolean? = expandedToolGroups[messageIndex]

    fun hasToolGroupOverride(messageIndex: Int): Boolean = expandedToolGroups.containsKey(messageIndex)

    /** Переключает группу: первое нажатие задаёт противоположное текущему состоянию. */
    fun toggleToolGroup(messageIndex: Int, currentlyExpanded: Boolean) {
        expandedToolGroups[messageIndex] = !currentlyExpanded
    }

    /**
     * Switches the display mode and re-applies the expansion policy to the whole
     * transcript so the change is immediately visible — including moving thoughts
     * between the visible list and the quiet buffer (волна 40-C).
     */
    fun setActivityMode(mode: ActivityDisplayMode) {
        activityMode = mode
        messages.replaceAll { if (it.role == "assistant") applyModePolicy(it) else it }
    }

    fun begin(message: String, attachmentNames: List<String> = emptyList()): Boolean {
        if (message.isBlank() && attachmentNames.isEmpty() || status == ChatStatus.TYPING) return false
        status = ChatStatus.TYPING
        turnStartedAtMillis = clock()
        streamDroppedChars = 0
        clearSubagentBoard()
        messages += ChatMessage("user", message, attachments = attachmentNames, status = MessageStatus.COMPLETE)
        messages += ChatMessage("assistant", status = MessageStatus.STREAMING)
        return true
    }

    /**
     * Локальное эхо сообщения, буферизованного офлайн-очередью
     * ([OfflineMessageQueuePolicy]): пользовательский пузырь появляется сразу со
     * статусом PENDING (визуальный признак «ждёт связи»), но ход НЕ начинается —
     * assistant-пузырь не открывается, статус чата не меняется. False при активном
     * ходе (TYPING) или пустом тексте.
     */
    fun beginQueuedEcho(text: String): Boolean {
        if (text.isBlank() || status == ChatStatus.TYPING) return false
        messages += ChatMessage("user", text, status = MessageStatus.PENDING)
        return true
    }

    /**
     * Снятие PENDING-эха сообщения, удалённого из офлайн-очереди или из карточки
     * неотправленных: пузырь «ждёт связи» не должен остаться в транскрипте без
     * самого сообщения. True, если эхо действительно нашлось.
     */
    fun dropQueuedEcho(text: String): Boolean {
        val index = messages.indexOfLast {
            it.role == "user" && it.status == MessageStatus.PENDING && it.text == text
        }
        if (index < 0) return false
        messages.removeAt(index)
        return true
    }

    /**
     * Начало отправки сообщения из офлайн-очереди после восстановления связи:
     * PENDING-эхо (если оно живо в транскрипте) становится COMPLETE — иначе пузырь
     * добавляется заново, — и открывается стримящийся assistant-пузырь. False при
     * активном ходе: flush очереди дождётся его завершения.
     */
    fun beginQueuedSend(text: String): Boolean {
        if (text.isBlank() || status == ChatStatus.TYPING) return false
        status = ChatStatus.TYPING
        turnStartedAtMillis = clock()
        streamDroppedChars = 0
        clearSubagentBoard()
        val echoIndex = messages.indexOfLast {
            it.role == "user" && it.status == MessageStatus.PENDING && it.text == text
        }
        if (echoIndex >= 0) {
            messages[echoIndex] = messages[echoIndex].copy(status = MessageStatus.COMPLETE)
        } else {
            messages += ChatMessage("user", text, status = MessageStatus.COMPLETE)
        }
        messages += ChatMessage("assistant", status = MessageStatus.STREAMING)
        return true
    }

    fun onEvent(event: ChatEvent) {
        // Attention requests are recorded even without a live assistant bubble (e.g. history
        // replay races) so the controller hook never misses a prompt. The context meter is
        // session-level UI (composer indicator), so it is recorded here too.
        when (event) {
            is ChatEvent.ApprovalRequired -> pendingApproval = event.payload
            is ChatEvent.ClarifyRequired -> pendingClarify = event.payload
            is ChatEvent.ContextUsage -> contextUsage = event
            else -> Unit
        }
        // Граница промежуточной реплики агента (`interim_assistant`): ход режется на
        // самостоятельные сообщения — та же семантика, что в WebUI: реплика, её
        // карточки инструментов, следующая реплика — каждая в своём пузыре.
        // Решение «резать или нет» — чистая [InterimSegmentPolicy]; разрез
        // выполняется ДО поиска целевого пузыря, чтобы текст лёг уже в новый.
        applySegmentBoundary(event)
        // Кадр-маркер (`already_streamed`) нёс только границу: дописывать нечего.
        if (event is ChatEvent.Chunk && event.breaksSegment && event.text.isBlank()) return
        val index = messages.indexOfLast { it.role == "assistant" }
        if (index < 0) return
        val current = messages[index]
        messages[index] = when (event) {
            is ChatEvent.SessionBound -> { activeSessionId = event.sessionId; current }
            is ChatEvent.StreamStarted -> {
                // Фоллбэк turn-start attribution: `effective_model` присутствует в
                // HTTP-ответе chat/start только если сервер нормализовал модель —
                // основной источник (кадр context_status) штампует хост через
                // [stampTurnModel]. Запрошенная клиентом модель НЕ подставляется.
                if (!event.model.isNullOrBlank()) {
                    current.copy(model = event.model, modelProvider = event.provider)
                } else {
                    current
                }
            }
            // OOM/ANR guard: streamed text is accumulated through StreamBufferGuard, so a
            // runaway frame is clamped and the transcript keeps only the freshest tail
            // (prefixed with exactly one truncation marker) instead of growing unbounded.
            is ChatEvent.Chunk -> {
                val guarded = bufferGuard.append(current.text, event.text)
                if (guarded.droppedChars > 0) streamDroppedChars += guarded.droppedChars
                current.copy(text = guarded.text)
            }
            is ChatEvent.Thought -> if (activityMode == ActivityDisplayMode.STREAM_QUIET) {
                // «Тишина»: карточки мыслей нет вообще — ни заголовка, ни чипа.
                // Текст копится в скрытом буфере [ChatMessage.quietThoughts],
                // чтобы смена режима вернула его без потерь.
                current.copy(quietThoughts = current.quietThoughts + event.text)
            } else current.copy(
                thoughts = current.thoughts + event.text,
                // Авто-раскрытие мыслей — только «Всё» (ChatModePolicy): в «Окне»
                // мысли живут свёрнутым чипом «N фрагментов». Ручной разворот
                // человека держится (thoughtsExpanded || …), режим не сбрасывает
                // его на каждом кадре.
                thoughtsExpanded = current.thoughtsExpanded || ChatModePolicy.thoughtsAutoExpanded(activityMode),
            )
            is ChatEvent.ToolCall -> if (activityMode == ActivityDisplayMode.STREAM_QUIET) {
                // «Тишина»: пока модель работает, на экране НИ ОДНОЙ плашки
                // инструмента. Вызов уходит в скрытый буфер; на `Done` он
                // вернётся в [tools], где его ждёт строка-итог группы.
                current.copy(quietTools = current.quietTools + ToolExecution(event.id, event.name, event.arguments))
            } else {
                current.copy(
                    tools = applyToolPolicy(current.tools + ToolExecution(event.id, event.name, event.arguments), activityMode),
                )
            }
            is ChatEvent.ToolResult -> if (activityMode == ActivityDisplayMode.STREAM_QUIET) {
                current.copy(quietTools = current.quietTools.map { tool ->
                    if ((event.id != null && tool.id == event.id) || (event.id == null && tool.name == event.name && tool.result == null)) {
                        tool.copy(result = event.result)
                    } else tool
                })
            } else {
                current.copy(tools = applyToolPolicy(current.tools.map { tool ->
                    if ((event.id != null && tool.id == event.id) || (event.id == null && tool.name == event.name && tool.result == null)) tool.copy(result = event.result) else tool
                }, activityMode))
            }
            is ChatEvent.Phase -> { phase = event.name; current }
            // Transcript parity with the pre-typed mapper: keep a readable trace of the prompt
            // while the structured payload drives the interactive dialog.
            is ChatEvent.ApprovalRequired -> current.copy(thoughts = current.thoughts + approvalThought(event.payload))
            is ChatEvent.ClarifyRequired -> current.copy(thoughts = current.thoughts + clarifyThought(event.payload))
            // Transcript trace for the undelivered steer; ChatActivity additionally returns the
            // text to the composer input (WebUI pending_steer_leftover parity).
            is ChatEvent.SteerLeftover -> current.copy(thoughts = current.thoughts + "Направление не доставлено: ${event.text}")
            // Session-level meter (composer indicator) — the transcript itself is untouched.
            is ChatEvent.ContextUsage -> current
            ChatEvent.Done -> {
                // Итог хода для режима «Тишина» считается ДО завершения: шаги —
                // число вызовов инструментов хода (в «Тишине» они ждут в
                // [ChatMessage.quietTools]), длительность — от старта хода.
                // В «Всё»/«Окне» строка-итог показывается иначе, но состояние
                // ведётся всегда — смена режима после хода даёт готовый итог.
                val turnTools = if (activityMode == ActivityDisplayMode.STREAM_QUIET) {
                    // «Тишина» возвращает скрытые вызовы на экран: после хода в
                    // карточке ответа появляется строка-итог группы, и без данных
                    // ей нечего считать.
                    current.tools + current.quietTools
                } else {
                    current.tools
                }
                val stats = TurnStats(
                    steps = turnTools.size,
                    durationSec = if (turnStartedAtMillis > 0) {
                        ((clock() - turnStartedAtMillis).coerceAtLeast(0L)) / 1000L
                    } else 0L,
                )
                lastTurnStats = stats
                current.copy(
                    status = MessageStatus.COMPLETE,
                    turnStats = stats,
                    tools = turnTools.map { tool ->
                        if (activityMode == ActivityDisplayMode.STREAM_FULL) tool else tool.copy(expanded = false)
                    },
                    quietTools = emptyList(),
                    thoughtsExpanded = ChatModePolicy.thoughtsAutoExpanded(activityMode),
                )
            }
            is ChatEvent.Error -> current.copy(
                text = current.text + "\nОшибка: " + event.message,
                status = MessageStatus.ERROR,
                tools = current.tools + current.quietTools,
                quietTools = emptyList(),
            )
        }
        when (event) {
            ChatEvent.Done -> complete()
            is ChatEvent.Error -> fail()
            else -> Unit
        }
    }

    /**
     * Применяет границу сегмента (`interim_assistant`) к транскрипту.
     *
     * Решение принимает чистая [InterimSegmentPolicy]; здесь — переход состояния:
     * - [InterimSegmentPolicy.Decision.RESTART_EMPTY]: текущий пузырь пуст,
     *   нового не открываем (иначе стрим плодил бы пустые карточки);
     * - [InterimSegmentPolicy.Decision.START_NEW_BUBBLE]: текущий пузырь
     *   финализируется (он завершён как самостоятельное сообщение) и открывается
     *   следующий стримящийся — текст реплики ляжет уже в него;
     * - [InterimSegmentPolicy.Decision.KEEP]: границы нет.
     *
     * Вызывается ДО обработки самого кадра: [ChatUiState.onEvent] ищет «последний
     * assistant-пузырь» уже после разреза, поэтому дельта попадает в новый пузырь.
     */
    private fun applySegmentBoundary(event: ChatEvent) {
        if (event !is ChatEvent.Chunk || !event.breaksSegment) return
        val index = messages.indexOfLast { it.role == "assistant" }
        val current = messages.getOrNull(index)
        val decision = InterimSegmentPolicy.onInterimFrame(
            bubbleHasContent = current != null && InterimSegmentPolicy.hasContent(current),
            markerFrame = event.alreadyStreamed,
        )
        when (decision) {
            InterimSegmentPolicy.Decision.KEEP -> Unit
            InterimSegmentPolicy.Decision.RESTART_EMPTY -> Unit
            InterimSegmentPolicy.Decision.START_NEW_BUBBLE -> {
                if (current != null) {
                    messages[index] = current.copy(status = MessageStatus.COMPLETE)
                }
                messages += ChatMessage("assistant", status = MessageStatus.STREAMING)
            }
        }
    }

    fun complete() { status = ChatStatus.RECEIVED; phase = null; reattachedTurn = false; clearActiveTurnFlags(); clearPendingInteractive(); markAssistant(MessageStatus.COMPLETE) }

    /**
     * Фактическая модель хода из открывающего кадра `context_status` (волна C,
     * фича A) — ОСНОВНОЙ источник подписи карточки ответа: сервер сообщает
     * resolved_model/resolved_provider, с которыми конструируется агент. Штамп
     * ложится на ТЕКУЩИЙ assistant-пузырь; новый ход открывает чистый пузырь,
     * прежняя модель в него не протекает. Пустое/пробельное значение = «сервер
     * не сообщил» — штамп не ставится и прежний не затирается.
     *
     * @return true — штамп изменил состояние (хост перерисовывает карточку).
     */
    fun stampTurnModel(model: String?, provider: String?): Boolean {
        val name = model?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        val vendor = provider?.trim()?.takeIf { it.isNotEmpty() }
        val index = messages.indexOfLast { it.role == "assistant" }
        if (index < 0) return false
        val current = messages[index]
        if (current.model == name && current.modelProvider == vendor) return false
        messages[index] = current.copy(model = name, modelProvider = vendor)
        return true
    }

    /**
     * Доска живых статусов субагентов ТЕКУЩЕГО хода (волна C, фича B): редьюсер
     * [SubagentStatusPolicy] — единственная правда о состояниях детей; каждый
     * кадр `subagent_*`/`delegate.*` проходит через него, а результат штампует
     * ся на текущий assistant-пузырь (карточка родителя показывает доску без
     * открытия дочернего экрана). Доска живёт в рамках хода: [begin]/
     * [beginQueuedSend]/[startNewSession] открывают чистую.
     */
    private var subagentBoard: Map<String, SubagentStatus> = emptyMap()

    /**
     * Применяет кадр статуса субагента к доске хода.
     *
     * @return true — доска изменилась (хост перерисовывает карточку).
     */
    fun applySubagentUpdate(update: SubagentUpdate): Boolean {
        val next = SubagentStatusPolicy.apply(subagentBoard, update)
        if (next == subagentBoard) return false
        subagentBoard = next
        val index = messages.indexOfLast { it.role == "assistant" }
        if (index >= 0 && messages[index].subagents != next) {
            messages[index] = messages[index].copy(subagents = next)
        }
        return true
    }

    /** Сброс доски субагентов на границе хода/сессии (новый ход — чистая доска). */
    private fun clearSubagentBoard() { subagentBoard = emptyMap() }

    fun fail() { status = ChatStatus.ERROR; phase = null; reattachedTurn = false; clearActiveTurnFlags(); clearPendingInteractive(); markAssistant(MessageStatus.ERROR) }
    fun cancel() { status = ChatStatus.IDLE; phase = null; reattachedTurn = false; clearPendingInteractive(); markAssistant(MessageStatus.COMPLETE) }
    fun startNewSession() { activeSessionId = null; sessionTitle = null; messages.clear(); status = ChatStatus.IDLE; phase = null; contextUsage = null; todoState = null; expandedCodeBlocks.clear(); expandedToolGroups.clear(); autonomyEnabled = false; reattachedTurn = false; streamDroppedChars = 0; lastTurnStats = null; turnStartedAtMillis = 0; clearSubagentBoard(); clearActiveTurnFlags(); clearPendingInteractive() }
    fun setSessions(value: List<SessionItem>) { sessions = value }

    /**
     * Живой заголовок сессии (SSE-кадр `title`, авто-титлинг на ходу): шапка диалога
     * получает новый текст, строка в уже загруженном списке — тоже, без
     * `GET /api/session`. Возвращает true, если картинка реально изменилась —
     * вызывающий перерисовывает шапку только в этом случае.
     */
    fun applySessionTitle(sessionId: String, title: String): Boolean {
        // Шапка — только у активной сессии; чужой кадр правит лишь строку списка.
        val headerChanged = sessionId == activeSessionId && sessionTitle != title
        if (sessionId == activeSessionId) sessionTitle = title
        sessions = SessionTitlePolicy.renamed(sessions, sessionId, title)
        return headerChanged
    }

    /**
     * Rows for the sessions drawer (WebUI parity #5244/#5305): delegated
     * subagent children ([SessionItem.isSubagent]) are hidden from the main
     * list by default — the WebUI sidebar stacks them under the parent's
     * lineage and suppresses them when the parent is out of scope, so the
     * flat mobile drawer must not promote them to top-level rows.
     * [showSubagents] reveals them (drawer toggle, marked with a «субагент»
     * badge); the currently-open session always stays visible so the active
     * row never disappears mid-delegation.
     */
    /** Rows for the drawer, with subagents attached immediately after their parent. */
    fun drawerSessions(showSubagents: Boolean = false, currentSessionId: String? = null): List<SessionItem> {
        val visible = sessions.filter { showSubagents || !it.isSubagent || it.id == currentSessionId }
        if (!showSubagents) return visible
        val byId = visible.associateBy { it.id }
        val byParent = visible.filter { it.parentSessionId != null }
            .groupBy { it.parentSessionId }
        val emitted = mutableSetOf<String>()
        val result = mutableListOf<SessionItem>()

        fun append(node: SessionItem) {
            if (!emitted.add(node.id)) return
            result += node
            byParent[node.id].orEmpty()
                .sortedByDescending { SessionRecency.millis(it) }
                .forEach(::append)
        }

        val roots = visible.filter { it.parentSessionId == null }
            .sortedByDescending { SessionRecency.millis(it) }
        roots.filterNot { it.isSubagent }.forEach(::append)
        roots.filter { it.isSubagent }.forEach(::append)
        // Orphans (parent out of scope) never compete with rooted rows: tail, newest first.
        visible.filter { it.parentSessionId != null && it.parentSessionId !in byId }
            .sortedByDescending { SessionRecency.millis(it) }
            .forEach(::append)
        // Cycles have no natural root; keep every remaining row visible exactly once.
        visible.filter { it.id !in emitted }
            .sortedByDescending { SessionRecency.millis(it) }
            .forEach(::append)
        return result
    }

    /** Текст последнего ответа ассистента (локальный буфер прерванного хода). */
    fun lastAssistantText(): String = messages.lastOrNull { it.role == "assistant" }?.text.orEmpty()

    /**
     * Догон прерванного хода: дописывает локально сохранённый хвост ответа, которого нет
     * в серверной истории ([InterruptedTurnPolicy]). Ход на сервере уже мёртв, поэтому
     * фрагмент показывается как завершённый ответ, а не как «печатающийся».
     *
     * Возвращает false, если дописывать некуда (нет assistant-сообщения и пустой текст).
     */
    fun appendRecoveredFragment(text: String): Boolean {
        if (text.isBlank()) return false
        val index = messages.indexOfLast { it.role == "assistant" }
        if (index >= 0) {
            val last = messages[index]
            messages[index] = last.copy(text = last.text + text, status = MessageStatus.COMPLETE)
        } else {
            messages += ChatMessage(role = "assistant", text = text, status = MessageStatus.COMPLETE)
        }
        status = ChatStatus.RECEIVED
        return true
    }

    fun bindSession(
        id: String?,
        title: String?,
        history: List<ChatMessage>,
        /**
         * Cold context snapshot из `GET /api/session` ([ru.mars.network.model.SessionDetail.contextUsage]).
         * Раньше кольцо заполнения оставалось пустым до ПЕРВОГО хода в диалоге: bindSession
         * его сбрасывал, а refill давали только живые `metering`-кадры. null = сервер не
         * прислал метрик (это не «0%», кольцо просто скрыто).
         */
        contextUsage: ChatEvent.ContextUsage? = null,
    ) {
        todoState = null; activeSessionId = id; sessionTitle = title; messages.clear()
        // История приходит с сервера БЕЗ учёта режима чтения: мысли и вызовы в ней
        // лежат полными. Прогоняем её через ту же политику, что и живой стрим, —
        // иначе «Тишина» открывала бы старый длинный ответ с карточкой мыслей и
        // плашками инструментов, то есть ровно тем, от чего режим избавляет.
        // Длительности хода в истории нет ([ChatMessage.turnStats] == null) —
        // строка-итог честно покажет «N шагов» без выдуманных секунд.
        messages.addAll(TranscriptCapPolicy.capMessages(history).map { if (it.role == "assistant") applyModePolicy(it) else it })
        status = ChatStatus.IDLE; phase = null; this.contextUsage = contextUsage; expandedCodeBlocks.clear(); expandedToolGroups.clear(); autonomyEnabled = false; reattachedTurn = false; streamDroppedChars = 0; lastTurnStats = null; turnStartedAtMillis = 0; clearSubagentBoard(); clearActiveTurnFlags(); clearPendingInteractive()
    }

    fun toggleThoughts(index: Int) { messages.getOrNull(index)?.let { messages[index] = it.copy(thoughtsExpanded = !it.thoughtsExpanded) } }
    fun toggleTool(messageIndex: Int, toolIndex: Int) { messages.getOrNull(messageIndex)?.let { m -> if (toolIndex in m.tools.indices) messages[messageIndex] = m.copy(tools = m.tools.mapIndexed { i, t -> if (i == toolIndex) t.copy(expanded = !t.expanded) else t }) } }

    /** Called by the interactive controller once an approval was answered or dismissed. */
    fun resolveApproval() { pendingApproval = null }

    /** Called by the interactive controller once a clarify was answered or dismissed. */
    fun resolveClarify() { pendingClarify = null }

    /**
     * Карточка пришла живым каналом (`/api/approval/stream`), а не кадром хода: запоминаем
     * только состояние очереди — трейс в транскрипте здесь был бы артефактом хода, которого
     * уже нет. Состояние нужно хосту: по нему [ChatSessionLifecycleSection] отказывает
     * висящему запросу при закрытии диалога.
     */
    fun recordPendingApproval(payload: ApprovalPayload) { pendingApproval = payload }

    /** То же для clarify. */
    fun recordPendingClarify(payload: ClarifyPayload) { pendingClarify = payload }

    private fun clearPendingInteractive() { pendingApproval = null; pendingClarify = null }

    /** Drops the active-turn banner state (attention / queued message) — the turn has settled or the session was swapped. */
    private fun clearActiveTurnFlags() { attention = null; hasPendingUserMessage = false }

    /** Re-applies the current [activityMode] expansion policy to one assistant message. */
    private fun applyModePolicy(message: ChatMessage): ChatMessage {
        // «Тишина» прячет мысли ЦЕЛИКОМ (вместе с заголовком карточки), а не
        // сворачивает их: в режиме чтения между человеком и ответом не должно
        // быть ни одной служебной строки. Тексты переезжают в [ChatMessage.quietThoughts]
        // и возвращаются обратно при уходе из режима — без запроса к серверу.
        val quiet = activityMode == ActivityDisplayMode.STREAM_QUIET
        val visibleThoughts = if (quiet) emptyList() else message.thoughts + message.quietThoughts
        val hiddenThoughts = if (quiet) message.quietThoughts + message.thoughts else emptyList()
        // Вызовы инструментов прячутся только у ЕЩЁ ИДУЩЕГО хода: после него
        // строка-итог группы («12 шагов · 41с») обязана быть видна.
        val streaming = message.status == MessageStatus.STREAMING
        val hideTools = quiet && streaming
        val visibleTools = if (hideTools) emptyList() else message.tools + message.quietTools
        val hiddenTools = if (hideTools) message.quietTools + message.tools else emptyList()
        return message.copy(
            thoughts = visibleThoughts,
            quietThoughts = hiddenThoughts,
            tools = applyToolPolicy(visibleTools, activityMode),
            quietTools = hiddenTools,
            // Авто-разворот мыслей — только «Всё»; ручной разворот после смены режима
            // не сохраняется: смена режима — это смена способа ЧТЕНИЯ, а режим
            // «Тишина» обязан убрать тело мыслей из транскрипта целиком.
            thoughtsExpanded = ChatModePolicy.thoughtsAutoExpanded(activityMode) && visibleThoughts.isNotEmpty(),
        )
    }

    /**
     * Возврат скрытых «Тишиной» вызовов в карточку: нужен на границе хода
     * (`Done`/`cancel`/`fail`), когда строка-итог группы должна получить данные.
     */
    private fun restoreQuietTools(message: ChatMessage): ChatMessage =
        if (message.quietTools.isEmpty()) {
            message
        } else {
            message.copy(tools = message.tools + message.quietTools, quietTools = emptyList())
        }

    /**
     * Streaming-window policy for the tool list — единая точка, вызываемая и
     * на каждом кадре, и при смене режима:
     * - STREAM_FULL: каждый вызов раскрыт (инженерный режим);
     * - STREAM_WINDOW: раскрыт только бегущий вызов (result == null);
     * - STREAM_QUIET: всё свёрнуто — режим чтения не показывает аргументы.
     * Решение «раскрыт ли один вызов» живёт в [ChatModePolicy.toolExpanded],
     * чтобы группа и одиночная карточка не разъезжались.
     */
    private fun applyToolPolicy(tools: List<ToolExecution>, mode: ActivityDisplayMode): List<ToolExecution> =
        tools.map { it.copy(expanded = ChatModePolicy.toolExpanded(it, mode)) }

    private fun approvalThought(payload: ApprovalPayload): String {
        val detail = payload.description.ifBlank { payload.command.ifBlank { payload.tool.orEmpty() } }
        return if (detail.isBlank()) "Требуется подтверждение" else "Требуется подтверждение: $detail"
    }

    private fun clarifyThought(payload: ClarifyPayload): String {
        val suffix = if (payload.choices.isEmpty()) "" else " (варианты: ${payload.choices.joinToString(" / ")})"
        return "Требуется уточнение: ${payload.question}$suffix"
    }

    private fun markAssistant(value: MessageStatus) {
        val i = messages.indexOfLast { it.role == "assistant" }
        if (i >= 0) {
            val message = messages[i]
            // Ход больше не идёт: скрытые «Тишиной» вызовы возвращаются в
            // карточку, иначе строка-итог группы осталась бы пустой.
            messages[i] = restoreQuietTools(message).copy(status = value)
        }
    }
}
