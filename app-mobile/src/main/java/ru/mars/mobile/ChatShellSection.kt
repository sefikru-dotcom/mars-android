package ru.mars.mobile

import android.Manifest
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.OpenableColumns
import android.provider.Settings
import android.text.ClipboardManager
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.view.animation.DecelerateInterpolator
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.mars.network.cache.SessionOfflineCache
import ru.mars.network.cache.SharedPreferencesKeyValueStore
import ru.mars.network.credential.AndroidKeyStoreCredentialStore
import ru.mars.network.model.ActiveTurnInfo
import ru.mars.network.model.ChatAttachment
import ru.mars.network.model.ChatEvent
import ru.mars.network.model.ConsumedDeviceCredential
import ru.mars.network.model.ContextStatusUpdate
import ru.mars.network.model.MusicTrack
import ru.mars.network.model.SessionItem
import ru.mars.network.model.SessionDetail
import ru.mars.network.model.SessionUsage
import ru.mars.network.model.SessionAttention
import ru.mars.network.model.ApprovalPayload
import ru.mars.network.model.SubagentStatusUpdate
import ru.mars.network.repository.ChatRepository
import ru.mars.network.repository.ApprovalChoice
import ru.mars.network.repository.CompressionSummary
import ru.mars.network.repository.ContextCompressionRepository
import ru.mars.network.repository.InteractiveRequestsRepository
import ru.mars.network.repository.ModelsRepository
import ru.mars.network.repository.PairingRepository
import ru.mars.network.repository.PendingApprovalLookup
import ru.mars.network.repository.PendingClarifyLookup
import ru.mars.network.repository.ReasoningRepository
import ru.mars.network.repository.ReasoningStatusResult
import ru.mars.network.repository.ProviderQuotaOutcome
import ru.mars.network.repository.SessionToolsetsOutcome
import ru.mars.network.repository.SessionRepository
import ru.mars.network.repository.SessionAutonomyRepository
import ru.mars.network.repository.AutonomyLookup
import ru.mars.network.repository.TranscribeOutcome
import ru.mars.network.repository.UploadOutcome
import ru.mars.network.repository.UploadTooLargeException
import ru.mars.network.repository.WorkspaceRepository
import ru.mars.network.repository.readBoundedUploadPayload

/**
 * Оболочка экрана чата: каркас, чипы, скролл, мини-плеер.
 *
 * Вынесено из [ChatActivity] (W4, технический долг): те же extension-функции на
 * Activity, что были в God Object, поэтому проводка и поведение не меняются.
 *
 * Волна 28: левый бар (DrawerLayout + шторка разделов) убран — разделы переехали
 * на стартовый «живой хаб» ([HomeActivity]). Здесь остался только контент чата
 * поверх общей вуали экрана.
 */
internal fun ChatActivity.buildView(): View {
    // Вуаль экрана живёт ЗДЕСЬ и только здесь: под ней оконный кадр
    // (@drawable/mars_window_bg). Контент чата прозрачный (ChatScreenScaffold),
    // поэтому кадр виден на всём экране.
    //
    // Почему это важно: раньше ту же вуаль ставил ещё и корень каркаса чата
    // (ChatScreenScaffold), то есть она накладывалась дважды. 0x6B два раза —
    // это альфа 0.66 вместо 0.42: кадр давал 13/255 на диске планеты, и экран
    // читался как чёрный, а «стеклянные» карточки просвечивали пустотой.
    val root = FrameLayout(this).apply { setBackgroundColor(MarsTheme.SCREEN_VEIL) }
    root.addView(buildChatContent(), FrameLayout.LayoutParams(-1, -1))
    return MarsSpaceBackgroundView.wrap(this, root)
}

/**
 * Клик по разделу — из шторки волны 2, убранной в волне 28. Логика навигации
 * раздела осталась: [AppNavPolicy.selectSection] из текущего состояния.
 * CHAT → корень раздела (уровень списка диалогов, отдельный экран); остальные
 * разделы → свои Activity через [AppNavIntents.sectionIntent].
 */
internal fun ChatActivity.onSectionSelected(destination: AppDestination) {
    val current = chatNavState()
    val next = AppNavPolicy.selectSection(current, destination)
    if (next == current) return // идемпотентно: уже на корне раздела
    if (next.section == AppDestination.CHAT) {
        navigateToSessionList()
        return
    }
    startActivity(AppNavIntents.sectionIntent(this, destination, currentSessionId))
}

/**
 * Живое навигационное состояние экрана ([AppNavState]): ChatActivity —
 * уровень диалога раздела CHAT, всегда [ChatLevel.Session]. «Новый чат»,
 * ещё не созданный на сервере, представляется UI-ключом [ChatActivity.NEW_CHAT_NAV_KEY]
 * (плейсхолдер не покидает UI-слой), поэтому ChatActivity никогда не
 * является корнем раздела — корень хостит ChatSessionsActivity.
 */
internal fun ChatActivity.chatNavState(): AppNavState = AppNavPolicy.openSession(
    AppNavState.INITIAL,
    currentSessionId?.trim().orEmpty().ifEmpty { ChatActivity.NEW_CHAT_NAV_KEY },
)

/**
 * чат → диалоги: корневой уровень раздела CHAT. CLEAR_TOP|SINGLE_TOP
 * переиспользует уже существующий ChatSessionsActivity из стека и
 * закрывает диалог над ним — стек остаётся двухуровневым.
 */
internal fun ChatActivity.navigateToSessionList() {
    startActivity(AppNavIntents.sessionListIntent(this))
    finish()
}

/**
 * Каркас экрана чата собирает [ChatScreenScaffold] (чистый рефакторинг: вид и поведение
 * прежние — тот же порядок вставки, те же LayoutParams, тексты и обработчики). Activity
 * остаётся тонким делегатом: отдаёт каркасу колбэки и подписи чипов, а полученные view
 * раскладывает по своим полям — на них по-прежнему смотрят update*-методы и рендер
 * транскрипта в этом классе.
 */
internal fun ChatActivity.buildChatContent(): View {
    val v = ChatScreenScaffold.build(this, scaffoldHost)
    networkBanner = v.networkBanner
    sessionTitleView = v.sessionTitle
    miniPlayerBox = v.miniPlayer.box
    miniPlayerTitle = v.miniPlayer.title
    miniPlayerPlayBtn = v.miniPlayer.playBtn
    miniPlayerRemote = v.miniPlayer.remoteLabel
    miniPlayerListenBtn = v.miniPlayer.listenBtn
    miniPlayerVolume = v.miniPlayer.volume
    miniPlayerCover = v.miniPlayer.cover
    miniPlayerCoverPlaceholder = v.miniPlayer.coverPlaceholder
    miniPlayerHeartBtn = v.miniPlayer.heartBtn
    statusView = v.statusView
    searchPlate = v.search.plate
    searchInput = v.search.input
    searchCounter = v.search.counter
    attachmentChips = v.attachmentChips
    scroll = v.transcript.scroll
    messages = v.transcript.messages
    scrollToBottomFab = v.transcript.fab
    quickChipsScroll = v.quickChipsScroll
    smartChipsRow = v.smartChipsRow
    todoWidgetPlate = v.todo.plate
    todoWidgetHeader = v.todo.header
    todoWidgetTitle = v.todo.title
    todoWidgetChevron = v.todo.chevron
    todoWidgetContainer = v.todo.container
    liveRunPlate = v.liveRun.plate
    liveRunLabel = v.liveRun.label
    liveRunDetail = v.liveRun.detail
    queuePlate = v.queue.plate
    queueTitle = v.queue.title
    queueRows = v.queue.rows
    queueDiscardAll = v.queue.discardAll
    goalPlate = v.goal.plate
    goalDot = v.goal.dot
    goalTitle = v.goal.title
    goalDetail = v.goal.detail
    composerQuoteView = v.composer.quoteView
    composerQuoteTitle = v.composer.quoteTitle
    composerQuoteExcerpt = v.composer.quoteExcerpt
    input = v.composer.input
    // O7: реальный фокус поля — вход в [ComposerInputGuardPolicy]. Без него политика
    // не знает, был ли фокус у композера до обрыва связи, и не восстановит его.
    input.onFocusChangeListener = View.OnFocusChangeListener { _, focused ->
        composerGuard.onComposerFocusChanged(focused)
    }
    modelBtn = v.composer.modelBtn
    reasoningBtn = v.composer.reasoningBtn
    activityModeBtn = v.composer.activityModeBtn
    workspaceBtn = v.composer.workspaceBtn
    contextRing = v.composer.contextRing
    contextRow = v.composer.contextRow
    contextCaption = v.composer.contextCaption
    usageIndicator = v.composer.usageIndicator
    toolsetsChip = v.composer.toolsetsChip
    quotaChip = v.composer.quotaChip
    voiceBtn = v.composer.voiceBtn
    volumeBtn = v.composer.volumeBtn
    sendButton = v.composer.sendButton
    // Прежний вызов в конце сборки композера: поля уже разложены, кнопка озвучки
    // получает тон по текущему режиму автоозвучивания (до attach, как и раньше).
    updateVolumeBtn()
    // Кнопка микрофона получает нейтральный вид (режим выключен) до первого кадра.
    renderVoiceButton()
    return v.root
}

/**
 * Хост каркаса экрана: каркас не держит Activity, поэтому всё, что раньше он дёргал
 * напрямую, приходит отсюда. Вызовы с теми же именами, что у методов Activity,
 * квалифицированы `this@createScaffoldHost` — иначе был бы рекурсивный вызов себя.
 */
internal fun ChatActivity.createScaffoldHost(): ChatScreenScaffold.Host = object : ChatScreenScaffold.Host {
    override fun onMenuClick() {
        // Волна 28: левый бар убран, кнопка меню в шапке ведёт на «живой хаб» —
        // стартовый экран с разделами (HomeActivity) поверх текущего стека.
        startActivity(Intent(this@createScaffoldHost, HomeActivity::class.java))
    }

    override fun onNewChat() {
        this@createScaffoldHost.startNewChat()
    }

    override fun openMusic() {
        startActivity(Intent(this@createScaffoldHost, MusicActivity::class.java))
    }

    // Пульт мини-плеера: чистое решение (локально или на чужое устройство) — в ChatShellSection.
    override fun onMiniPlayerTogglePlay() { this@createScaffoldHost.miniPlayerTogglePlay() }
    override fun onMiniPlayerPrevious() { this@createScaffoldHost.miniPlayerPrevious() }
    override fun onMiniPlayerNext() { this@createScaffoldHost.miniPlayerNext() }
    override fun onMiniPlayerListenHere() { this@createScaffoldHost.miniPlayerListenHere() }
    override fun onMiniPlayerVolume(percent: Int) { this@createScaffoldHost.miniPlayerVolumeChanged(percent) }

    /**
     * Лайк трека полосы. Трек берётся из того же снимка, что показывает полоса
     * ([miniPlayerState.trackId]): сначала локальный текущий, иначе трек remote-сессии —
     * ровно тот, чей id «посчитала» политика. Ошибка сети остаётся в статусной строке:
     * молча «проглотить» неудачный лайк значит показать ложное состояние сердечка —
     * но сердечко перерисуется из общего кэша [MusicSession.favoriteIds] после ответа.
     */
    override fun onMiniPlayerToggleFavorite() {
        val id = miniPlayerState.trackId ?: return
        val track = MarsMusicPlayer.currentTrack?.takeIf { it.id == id }
            ?: MusicSession.currentView().track?.takeIf { it.id == id }
            ?: return
        MusicSession.toggleFavorite(track) { ok ->
            // null — сбой сети: кэш не тронут, сердечко остаётся прежним; говорим об этом.
            if (ok == null) runOnUiThread { if (isStatusViewReady()) statusView.text = "Не удалось изменить избранное" }
            else updateMiniPlayerForSession(MusicSession.currentView())
        }
    }

    override fun navigateTranscriptSearch(forward: Boolean) {
        this@createScaffoldHost.navigateTranscriptSearch(forward)
    }

    override fun refreshTranscriptSearch(resetPosition: Boolean, scrollToMatch: Boolean) {
        this@createScaffoldHost.refreshTranscriptSearch(resetPosition = resetPosition, scrollToMatch = scrollToMatch)
    }

    override fun closeTranscriptSearch() {
        this@createScaffoldHost.closeTranscriptSearch()
    }

    // Прокрутка транскрипта питает политики так же, как прежний inline-листенер:
    // расстояние до низа -> auto-scroll -> видимость FAB.
    override fun onTranscriptScrolled() {
        val distance = distanceFromBottomPx()
        autoScroll.onViewportDistanceFromBottom(distance)
        scrollToBottomPolicy.onViewportDistanceFromBottom(distance)
        syncScrollToBottomFab()
    }

    override fun onJumpToLatest() {
        jumpToLatestFromFab()
    }

    override fun quickSend(text: String) {
        this@createScaffoldHost.quickSend(text)
    }

    override fun finishSession() {
        this@createScaffoldHost.finishSession()
    }

    override fun toggleTodoWidget() {
        todoWidgetExpanded = !todoWidgetExpanded
        updateTodoWidget()
    }

    override fun retryQueuedMessage(messageId: String) {
        this@createScaffoldHost.retryQueuedMessage(messageId)
    }

    override fun discardQueuedMessage(messageId: String) {
        this@createScaffoldHost.requestDiscardQueued(messageId)
    }

    override fun discardAllQueuedMessages() {
        this@createScaffoldHost.requestDiscardAllQueued()
    }

    override fun dismissGoalCard() {
        goalCard = GoalLoopPolicy.hidden()
        updateGoalCard()
    }

    override fun onComposerTextChanged(text: String) {
        if (composerTextProgrammatic) return
        // O7: текст набран человеком — с этого момента программные черновики его не
        // перезаписывают (решение принимает [ComposerInputGuardPolicy]).
        composerGuard.onUserEdited()
        scheduleServerDraftSync(text)
    }

    override fun sendMessage() {
        this@createScaffoldHost.sendMessage()
    }

    override fun clearQuote() {
        composerLayoutPresenter.clearQuote()
        updateQuotePlate()
    }

    override fun modelChipLabel(): String = modelSelection.buttonLabel() ?: "Модель"

    override fun activityModeChipLabel(): String = activityModeSelection.buttonLabel()

    override fun workspaceChipLabel(): String =
        workspaceSelection.buttonLabel() ?: "Workspace"

    override fun toolsetsChipLabel(): String = toolsetsPresenter.chipLabel()

    override fun toolsetsChipDescription(): String = toolsetsPresenter.chipDescription()

    override fun chooseModel() {
        this@createScaffoldHost.chooseModel()
    }

    override fun chooseReasoningEffort() {
        this@createScaffoldHost.chooseReasoningEffort()
    }

    override fun chooseActivityMode() {
        this@createScaffoldHost.chooseActivityMode()
    }

    override fun chooseWorkspace() {
        this@createScaffoldHost.chooseWorkspace()
    }

    override fun showContextUsageDetails() {
        this@createScaffoldHost.showContextUsageDetails()
    }

    override fun showSessionUsageDetails() {
        this@createScaffoldHost.showSessionUsageDetails()
    }

    override fun showQuotaDetails() {
        this@createScaffoldHost.showQuotaDetails()
    }

    override fun showToolsetsDialog() {
        this@createScaffoldHost.showToolsetsDialog()
    }

    override fun openTranscriptSearch() {
        this@createScaffoldHost.openTranscriptSearch()
    }

    override fun chooseAttachment() {
        this@createScaffoldHost.chooseAttachment()
    }

    override fun startVoiceInput() {
        this@createScaffoldHost.startVoiceInput()
    }

    override fun toggleHandsFree(): Boolean = this@createScaffoldHost.toggleHandsFree()

    override fun speakLastMessage() {
        this@createScaffoldHost.speakLastMessage()
    }

    override fun toggleAutoSpeak(): Boolean {
        voiceOutput.setAutoSpeak(!voiceOutput.autoSpeakEnabled)
        updateVolumeBtn()
        return voiceOutput.autoSpeakEnabled
    }

    override fun isTyping(): Boolean = uiState.status == ChatStatus.TYPING

    override fun cancelStream() {
        this@createScaffoldHost.cancelStream()
    }
}

internal fun ChatActivity.quickSend(text: String) {
    input.setText(text)
    sendMessage()
}

/** Обработчик перехода сети: баннер обновляется всегда, восстановление связи запускает флаш. */
internal fun ChatActivity.onNetworkTransition(transition: NetworkTransition) {
    updateNetworkBanner()
    // O7: сеть — не владелец композера: текст не трогаем, но фокус, потерянный на
    // обрыве, возвращаем одноразово и только после того, как связь успокоилась.
    composerGuard.onNetworkTransition(transition)
    restoreComposerFocusIfNeeded()
    // Сеть кормится в recovery-цикл: offline → парковка (WaitForNetwork), online →
    // пробуждение и немедленный reattach. LOSING трактуется как offline (сеть сейчас умрёт).
    if (isRecoveryReady()) recovery.onNetworkChanged(transition.current.sendAllowed)
    if (transition.restored) {
        flushOfflineQueue()
        // Список сессий на восстановлении связи обновляется через throttle: моргающая
        // сеть (серия restored-переходов) не должна устраивать шторм GET /api/sessions.
        // Стартовый снимок сети (до первичного восстановления диалога) не триггерит:
        // onCreate сам грузит список — так же, как gated автофлаш очереди выше.
        if (initialRestoreDone) requestSessionListRefresh()
    }
}

/** Баннер: решение (видимость/текст/тон) — чистая NetworkBannerPolicy; хост мапит тон на MarsTheme. */
internal fun ChatActivity.updateNetworkBanner() {
    if (!isNetworkBannerReady()) return
    // Карточка очереди живёт по тем же триггерам, что и баннер (сеть + размер очереди),
    // поэтому обновляется здесь же — до раннего выхода «баннер не нужен».
    updateOfflineQueuePanel()
    val pendingCount = if (isOfflineQueueReady()) offlineQueue.size else 0
    val banner = bannerPolicy.bannerFor(networkPolicy.state, pendingCount)
    networkBanner.visibility = if (banner.visible) View.VISIBLE else View.GONE
    if (!banner.visible) return
    val tone = when (banner.tone) {
        NetworkBannerUi.Tone.OK -> MarsTheme.STATUS_ONLINE
        NetworkBannerUi.Tone.WARNING -> MarsTheme.STATUS_WARNING
        NetworkBannerUi.Tone.ERROR -> MarsTheme.STATUS_ERROR
        NetworkBannerUi.Tone.INFO -> MarsTheme.STATUS_INFO
    }
    networkBanner.text = banner.text
    networkBanner.setTextColor(tone)
    networkBanner.background = MarsTheme.card(this, MarsTheme.SURFACE_CARD, radiusDp = MarsTheme.RADIUS_CARD_DP, strokeColor = tone)
}

/**
 * Доступный заголовок раскрывающейся карточки (thinking/tool/todo): роль кнопки
 * (TalkBack озвучивает «Кнопка» и активирует двойным тапом), единая подпись с
 * состоянием и stateDescription. Тексты решает чистая [ChatA11yPolicy];
 * semantics клика (toggle + renderMessages) остаётся за вызывающим кодом.
 */
internal fun ChatActivity.applyExpandableHeaderA11y(header: View, description: String, state: String) {
    header.contentDescription = description
    ViewCompat.setStateDescription(header, state)
    ViewCompat.setAccessibilityDelegate(header, object : AccessibilityDelegateCompat() {
        override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
            super.onInitializeAccessibilityNodeInfo(host, info)
            info.className = Button::class.java.name
        }
    })
}

/**
 * Делегат a11y-хелпера для секций-расширений: [applyExpandableHeaderA11y] остаётся
 * приватным (контракт проверяет его объявление и делегат в этом файле).
 */
internal fun ChatActivity.applyExpandableHeaderA11yFromSection(header: View, description: String, state: String) =
    applyExpandableHeaderA11y(header, description, state)

/**
 * Smart Quick Chips ribbon (WebUI parity): ровно три быстрых бабла над полем ввода —
 * «Ок», «Продолжай», «Финиш». Владелец: «над полем ввода куча всего, там должно быть
 * всего 3 быстрых бабла ок, продолжай, финиш - как это реализовано в веб версии».
 *
 * Стартовые подсказки и прежняя лента [QuickChips] остаются в политиках (JVM-тесты), но
 * на экран больше не попадают: пустой чат и генерация — полосы нет вовсе, иначе над
 * композером снова получалась бы свалка из двух рядов чипов.
 */
internal fun ChatActivity.renderSmartChips() {
    if (!isSmartChipsRowReady()) return
    val lastAssistant = uiState.messages.lastOrNull { it.role == "assistant" }
    val hasReply = lastAssistant != null &&
        (lastAssistant.text.isNotBlank() || lastAssistant.tools.isNotEmpty() || lastAssistant.thoughts.isNotEmpty())
    val lastTurnFailed = lastAssistant?.status == MessageStatus.ERROR
    val emptyChat = uiState.messages.isEmpty()
    // Политика подсказок остаётся источником решения «есть ли о чём подсказывать» и
    // сохранена ради паритета с прежней лентой; на экран её содержимое больше не идёт —
    // там фиксированные три бабла WebUI.
    @Suppress("UNUSED_VARIABLE")
    val starters = SmartSuggestionsPolicy.suggestionsFor(
        status = uiState.status,
        hasMessages = !emptyChat,
    )
    // Лента зависит только от этих входов: тот же набор — перерисовка не нужна.
    // Раньше на КАЖДОМ кадре стрима сносились и заново инфлейтились кнопки с фонами.
    if (!chipsGate.shouldRender(
            QuickChipsRenderGate.Signature(uiState.status, hasReply, lastTurnFailed, emptyChat)
        )
    ) return
    smartChipsRow.removeAllViews()
    val showQuick = !emptyChat && uiState.status != ChatStatus.TYPING
    if (!showQuick) {
        smartChipsRow.visibility = View.GONE
        return
    }
    val row = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    // 1) «Ок» — принимает предложенный план и сразу запускает реализацию.
    row.addView(
        buildRibbonChip("Ок", R.drawable.ic_check, "Ок, принимаю предложенный план, реализуй"),
        LinearLayout.LayoutParams(-2, dp(34)).apply { marginEnd = dp(6) },
    )
    // 2) «Продолжай» — агент идёт дальше с того места, где остановился.
    row.addView(
        buildRibbonChip("Продолжай", R.drawable.ic_play, "Продолжай"),
        LinearLayout.LayoutParams(-2, dp(34)).apply { marginEnd = dp(6) },
    )
    // 3) «Финиш» — закрывает сессию (тот же путь, что у quick-подсказки «Финиш»).
    row.addView(
        buildRibbonChip("Финиш", R.drawable.ic_close, "Ок, закрываю чат").apply {
            setOnClickListener { finishSession() }
        },
        LinearLayout.LayoutParams(-2, dp(34)),
    )
    smartChipsRow.addView(row)
    smartChipsRow.visibility = View.VISIBLE
}

internal fun ChatActivity.buildSmartChip(chip: QuickChip): Button =
    buildRibbonChip(chip.label, smartChipIcon(chip.id), chip.message)

/** Одна кнопка ленты: монохромная иконка + подпись, без эмодзи и типографских глифов. */
internal fun ChatActivity.buildRibbonChip(label: String, iconRes: Int, message: String): Button = Button(this).apply {
    text = label
    textSize = MarsTheme.TEXT_LABEL_SP
    isAllCaps = false
    setTextColor(MarsTheme.TEXT)
    background = MarsTheme.pill(this@buildRibbonChip, MarsTheme.SURFACE_SUBTLE, strokeColor = MarsTheme.BORDER_MUTED)
    setPadding(dp(12), dp(4), dp(14), dp(4))
    setCompoundDrawablesRelativeWithIntrinsicBounds(iconRes, 0, 0, 0)
    compoundDrawablePadding = dp(6)
    compoundDrawableTintList = ColorStateList.valueOf(MarsTheme.ACCENT_TEXT)
    gravity = Gravity.CENTER
    minimumHeight = 0
    minHeight = 0
    stateListAnimator = null
    contentDescription = label
    setOnClickListener { quickSend(message) }
    // Компактный вид сохранён, но зона нажатия доведена до 48 dp:
    // измеренная высота чипа была 33.9 dp.
    MarsTheme.expandTouchTarget(this)
}

internal fun ChatActivity.starterIcon(id: SmartSuggestionId): Int = when (id) {
    SmartSuggestionId.SERVER_STATUS -> R.drawable.ic_status
    SmartSuggestionId.DAY_SUMMARY -> R.drawable.ic_insights
    SmartSuggestionId.PROJECTS -> R.drawable.ic_projects
    SmartSuggestionId.MUSIC -> R.drawable.ic_music
    SmartSuggestionId.CONTINUE -> R.drawable.ic_play
    SmartSuggestionId.EXPLAIN -> R.drawable.ic_help
}

internal fun ChatActivity.smartChipIcon(id: QuickChipId): Int = when (id) {
    QuickChipId.OK -> R.drawable.ic_check
    QuickChipId.CONTINUE -> R.drawable.ic_play
    QuickChipId.ROLLBACK -> R.drawable.ic_undo
    QuickChipId.EXPLAIN -> R.drawable.ic_help
    QuickChipId.PLAN -> R.drawable.ic_plan
    QuickChipId.STATUS -> R.drawable.ic_status
    QuickChipId.RETRY -> R.drawable.ic_refresh
}

internal fun ChatActivity.scrollToBottom() {
    // Any explicit jump to the latest hides the FAB right away instead of waiting for the
    // posted fullScroll to report back through the scroll listener.
    scrollToBottomPolicy.onJumpToLatest()
    syncScrollToBottomFab()
    scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
}

/**
 * FAB tap: one-tap return to the latest message — re-pins the stream-following viewport
 * ([AutoScrollPolicy]) so incoming tokens pull the reader along again, then scrolls down.
 */
internal fun ChatActivity.jumpToLatestFromFab() {
    autoScroll.pinToBottom()
    scrollToBottom()
}

/** Applies the pure [ScrollToBottomPolicy] decision to the FAB; safe before the view exists. */
internal fun ChatActivity.syncScrollToBottomFab() {
    scrollToBottomFab?.visibility = if (scrollToBottomPolicy.visible) View.VISIBLE else View.GONE
}

/**
 * Distance (px) between the bottom of the transcript content and the bottom of the visible
 * viewport; 0 while pinned at the latest message and before the views exist.
 */
internal fun ChatActivity.distanceFromBottomPx(): Int {
    if (!isScrollReady()) return 0
    val child = scroll.getChildAt(0) ?: return 0
    return (child.bottom - (scroll.height + scroll.scrollY)).coerceAtLeast(0)
}

/**
 * Рисует полосу мини-плеера по снимку remote-сессии (wave31). Одна точка отрисовки:
 * и локальные события плеера, и кадры [MusicSession] приходят сюда, поэтому вид не
 * зависит от того, кто первым прислал изменение.
 *
 * Кнопки:
 * - play/pause/next/prev — локально, если воспроизведение наше; иначе пульт
 *   [MusicSession.sendRemoteCommand] на активное устройство ноутбука;
 * - «Слушать здесь» — [MusicSession.requestTransferHere], ошибка в статусную строку;
 * - слайдер — [MusicSession.setVolume] с onLocal = полоса показывает локальный плеер.
 */
internal fun ChatActivity.updateMiniPlayerForSession(view: RemoteSessionView) {
    if (!isMiniPlayerBoxReady()) return
    renderMiniPlayer(
        view = view,
        localTrack = MarsMusicPlayer.currentTrack,
        localIsPlaying = MarsMusicPlayer.isPlaying,
    )
}

/** Совместимость: событие локального плеера несёт только трек/флаг — снимок берём у сессии. */
internal fun ChatActivity.updateMiniPlayer(track: MusicTrack?, isPlaying: Boolean) {
    if (!isMiniPlayerBoxReady()) return
    renderMiniPlayer(
        view = MusicSession.currentView(),
        localTrack = track,
        localIsPlaying = isPlaying,
    )
}

/**
 * Применяет чистый [MiniPlayerPresenter.resolveFor] к вьюхам полосы. Никаких решений о
 * текстах здесь нет — только раскладка уже посчитанного состояния.
 */
internal fun ChatActivity.renderMiniPlayer(
    view: RemoteSessionView,
    localTrack: MusicTrack?,
    localIsPlaying: Boolean,
) {
    val state = MiniPlayerPresenter.resolveFor(
        view = view,
        localTrack = localTrack,
        localIsPlaying = localIsPlaying,
        localVolumePercent = MiniPlayerPresenter.percentOf(MusicSession.localVolume.toDouble()),
    )
    miniPlayerState = state
    // Decide from the INTENDED visibility, not View.visibility: mid-hide the view is
    // still VISIBLE, so a track arriving inside that window would be dropped and the
    // hide would land GONE on a live track. Comparing intent lets the reveal cancel it.
    when (MiniPlayerPresenter.motionAction(miniPlayerVisible, state.visible)) {
        MiniPlayerAction.HIDE -> {
            miniPlayerVisible = false
            applyMiniPlayerMotion(MiniPlayerPresenter.hideMotion(isReducedMotion()), appearing = false)
            return
        }
        MiniPlayerAction.REVEAL -> {
            miniPlayerVisible = true
            bindMiniPlayerViews(state)
            // Only a fresh reveal restarts the fade; a status-only change must not.
            applyMiniPlayerMotion(MiniPlayerPresenter.showMotion(isReducedMotion()), appearing = true)
            return
        }
        MiniPlayerAction.NONE -> Unit
    }
    if (!state.visible) return
    bindMiniPlayerViews(state)
}

/** Раскладка посчитанного состояния на вьюхи полосы. */
internal fun ChatActivity.bindMiniPlayerViews(state: MiniPlayerUiState) {
    miniPlayerTitle.text = state.titleText
    miniPlayerPlayBtn.contentDescription = state.statusLabel
    miniPlayerPlayBtn.setImageDrawable(
        ContextCompat.getDrawable(this, if (state.showPauseIcon) R.drawable.ic_pause else R.drawable.ic_play)
    )
    // Обложка: грузим только при РЕАЛЬНОЙ смене URL (иначе каждый кадр стрима/прогресса
    // дёргал бы загрузчик). Нет обложки — видна иконка-заглушка, полоса не «прыгает».
    val url = state.artworkUrl
    if (miniPlayerCover.tag != url) {
        miniPlayerCover.tag = url
        if (url == null) {
            miniPlayerCover.visibility = View.GONE
            miniPlayerCover.setImageDrawable(null)
        } else {
            miniPlayerCover.visibility = View.VISIBLE
            ImageLoader.load(url, miniPlayerCover)
        }
    }
    miniPlayerCoverPlaceholder.visibility = if (state.artworkUrl == null) View.VISIBLE else View.GONE
    // Сердечко: состояние берётся из общего кэша избранного (уже посчитано политикой),
    // подпись — общая политика доступности. Без трека сердечко не показывается вовсе.
    miniPlayerHeartBtn.setImageResource(if (state.isFavorite) R.drawable.ic_favorite else R.drawable.ic_favorite_border)
    miniPlayerHeartBtn.imageTintList = android.content.res.ColorStateList.valueOf(
        if (state.isFavorite) MarsTheme.ACCENT else MarsTheme.TEXT_MUTED
    )
    miniPlayerHeartBtn.contentDescription = MusicA11yPolicy.heartAction(state.isFavorite)
    miniPlayerHeartBtn.visibility = if (state.trackId == null) View.GONE else View.VISIBLE
    // Вторая строка: «Играет на X»/«Пауза на X» и «Слушать здесь» — только для чужой сессии.
    miniPlayerRemote.text = state.remoteLabel
    miniPlayerRemote.visibility = if (state.remoteLabel.isEmpty()) View.GONE else View.VISIBLE
    miniPlayerListenBtn.visibility = if (state.showListenHere) View.VISIBLE else View.GONE
    // Программная установка прогресса не должна отправить команду: флаг fromUser отсекает это.
    // Пока палец на слайдере (drag), внешние кадры не дёргают ручку.
    if (!miniPlayerVolume.isPressed && miniPlayerVolume.progress != state.volumePercent) {
        miniPlayerVolume.progress = state.volumePercent
    }
}

/** Пульт полосы: локальное действие или remote-команда активному устройству. */
internal fun ChatActivity.miniPlayerTogglePlay() {
    val state = miniPlayerState
    if (state.isRemote) {
        MusicSession.sendRemoteCommand(if (state.showPauseIcon) "pause" else "play")
        return
    }
    MarsMusicPlayer.togglePlay()
}

internal fun ChatActivity.miniPlayerPrevious() {
    if (miniPlayerState.isRemote) MusicSession.sendRemoteCommand("prev") else MarsMusicPlayer.previous()
}

internal fun ChatActivity.miniPlayerNext() {
    if (miniPlayerState.isRemote) MusicSession.sendRemoteCommand("next") else MarsMusicPlayer.next()
}

/** «Слушать здесь»: ответ придёт как RECEIVE_TRANSFER и запустит звук на этом телефоне. */
internal fun ChatActivity.miniPlayerListenHere() {
    MusicSession.requestTransferHere { message ->
        runOnUiThread { if (isStatusViewReady()) statusView.text = message }
    }
}

/** Слайдер полосы: локальная громкость телефона или громкость активного устройства. */
internal fun ChatActivity.miniPlayerVolumeChanged(percent: Int) {
    val target = MiniPlayerPresenter.volumeOf(percent)
    // При чужой сессии слайдер — пульт; при локальном воспроизведении — плеер телефона.
    MusicSession.setVolume(target, onLocal = !miniPlayerState.isRemote)
}

/** Reads Settings.Global.ANIMATOR_DURATION_SCALE — the same source MusicActivity uses. */
internal fun ChatActivity.isReducedMotion(): Boolean = MotionPolicy.isReducedMotion(
    Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
)

/**
 * Calm fade+slide of the mini-player strip (alpha + translationY only, no scale).
 * Under reduced motion [MiniPlayerMotion.instant] applies the final state without
 * starting any animator.
 */
internal fun ChatActivity.applyMiniPlayerMotion(motion: MiniPlayerMotion, appearing: Boolean) {
    miniPlayerBox.animate().cancel()
    val density = resources.displayMetrics.density
    if (motion.instant) {
        miniPlayerBox.alpha = motion.alphaTo
        miniPlayerBox.translationY = motion.translationToDp * density
        miniPlayerBox.visibility = if (appearing) View.VISIBLE else View.GONE
        return
    }
    miniPlayerBox.visibility = View.VISIBLE
    miniPlayerBox.alpha = motion.alphaFrom
    miniPlayerBox.translationY = motion.translationFromDp * density
    miniPlayerBox.animate()
        .alpha(motion.alphaTo)
        .translationY(motion.translationToDp * density)
        .setDuration(motion.durationMs.toLong())
        .setInterpolator(DecelerateInterpolator())
        .withEndAction { if (!appearing) miniPlayerBox.visibility = View.GONE }
        .start()
}
