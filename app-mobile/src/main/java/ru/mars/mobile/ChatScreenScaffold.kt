package ru.mars.mobile

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * Сборка каркаса экрана чата: шапка (меню, логотип, новый диалог), баннер сети,
 * мини-плеер, статусная строка, панель поиска по диалогу, чипы вложений, транскрипт
 * с FAB «к последнему», быстрые подсказки, smart-чипы, todo-виджет, live-run плашка
 * и композер (цитата, поле ввода, чипы сессии, кнопки действий).
 *
 * Вынесено из ChatActivity.buildChatContent() дословно (чистый рефакторинг): тот же
 * порядок вставки, те же LayoutParams, те же тексты и обработчики, поэтому вид и
 * поведение экрана не меняются. Каркас НЕ держит Activity: всё, что раньше читалось
 * или дёргалось напрямую (состояние чипов, шторка разделов, поиск, отправка, озвучка),
 * приходит через узкий [Host]. Готовые view уезжают наружу в [Scaffold]: на них
 * по-прежнему смотрят update*-методы Activity и рендер транскрипта.
 *
 * Контракты, которые нельзя терять при правках:
 * - поля-идентификаторы (`messages`, `networkBanner`, `statusView`, чипы, FAB) остаются
 *   доступными из Activity — она раскладывает их из [Scaffold] по своим полям;
 * - `networkBanner`, `statusView`, `searchCounter` — polite live-регионы;
 * - статусная строка, счётчик поиска и подпись кнопки отправки обновляются в Activity.
 */
object ChatScreenScaffold {

    /**
     * Узкий хост каркаса: подписи чипов, действия пользователя и переходы вместо самого
     * Activity. Держится намеренно маленьким — новый доступ к Activity должен быть осознанным.
     */
    interface Host {
        /** Тап по кнопке разделов: шторка открывается/закрывается (решает Activity). */
        fun onMenuClick()

        /** Новый диалог: сброс текущей сессии. */
        fun onNewChat()

        /** Тап по мини-плееру: переход в экран музыки. */
        fun openMusic()

        /**
         * Play/pause полосы: локально — плеер телефона, при чужой remote-сессии — пульт
         * на активное устройство (решение принимает Activity по снимку [MiniPlayerUiState]).
         */
        fun onMiniPlayerTogglePlay()

        /** Предыдущий трек: локально или пультом на чужое устройство. */
        fun onMiniPlayerPrevious()

        /** Следующий трек: локально или пультом на чужое устройство. */
        fun onMiniPlayerNext()

        /** «Слушать здесь»: попросить активное устройство отдать воспроизведение. */
        fun onMiniPlayerListenHere()

        /** Громкость 0..100 со слайдера полосы: локальная или активного устройства. */
        fun onMiniPlayerVolume(percent: Int)

        /** Лайк текущего трека полосы: локальный трек или трек активного устройства. */
        fun onMiniPlayerToggleFavorite()

        /** Панель поиска: шаг по совпадениям вперёд/назад. */
        fun navigateTranscriptSearch(forward: Boolean)

        /** Изменился запрос поиска: пересчёт совпадений с начала. */
        fun refreshTranscriptSearch(resetPosition: Boolean, scrollToMatch: Boolean)

        /** Закрытие панели поиска и снятие подсветки. */
        fun closeTranscriptSearch()

        /** Прокрутка транскрипта: питает auto-scroll и видимость FAB. */
        fun onTranscriptScrolled()

        /** Тап по FAB «к последнему сообщению». */
        fun onJumpToLatest()

        /** Быстрая подсказка: подставить текст и отправить. */
        fun quickSend(text: String)

        /** Завершить сессию (быстрая подсказка «Финиш»). */
        fun finishSession()

        /** Заголовок todo-виджета: свернуть/развернуть список задач. */
        fun toggleTodoWidget()

        /** Карточка очереди: ручной повтор недоставленного сообщения. */
        fun retryQueuedMessage(messageId: String)

        /** Карточка очереди: удаление недоставленного сообщения (с подтверждением). */
        fun discardQueuedMessage(messageId: String)

        /** Карточка очереди: удалить все недоставленные сообщения. */
        fun discardAllQueuedMessages()

        /** Карточка цели: скрыть её локально (цель на сервере не меняется). */
        fun dismissGoalCard()

        /** Ввод в композере: серверный черновик (программная вставка не пишется). */
        fun onComposerTextChanged(text: String)

        /** Отправка из композера (кнопка/IME). */
        fun sendMessage()

        /** Снять активную цитату в композере. */
        fun clearQuote()

        /** Подпись чипа модели: локальный пикер, пока сервер не прислал модель хода. */
        fun modelChipLabel(): String

        /** Подпись чипа режима активности. */
        fun activityModeChipLabel(): String

        /** Подпись чипа рабочего пространства. */
        fun workspaceChipLabel(): String

        /** Подпись и описание чипа набора инструментов (решает [SessionToolsetsPresenter]). */
        fun toolsetsChipLabel(): String

        fun toolsetsChipDescription(): String

        fun chooseModel()

        fun chooseReasoningEffort()

        fun chooseActivityMode()

        fun chooseWorkspace()

        fun showContextUsageDetails()

        fun showSessionUsageDetails()

        fun showQuotaDetails()

        fun showToolsetsDialog()

        /** Открыть панель поиска по диалогу. */
        fun openTranscriptSearch()

        /** Пикер вложения. */
        fun chooseAttachment()

        /** Голосовой ввод. */
        fun startVoiceInput()

        /**
         * Переключить hands-free диалог (микрофон не закрывается между репликами);
         * возвращает новое состояние. Привязка — долгое нажатие на микрофон.
         */
        fun toggleHandsFree(): Boolean

        /** Озвучить последний ответ. */
        fun speakLastMessage()

        /** Переключить автоозвучивание ответов; возвращает новое состояние. */
        fun toggleAutoSpeak(): Boolean

        /** Идёт ли ход (кнопка отправки превращается в «Остановить»). */
        fun isTyping(): Boolean

        /** Прервать текущий стрим. */
        fun cancelStream()
    }

    /** Мини-плеер: полоса, заголовок трека, обложка, сердечко, кнопка play/pause, remote-строка, «Слушать здесь», громкость. */
    class MiniPlayerViews(
        val box: LinearLayout,
        val title: TextView,
        val playBtn: ImageButton,
        val remoteLabel: TextView,
        val listenBtn: TextView,
        val volume: SeekBar,
        /** Обложка трека 40dp (null-URL — видна иконка-заглушка под ней). */
        val cover: ImageView,
        /** Иконка-заглушка под обложкой (нота), видна пока обложки нет. */
        val coverPlaceholder: ImageView,
        /** Сердечко лайка трека полосы. */
        val heartBtn: ImageButton,
    )

    /** Панель поиска по диалогу: плашка, поле и счётчик «N из M». */
    class SearchViews(val plate: LinearLayout, val input: EditText, val counter: TextView)

    /** Транскрипт: скролл, контейнер сообщений и FAB «к последнему». */
    class TranscriptViews(val scroll: ScrollView, val messages: LinearLayout, val fab: ImageButton)

    /** Todo-виджет сессии: плашка, заголовок-аккордеон, шеврон и контейнер строк. */
    class TodoViews(
        val plate: LinearLayout,
        val header: LinearLayout,
        val title: TextView,
        val chevron: ImageView,
        val container: LinearLayout,
    )

    /** Live-run плашка: полоса, метка и деталь хода. */
    class LiveRunViews(val plate: LinearLayout, val label: TextView, val detail: TextView)

    /** Карточка неотправленных: плашка, заголовок, контейнер строк и «Удалить все». */
    class QueueViews(
        val plate: LinearLayout,
        val title: TextView,
        val rows: LinearLayout,
        val discardAll: Button,
    )

    /** Карточка статуса цели: плашка, точка состояния, заголовок, деталь и «Скрыть». */
    class GoalViews(
        val plate: LinearLayout,
        val dot: View,
        val title: TextView,
        val detail: TextView,
        val dismiss: ImageButton,
    )

    /** Композер: цитата, поле ввода, чипы сессии и кнопки действий. */
    class ComposerViews(
        val quoteView: LinearLayout,
        val quoteTitle: TextView,
        val quoteExcerpt: TextView,
        val input: EditText,
        val modelBtn: Button,
        val reasoningBtn: Button,
        val workspaceBtn: Button,
        /** Кольцо заполнения контекста: вход в окно контекста в кнопке-капсуле внизу. */
        val contextRing: ContextRingView,
        /**
         * Легаси-полоса контекста под шапкой: GONE и нулевая высота (пункт 5 владельца).
         * Поле сохранено ради проводки Activity; на экране полосы больше нет.
         */
        val contextRow: LinearLayout,
        /** Подпись «25% · 50.0k/200.0k · сжатие при 160.0k · 80%» в капсуле (текст — из политики). */
        val contextCaption: TextView,
        val usageIndicator: TextView,
        val toolsetsChip: Button,
        val quotaChip: TextView,
        val voiceBtn: ImageButton,
        val volumeBtn: ImageButton,
        val sendButton: ImageButton,
    )

    /** Результат сборки: корень каркаса и все view, которые Activity держит полями. */
    class Scaffold(
        val root: View,
        val networkBanner: TextView,
        val sessionTitle: TextView,
        /** Видимый чип режима чата в шапке (вход в диалог «Режим чата»). */
        val activityModeChip: TextView,
        val miniPlayer: MiniPlayerViews,
        val statusView: TextView,
        val search: SearchViews,
        val attachmentChips: LinearLayout,
        val transcript: TranscriptViews,
        val quickChipsScroll: HorizontalScrollView,
        val smartChipsRow: HorizontalScrollView,
        val todo: TodoViews,
        val liveRun: LiveRunViews,
        val queue: QueueViews,
        val goal: GoalViews,
        val composer: ComposerViews,
    )

    /**
     * Сборка каркаса. Тело перенесено из buildChatContent() дословно; отличия только в
     * источнике зависимостей: `this` Activity стал [context], а действия и подписи —
     * вызовами [Host].
     */
    fun build(context: Context, host: Host): Scaffold {
        fun dp(value: Int) = MarsTheme.dp(context, value)

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            // Прозрачный корень: вуаль экрана держит FrameLayout (ChatShellSection).
            // Вторая копия здесь удваивала альфу (0.42 → 0.66) и гасила кадр планеты
            // до состояния «чёрный экран»; стеклянные карточки просвечивали пустотой.
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            setPadding(dp(MarsTheme.GUTTER_DP), dp(MarsTheme.SPACE_SM_DP), dp(MarsTheme.GUTTER_DP), dp(MarsTheme.SPACE_SM_DP))
        }

        // Системные insets применяются РОВНО ОДИН раз и только здесь: нижний safe-area
        // принадлежит корню (правило проекта). Ни скролл транскрипта, ни композер своего
        // нижнего отступа от insets не берут — второй слушатель затирал бы этот.
        // Поля выставлены в теле apply ВЫШЕ слушателя (грабля волны 33): иначе до
        // первого кадра окно липло бы к краям.
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(
                dp(MarsTheme.GUTTER_DP),
                systemBars.top + dp(MarsTheme.SPACE_SM_DP),
                dp(MarsTheme.GUTTER_DP),
                systemBars.bottom + dp(MarsTheme.SPACE_SM_DP),
            )
            insets
        }
        ViewCompat.requestApplyInsets(root)

        // Шапка
        // Панель поиска собирается НИЖЕ шапки, а лупа в шапке уже должна знать её
        // состояние (тап toggle-ит панель). Держим ссылку в локальной переменной:
        // к моменту тапа она уже проставлена, а nullable делает это явным.
        var searchPlateRef: LinearLayout? = null
        val header = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(2), 0, dp(MarsTheme.SPACE_SM_DP)) // оптическая компенсация
        }

        val menuBtn = MarsTheme.circleIconButton(
            context,
            R.drawable.ic_menu,
            "На главный экран",
            bg = MarsTheme.SURFACE,
            iconTint = MarsTheme.TEXT,
            sizeDp = 40
        ).apply {
            // Волна 28: шторки нет — кнопка меню зовёт хаб (onMenuClick в Activity).
            setOnClickListener { host.onMenuClick() }
        }
        header.addView(menuBtn, LinearLayout.LayoutParams(dp(40), dp(40)))

        val titleBox = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(MarsTheme.SPACE_MD_DP), 0, dp(MarsTheme.SPACE_SM_DP), 0)
        }
        val logoDot = ImageView(context).apply {
            setImageDrawable(ContextCompat.getDrawable(context, R.drawable.mars_planet))
        }
        titleBox.addView(logoDot, LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginEnd = dp(MarsTheme.SPACE_SM_DP) })
        titleBox.addView(TextView(context).apply {
            text = "МАРС"
            textSize = MarsTheme.TEXT_TITLE_SP
            setTextColor(MarsTheme.TEXT_STRONG)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            letterSpacing = 0.08f
        })
        val headerStatusDot = MarsTheme.glowingStatusDot(context, MarsTheme.STATUS_ONLINE)
        titleBox.addView(headerStatusDot, LinearLayout.LayoutParams(dp(8), dp(8)).apply { marginStart = dp(MarsTheme.SPACE_SM_DP) })

        // Живой заголовок диалога (SSE-кадр `title`): одна строка справа от марки,
        // 11sp TEXT_MUTED. Шапка не растёт и не спорит с «МАРС» — при пустом
        // заголовке строки просто нет.
        val sessionTitle = TextView(context).apply {
            textSize = MarsTheme.TEXT_CAPTION_SP
            setTextColor(MarsTheme.TEXT_MUTED)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            gravity = Gravity.END
            visibility = View.GONE
        }
        titleBox.addView(sessionTitle, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(MarsTheme.SPACE_MD_DP) })
        header.addView(titleBox, LinearLayout.LayoutParams(0, -2, 1f))

        val newChatBtn = MarsTheme.circleIconButton(
            context,
            R.drawable.ic_edit,
            "Новый диалог",
            bg = MarsTheme.SURFACE,
            iconTint = MarsTheme.TEXT,
            sizeDp = 40
        ).apply {
            setOnClickListener { host.onNewChat() }
        }
        header.addView(newChatBtn, LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(MarsTheme.SPACE_SM_DP) })

        // Вход в поиск по текущему диалогу — компактная лупа в шапке (жалоба 3 владельца:
        // «сделать просто лупу сверху вместо непонятной кнопки со стрелкой»). По тапу
        // раскрывается существующая панель searchPlate над транскриптом, повторный тап —
        // закрывает её (closeTranscriptSearch снимает подсветку и счётчик); механика
        // (счётчик «N из M», вверх/вниз, фокус и клавиатура) не меняется.
        // Описание отлично от описания поля («Поиск по диалогу»): два одинаковых
        // contentDescription сделали бы Espresso-матчер неоднозначным.
        val searchHeaderBtn = MarsTheme.circleIconButton(
            context,
            R.drawable.ic_search,
            "Искать в диалоге",
            bg = MarsTheme.SURFACE,
            iconTint = MarsTheme.TEXT,
            sizeDp = 40
        ).apply {
            setOnClickListener {
                // Панель создаётся ниже: смотрим её состояние на момент тапа, а не сборки.
                if (searchPlateRef?.visibility == View.VISIBLE) host.closeTranscriptSearch()
                else host.openTranscriptSearch()
            }
        }
        header.addView(searchHeaderBtn, LinearLayout.LayoutParams(dp(40), dp(40)))

        // Режим чата — видимый чип в шапке (волна 40-C). Раньше переключатель жил в
        // скрытой полосе legacy-контролов: режимы «Всё/Окно/Тишина» реально различались
        // по поведению, но с экрана их было не сменить. Тап открывает диалог с описанием
        // каждого режима, а подпись чипа показывает текущий.
        val activityModeChip = ChatModeDialog.chip(context, host.activityModeChipLabel()) {
            host.chooseActivityMode()
        }
        header.addView(
            activityModeChip,
            LinearLayout.LayoutParams(-2, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(MarsTheme.SPACE_XS_DP)
                marginEnd = dp(MarsTheme.SPACE_XS_DP)
            },
        )

        root.addView(header)

        // Кольцо контекста — вход в окно контекста и живёт в кнопке-капсуле ВНИЗУ
        // композера (панель composerBottomBar). Создаётся здесь, чтобы подпись и кольцо
        // собирались в одном месте, а добавляется в капсулу ниже. Кольцо видно ВСЕГДА
        // (без замера — нейтральный 0%), иначе вместе с ним пропадал бы и вход в окно.
        val contextRing = ContextRingView(context).apply {
            setOnClickListener { host.showContextUsageDetails() }
        }
        // Подпись контекста — краткая метка рядом с кольцом в той же капсуле:
        // «25% · 50.0k/200.0k · сжатие при 160.0k · 80%» (текст решает ContextBudgetPolicy).
        // Потолок ширины — не литерал, а бюджет от реальной ширины экрана
        // ([ComposerBottomBarPolicy]): подпись сжимается, ряд кнопок никогда не выезжает
        // за правый край (владелец: «кнопки отправки и контекста вылезают за рамки»).
        val captionBudgetDp = ComposerBottomBarPolicy.captionBudgetDp(
            screenWidthDp = context.resources.configuration.screenWidthDp,
            screenGutterDp = MarsTheme.GUTTER_DP * 2 + MarsTheme.SPACE_LG_DP * 2,
            composerPaddingDp = 0,
        )
        val contextCaption = TextView(context).apply {
            textSize = MarsTheme.TEXT_CAPTION_SP
            setTextColor(MarsTheme.TEXT_MUTED_ON_GLASS)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            includeFontPadding = false
            gravity = Gravity.CENTER_VERTICAL
            maxWidth = dp(captionBudgetDp)
            setOnClickListener { host.showContextUsageDetails() }
        }
        // Полоса контекста ПОД ШАПКОЙ больше не показывается (пункт 5 владельца):
        // переменная остаётся ради совместимости проводки Activity, но на экране её нет —
        // GONE и нулевая высота. Всё, что она показывала, переехало в окно контекста внизу.
        val contextRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(MarsTheme.SPACE_MD_DP), dp(3), dp(MarsTheme.SPACE_MD_DP), dp(3)) // оптическая компенсация
            background = MarsTheme.glassSurface(context, radiusDp = MarsTheme.RADIUS_CARD_DP)
            visibility = View.GONE
            setOnClickListener { host.showContextUsageDetails() }
        }

        // Баннер сетевого статуса: видимость/текст/тон решает чистая NetworkBannerPolicy,
        // хост лишь мапит тон на токены MarsTheme (полоса под хедером, над мини-плеером).
        val networkBanner = TextView(context).apply {
            textSize = MarsTheme.TEXT_LABEL_SP
            setTextColor(MarsTheme.TEXT)
            setPadding(dp(MarsTheme.SPACE_MD_DP), dp(7), dp(MarsTheme.SPACE_MD_DP), dp(7)) // оптическая компенсация
            visibility = View.GONE
            // Доступность: смену сетевого статуса TalkBack озвучивает сам (polite).
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        root.addView(networkBanner, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(MarsTheme.SPACE_SM_DP) })

        // Скрытая полоса контекста: остаётся в дереве (поля Activity живы), но высота 0
        // и GONE — под шапкой её больше нет.
        root.addView(contextRow, LinearLayout.LayoutParams(-1, 0))

        // Полоса мини-плеера (wave31): две строки — верхняя с треком/пультом, нижняя с
        // громкостью. Полоса узкая, поэтому слайдер не отнимает место у названия.
        val miniPlayerBox = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(MarsTheme.SPACE_MD_DP), dp(MarsTheme.SPACE_SM_DP), dp(MarsTheme.SPACE_SM_DP), dp(MarsTheme.SPACE_SM_DP))
            background = MarsTheme.card(context, MarsTheme.SURFACE_CARD, radiusDp = MarsTheme.RADIUS_CARD_DP, strokeColor = MarsTheme.BORDER)
            visibility = View.GONE
            setOnClickListener { host.openMusic() }
        }
        val miniPlayerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        miniPlayerBox.addView(miniPlayerRow, LinearLayout.LayoutParams(-1, -2))

        // Обложка 40dp со скруглением — по образцу MusicMiniBarView: главный визуальный
        // якорь полосы. Пока картинки нет, на её месте — иконка ноты (заглушка), чтобы
        // полоса не «прыгала» при появлении кадра обложки.
        val miniCoverWrap = FrameLayout(context).apply {
            clipToOutline = true
            background = MarsTheme.card(context, MarsTheme.SURFACE_SUBTLE, radiusDp = MarsTheme.RADIUS_CHIP_DP, strokeColor = MarsTheme.BORDER_SUBTLE)
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
        }
        val miniCoverPlaceholder = ImageView(context).apply {
            setImageDrawable(ContextCompat.getDrawable(context, R.drawable.ic_music))
            imageTintList = ColorStateList.valueOf(MarsTheme.ACCENT)
            scaleType = ImageView.ScaleType.CENTER
        }
        miniCoverWrap.addView(miniCoverPlaceholder, FrameLayout.LayoutParams(-1, -1))
        val miniCover = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            visibility = View.GONE
        }
        miniCoverWrap.addView(miniCover, FrameLayout.LayoutParams(-1, -1))
        miniPlayerRow.addView(miniCoverWrap, LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(MarsTheme.SPACE_SM_DP) })

        // Колонка названия: трек и (при чужом воспроизведении) строка «Играет на X».
        val miniTitleColumn = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val miniPlayerTitle = TextView(context).apply {
            textSize = MarsTheme.TEXT_LABEL_SP
            setTextColor(MarsTheme.TEXT_STRONG)
            isSingleLine = true
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        miniTitleColumn.addView(miniPlayerTitle, LinearLayout.LayoutParams(-1, -2))

        val miniPlayerRemote = TextView(context).apply {
            textSize = MarsTheme.TEXT_CAPTION_SP
            setTextColor(MarsTheme.ACCENT_TEXT)
            isSingleLine = true
            ellipsize = android.text.TextUtils.TruncateAt.END
            visibility = View.GONE
        }
        miniTitleColumn.addView(miniPlayerRemote, LinearLayout.LayoutParams(-1, -2))
        miniPlayerRow.addView(miniTitleColumn, LinearLayout.LayoutParams(0, -2, 1f))

        val miniPrevBtn = MarsTheme.circleIconButton(
            context,
            R.drawable.ic_skip_prev,
            "Предыдущий",
            bg = MarsTheme.SURFACE_SUBTLE,
            iconTint = MarsTheme.TEXT_MUTED,
            sizeDp = 34
        ).apply {
            // Локально — очередь телефона, при чужой сессии — пульт (решает Activity).
            setOnClickListener { host.onMiniPlayerPrevious() }
        }
        miniPlayerRow.addView(miniPrevBtn, LinearLayout.LayoutParams(dp(34), dp(34)))

        val miniPlayerPlayBtn = MarsTheme.circleIconButton(
            context,
            R.drawable.ic_play,
            "Воспроизведение",
            bg = MarsTheme.SURFACE_SUBTLE,
            iconTint = MarsTheme.TEXT_STRONG,
            sizeDp = 34
        ).apply {
            setOnClickListener { host.onMiniPlayerTogglePlay() }
        }
        miniPlayerRow.addView(miniPlayerPlayBtn, LinearLayout.LayoutParams(dp(34), dp(34)).apply { marginStart = dp(MarsTheme.SPACE_SM_DP) })

        val miniNextBtn = MarsTheme.circleIconButton(
            context,
            R.drawable.ic_skip_next,
            "Следующий",
            bg = MarsTheme.SURFACE_SUBTLE,
            iconTint = MarsTheme.TEXT_MUTED,
            sizeDp = 34
        ).apply {
            setOnClickListener { host.onMiniPlayerNext() }
        }
        miniPlayerRow.addView(miniNextBtn, LinearLayout.LayoutParams(dp(34), dp(34)).apply { marginStart = dp(MarsTheme.SPACE_SM_DP) })

        // Сердечко лайка прямо из полосы чата — тот же общий кэш избранного
        // (MusicSession.toggleFavorite), что у полосы списка диалогов и раскрытого плеера.
        // Хост решает, какой трек лайкать (локальный или remote), поэтому в каркасе
        // только колбэк с текущим треком полосы.
        val miniHeartBtn = MarsTheme.circleIconButton(
            context,
            R.drawable.ic_favorite_border,
            MusicA11yPolicy.heartAction(false),
            bg = Color.TRANSPARENT,
            iconTint = MarsTheme.TEXT_MUTED,
            sizeDp = 34,
            strokeColor = 0
        ).apply {
            setOnClickListener { host.onMiniPlayerToggleFavorite() }
        }
        miniPlayerRow.addView(miniHeartBtn, LinearLayout.LayoutParams(dp(34), dp(34)).apply { marginStart = dp(MarsTheme.SPACE_SM_DP) })

        // Вторая строка: «Слушать здесь» (только при чужой сессии) и громкость.
        val miniVolumeRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val miniListenBtn = TextView(context).apply {
            text = "Слушать здесь"
            textSize = MarsTheme.TEXT_CAPTION_SP
            setTextColor(MarsTheme.ACCENT_TEXT)
            gravity = Gravity.CENTER
            setPadding(dp(MarsTheme.SPACE_MD_DP), dp(3), dp(MarsTheme.SPACE_MD_DP), dp(3)) // оптическая компенсация
            background = MarsTheme.button(context, MarsTheme.ACCENT_BG, 8, MarsTheme.ACCENT)
            isClickable = true
            isFocusable = true
            contentDescription = "Слушать здесь: перенести воспроизведение на это устройство"
            visibility = View.GONE
            setOnClickListener { host.onMiniPlayerListenHere() }
        }
        miniVolumeRow.addView(miniListenBtn, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(MarsTheme.SPACE_SM_DP) })

        val miniVolumeIcon = ImageView(context).apply {
            setImageDrawable(ContextCompat.getDrawable(context, R.drawable.ic_volume))
            imageTintList = ColorStateList.valueOf(MarsTheme.TEXT_MUTED)
        }
        miniVolumeRow.addView(miniVolumeIcon, LinearLayout.LayoutParams(dp(16), dp(16)))

        val miniPlayerVolume = SeekBar(context).apply {
            max = 100
            progress = 100
            contentDescription = "Громкость"
            progressTintList = ColorStateList.valueOf(MarsTheme.ACCENT)
            thumbTintList = ColorStateList.valueOf(MarsTheme.ACCENT)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, value: Int, fromUser: Boolean) {
                    // Программная установка прогресса (обновление из сессии) не командует никому.
                    if (fromUser) host.onMiniPlayerVolume(value)
                }
                override fun onStartTrackingTouch(bar: SeekBar?) {}
                override fun onStopTrackingTouch(bar: SeekBar?) {}
            })
        }
        miniVolumeRow.addView(
            miniPlayerVolume,
            LinearLayout.LayoutParams(0, dp(28), 1f).apply { marginStart = dp(MarsTheme.SPACE_SM_DP) },
        )
        miniPlayerBox.addView(miniVolumeRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2) }) // оптическая компенсация

        root.addView(miniPlayerBox, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(MarsTheme.SPACE_XS_DP) })

        // Статусная строка
        val statusView = TextView(context).apply {
            textSize = MarsTheme.TEXT_LABEL_SP
            setTextColor(MarsTheme.TEXT_MUTED)
            setPadding(dp(MarsTheme.SPACE_XS_DP), dp(MarsTheme.SPACE_XS_DP), 0, dp(MarsTheme.SPACE_XS_DP))
            // Доступность: статусная строка озвучивается при смене текста (polite).
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        root.addView(statusView)

        // Панель поиска по диалогу: поле, счётчик «N из M», кольцевая навигация и закрытие.
        // Решение о совпадениях/подписи — чистая MessageSearchPolicy (JVM-тесты);
        // состояние и подсветка — в TranscriptSearchHighlightController.
        val searchPlate = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            setPadding(dp(MarsTheme.SPACE_MD_DP), dp(MarsTheme.SPACE_XS_DP), dp(MarsTheme.SPACE_SM_DP), dp(MarsTheme.SPACE_XS_DP))
            background = MarsTheme.card(context, MarsTheme.SURFACE_CARD, radiusDp = MarsTheme.RADIUS_CARD_DP, strokeColor = MarsTheme.BORDER)
        }
        val searchPlateIcon = ImageView(context).apply {
            setImageDrawable(ContextCompat.getDrawable(context, R.drawable.ic_search))
            imageTintList = ColorStateList.valueOf(MarsTheme.TEXT_MUTED)
        }
        searchPlate.addView(searchPlateIcon, LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(MarsTheme.SPACE_SM_DP) })
        val searchInput = EditText(context).apply {
            hint = "Искать в диалоге…"
            setTextColor(MarsTheme.TEXT_STRONG)
            setHintTextColor(MarsTheme.TEXT_MUTED)
            textSize = MarsTheme.TEXT_BODY_SP
            isSingleLine = true
            background = null
            contentDescription = "Поиск по диалогу"
            imeOptions = 3 // IME_ACTION_SEARCH: кнопка «Найти» листает совпадения вперёд.
            setOnEditorActionListener { _, _, _ -> host.navigateTranscriptSearch(forward = true); true }
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    host.refreshTranscriptSearch(resetPosition = true, scrollToMatch = true)
                }
                override fun afterTextChanged(s: android.text.Editable?) {}
            })
        }
        searchPlate.addView(searchInput, LinearLayout.LayoutParams(0, -2, 1f))
        val searchCounter = TextView(context).apply {
            textSize = MarsTheme.TEXT_CAPTION_SP
            setTextColor(MarsTheme.TEXT_MUTED)
            isSingleLine = true
            setPadding(dp(MarsTheme.SPACE_SM_DP), 0, dp(MarsTheme.SPACE_SM_DP), 0)
            // Доступность: счётчик «N из M» озвучивается при навигации по совпадениям.
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        searchPlate.addView(searchCounter, LinearLayout.LayoutParams(-2, -2))
        val searchPrevBtn = MarsTheme.circleIconButton(
            context,
            R.drawable.ic_chevron_up,
            "Предыдущее совпадение",
            bg = Color.TRANSPARENT,
            iconTint = MarsTheme.TEXT_MUTED,
            sizeDp = 34,
            strokeColor = 0
        ).apply { setOnClickListener { host.navigateTranscriptSearch(forward = false) } }
        searchPlate.addView(searchPrevBtn, LinearLayout.LayoutParams(dp(34), dp(34)))
        val searchNextBtn = MarsTheme.circleIconButton(
            context,
            R.drawable.ic_chevron_down,
            "Следующее совпадение",
            bg = Color.TRANSPARENT,
            iconTint = MarsTheme.TEXT_MUTED,
            sizeDp = 34,
            strokeColor = 0
        ).apply { setOnClickListener { host.navigateTranscriptSearch(forward = true) } }
        searchPlate.addView(searchNextBtn, LinearLayout.LayoutParams(dp(34), dp(34)))
        val searchCloseBtn = MarsTheme.circleIconButton(
            context,
            R.drawable.ic_close,
            "Закрыть поиск",
            bg = Color.TRANSPARENT,
            iconTint = MarsTheme.TEXT_MUTED,
            sizeDp = 34,
            strokeColor = 0
        ).apply { setOnClickListener { host.closeTranscriptSearch() } }
        searchPlate.addView(searchCloseBtn, LinearLayout.LayoutParams(dp(34), dp(34)))
        root.addView(searchPlate, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(MarsTheme.SPACE_XS_DP) })
        // Ссылка для лупы в шапке: тап открывает/закрывает ту же панель.
        searchPlateRef = searchPlate

        // Чипы вложений
        val attachmentChips = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            visibility = View.GONE
        }
        root.addView(attachmentChips)

        // Скролл транскрипта.
        // Вертикальные поля — ступени шкалы, а НЕ 4/8: с прежними значениями первая карточка
        // упиралась в шапку, а последняя — в строку чипов, и история читалась «обрубленной
        // сверху и снизу» (жалоба 2 владельца). 12 сверху даёт воздух под статус-строкой,
        // 12 снизу — воздух над чипами/композером. Системные insets здесь НЕ учитываются:
        // нижний safe-area уже забрал корень (единственный владелец, правило проекта).
        val scroll = ScrollView(context).apply {
            isFillViewport = true
            clipToPadding = false
            setPadding(0, dp(MarsTheme.SPACE_MD_DP), 0, dp(MarsTheme.SPACE_MD_DP))
        }
        // Feed live scroll positions into the policies so scrolling back down re-pins the
        // viewport and hides the scroll-to-bottom FAB.
        scroll.setOnScrollChangeListener { _, _, _, _, _ -> host.onTranscriptScrolled() }
        val messages = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(messages, ViewGroup.LayoutParams(-1, -2))
        // Transcript frame: overlays the scroll-to-bottom FAB on the transcript's bottom-right,
        // right above the chips rows and the composer, so it never covers the input bar.
        val transcriptFrame = FrameLayout(context)
        transcriptFrame.addView(scroll, ViewGroup.LayoutParams(-1, -1))
        val scrollToBottomFab = MarsTheme.circleIconButton(
            context,
            R.drawable.ic_chevron_down,
            "К последнему сообщению",
            bg = MarsTheme.SURFACE,
            iconTint = MarsTheme.TEXT,
            sizeDp = 40,
            strokeColor = MarsTheme.BORDER
        ).apply {
            visibility = View.GONE
            setOnClickListener { host.onJumpToLatest() }
        }
        transcriptFrame.addView(
            scrollToBottomFab,
            FrameLayout.LayoutParams(dp(40), dp(40), Gravity.BOTTOM or Gravity.END).apply {
                marginEnd = dp(MarsTheme.SPACE_MD_DP)
                bottomMargin = dp(MarsTheme.SPACE_MD_DP)
            }
        )
        root.addView(transcriptFrame, LinearLayout.LayoutParams(-1, 0, 1f))

        // Быстрые подсказки / чипы. Полоса скрыта: над полем ввода остаётся ОДНА строка
        // (smartChipsRow) с тремя баблами WebUI — иначе получалась свалка из двух рядов.
        // Контейнер и обработчики сохранены: это часть каркаса (Scaffold.quickChipsScroll).
        val quickChipsScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            setPadding(0, dp(MarsTheme.SPACE_SM_DP), 0, dp(MarsTheme.SPACE_SM_DP))
            visibility = View.GONE
        }
        val quickBox = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val quickPrompts = listOf(
            "Погода в Ставрополе" to { host.quickSend("Какая сейчас погода и прогноз на день в Ставрополе?") },
            "Статус хоста" to { host.quickSend("Марс, проверь аптайм, диск и состояние сервисов") },
            "Новый чат" to { host.onNewChat() },
            "Финиш" to { host.finishSession() }
        )
        quickPrompts.forEach { (title, action) ->
            quickBox.addView(Button(context).apply {
                text = title
                textSize = MarsTheme.TEXT_LABEL_SP
                setTextColor(MarsTheme.TEXT)
                background = MarsTheme.pill(context, MarsTheme.GLASS_CHIP, strokeColor = MarsTheme.BORDER)
                setPadding(dp(MarsTheme.SPACE_MD_DP), dp(MarsTheme.SPACE_XS_DP), dp(MarsTheme.SPACE_MD_DP), dp(MarsTheme.SPACE_XS_DP))
                setOnClickListener { action() }
            }, LinearLayout.LayoutParams(-2, dp(32)).apply { marginEnd = dp(MarsTheme.SPACE_SM_DP) })
        }
        quickChipsScroll.addView(quickBox)
        root.addView(quickChipsScroll)

        // Smart quick chips: context-aware one-tap replies right above the composer.
        val smartChipsRow = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            visibility = View.GONE
            setPadding(0, 0, 0, dp(2)) // оптическая компенсация
        }
        root.addView(smartChipsRow)

        // Карточка неотправленных сообщений (OfflineQueuePresenter): строки очереди
        // этого диалога с ручным повтором/удалением. Показывается только когда есть
        // что показать — обычный онлайн-чат её не видит.
        val queuePlate = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            background = MarsTheme.card(context, MarsTheme.SURFACE_CARD, radiusDp = MarsTheme.RADIUS_CARD_DP, strokeColor = MarsTheme.STATUS_WARNING)
            setPadding(dp(MarsTheme.SPACE_MD_DP), dp(MarsTheme.SPACE_SM_DP), dp(MarsTheme.SPACE_MD_DP), dp(MarsTheme.SPACE_SM_DP))
        }
        val queueTitle = TextView(context).apply {
            textSize = MarsTheme.TEXT_LABEL_SP
            setTextColor(MarsTheme.TEXT_STRONG)
            typeface = Typeface.DEFAULT_BOLD
        }
        queuePlate.addView(queueTitle, LinearLayout.LayoutParams(-1, -2))
        val queueRows = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(MarsTheme.SPACE_XS_DP), 0, 0)
        }
        queuePlate.addView(queueRows, LinearLayout.LayoutParams(-1, -2))
        val queueDiscardAll = Button(context).apply {
            text = "Удалить все"
            textSize = MarsTheme.TEXT_CAPTION_SP
            setTextColor(MarsTheme.STATUS_ERROR)
            background = null
            setPadding(0, dp(MarsTheme.SPACE_XS_DP), 0, 0)
            gravity = Gravity.START
            visibility = View.GONE
            setOnClickListener { host.discardAllQueuedMessages() }
        }
        queuePlate.addView(queueDiscardAll, LinearLayout.LayoutParams(-2, -2))
        root.addView(queuePlate, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(MarsTheme.SPACE_XS_DP) })

        // Карточка статуса цели (/goal loop): точка состояния, текст кадра `goal`
        // и кнопка локального скрытия. Управление целью — серверный путь, поэтому
        // карточка только показывает то, что прислал живой поток.
        val goalPlate = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            background = MarsTheme.card(context, MarsTheme.SURFACE_CARD, radiusDp = MarsTheme.RADIUS_CARD_DP, strokeColor = MarsTheme.ACCENT_BORDER)
            setPadding(dp(MarsTheme.SPACE_MD_DP), dp(MarsTheme.SPACE_SM_DP), dp(MarsTheme.SPACE_SM_DP), dp(MarsTheme.SPACE_SM_DP))
        }
        val goalDot = View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(MarsTheme.STATUS_RUNNING)
            }
        }
        goalPlate.addView(goalDot, LinearLayout.LayoutParams(dp(8), dp(8)).apply { marginEnd = dp(MarsTheme.SPACE_SM_DP) })
        val goalText = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val goalTitle = TextView(context).apply {
            textSize = MarsTheme.TEXT_LABEL_SP
            setTextColor(MarsTheme.TEXT_STRONG)
            setTypeface(null, Typeface.BOLD)
        }
        goalText.addView(goalTitle, LinearLayout.LayoutParams(-1, -2))
        val goalDetail = TextView(context).apply {
            textSize = MarsTheme.TEXT_CAPTION_SP
            setTextColor(MarsTheme.TEXT_MUTED)
            visibility = View.GONE
        }
        goalText.addView(goalDetail, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2) }) // оптическая компенсация
        goalPlate.addView(goalText, LinearLayout.LayoutParams(0, -2, 1f))
        val goalDismiss = MarsTheme.circleIconButton(
            context,
            R.drawable.ic_close,
            "Скрыть карточку цели",
            bg = MarsTheme.SURFACE,
            iconTint = MarsTheme.TEXT_MUTED,
            sizeDp = 24,
        ).apply { setOnClickListener { host.dismissGoalCard() } }
        goalPlate.addView(goalDismiss, LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginStart = dp(MarsTheme.SPACE_SM_DP) })
        root.addView(goalPlate, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(MarsTheme.SPACE_XS_DP) })

        // Виджет задач сессии (аккордеон)
        val todoWidgetPlate = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            background = MarsTheme.card(context, MarsTheme.SURFACE_CARD, radiusDp = MarsTheme.RADIUS_CARD_DP, strokeColor = MarsTheme.ACCENT_BORDER)
            setPadding(dp(MarsTheme.SPACE_MD_DP), dp(MarsTheme.SPACE_SM_DP), dp(MarsTheme.SPACE_MD_DP), dp(MarsTheme.SPACE_SM_DP))
        }

        val todoWidgetHeader = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            // Свёртку держит Activity: флаг и перерисовка виджета живут там.
            setOnClickListener { host.toggleTodoWidget() }
        }
        val todoHeaderRow = todoWidgetHeader
        val todoIcon = ImageView(context).apply {
            setImageDrawable(ContextCompat.getDrawable(context, R.drawable.ic_plan))
            imageTintList = ColorStateList.valueOf(MarsTheme.ACCENT)
        }
        todoHeaderRow.addView(todoIcon, LinearLayout.LayoutParams(dp(16), dp(16)).apply { marginEnd = dp(MarsTheme.SPACE_SM_DP) })

        val todoWidgetTitle = TextView(context).apply {
            textSize = MarsTheme.TEXT_LABEL_SP
            setTextColor(MarsTheme.TEXT_STRONG)
            typeface = Typeface.DEFAULT_BOLD
        }
        todoHeaderRow.addView(todoWidgetTitle, LinearLayout.LayoutParams(0, -2, 1f))

        val todoWidgetChevron = ImageView(context).apply {
            setImageDrawable(ContextCompat.getDrawable(context, R.drawable.ic_chevron_down))
            imageTintList = ColorStateList.valueOf(MarsTheme.TEXT_MUTED)
        }
        todoHeaderRow.addView(todoWidgetChevron, LinearLayout.LayoutParams(dp(16), dp(16)))
        todoWidgetPlate.addView(todoHeaderRow)

        val todoWidgetContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(MarsTheme.SPACE_XS_DP), 0, 0)
        }
        todoWidgetPlate.addView(todoWidgetContainer)
        root.addView(todoWidgetPlate, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(MarsTheme.SPACE_XS_DP) })

        // Live Run Status Plate: active runner pulse right above the composer
        val liveRunPlate = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            setPadding(dp(MarsTheme.SPACE_MD_DP), dp(MarsTheme.SPACE_SM_DP), dp(MarsTheme.SPACE_MD_DP), dp(MarsTheme.SPACE_SM_DP))
            background = MarsTheme.card(context, MarsTheme.SURFACE_CARD, radiusDp = MarsTheme.RADIUS_CARD_DP, strokeColor = MarsTheme.ACCENT_BORDER)
        }
        val liveRunDot = MarsTheme.glowingStatusDot(context, MarsTheme.STATUS_RUNNING)
        liveRunPlate.addView(liveRunDot, LinearLayout.LayoutParams(dp(8), dp(8)).apply { marginEnd = dp(MarsTheme.SPACE_SM_DP) })
        val liveRunLabel = TextView(context).apply {
            textSize = MarsTheme.TEXT_LABEL_SP
            setTextColor(MarsTheme.ACCENT_TEXT)
            setTypeface(null, Typeface.BOLD)
        }
        liveRunPlate.addView(liveRunLabel)
        val liveRunDetail = TextView(context).apply {
            textSize = MarsTheme.TEXT_CAPTION_SP
            setTextColor(MarsTheme.TEXT_MUTED)
            setTypeface(Typeface.MONOSPACE)
            setPadding(dp(MarsTheme.SPACE_SM_DP), 0, 0, 0)
        }
        liveRunPlate.addView(liveRunDetail)
        root.addView(liveRunPlate, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(MarsTheme.SPACE_XS_DP) })

        // Двухуровневая стеклянная капсула композера (паритет с WebUI).
        // Радиус — ступень шкалы RADIUS_PANEL_DP, а НЕ полный овал: овал (radius = половине
        // высоты) на многострочном поле срезает первую и последнюю строки по бокам, и поле
        // читается как «овал с текстом на скруглениях». Drawable приходит из дизайн-системы,
        // радиус переопределяется здесь: копия из кэша уже mutate-нута, правка не утекает
        // на другие поверхности с той же спекой.
        val composer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(MarsTheme.SPACE_LG_DP), dp(MarsTheme.SPACE_MD_DP), dp(MarsTheme.SPACE_LG_DP), dp(MarsTheme.SPACE_SM_DP))
            clipToPadding = false
            background = MarsTheme.composerCapsule(context).apply {
                (this as? GradientDrawable)?.cornerRadius = dp(MarsTheme.RADIUS_PANEL_DP).toFloat()
            }
        }

        // Верхний уровень: плашка цитаты/ответа (если активна)
        val composerQuoteView = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            setPadding(dp(MarsTheme.SPACE_SM_DP), dp(MarsTheme.SPACE_XS_DP), dp(MarsTheme.SPACE_XS_DP), dp(MarsTheme.SPACE_XS_DP))
            background = MarsTheme.card(context, MarsTheme.SURFACE_SUBTLE, radiusDp = MarsTheme.RADIUS_CHIP_DP, strokeColor = MarsTheme.ACCENT_BORDER)
        }
        val quoteAccentBar = View(context).apply {
            setBackgroundColor(MarsTheme.ACCENT)
        }
        composerQuoteView.addView(quoteAccentBar, LinearLayout.LayoutParams(dp(3), dp(24)).apply { marginEnd = dp(MarsTheme.SPACE_SM_DP) })
        val quoteTextBox = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        val composerQuoteTitle = TextView(context).apply {
            textSize = MarsTheme.TEXT_CAPTION_SP
            setTextColor(MarsTheme.ACCENT_TEXT)
            setTypeface(null, Typeface.BOLD)
        }
        quoteTextBox.addView(composerQuoteTitle)
        val composerQuoteExcerpt = TextView(context).apply {
            textSize = MarsTheme.TEXT_CAPTION_SP
            setTextColor(MarsTheme.TEXT_MUTED)
            isSingleLine = true
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        quoteTextBox.addView(composerQuoteExcerpt)
        composerQuoteView.addView(quoteTextBox, LinearLayout.LayoutParams(0, -2, 1f))

        val quoteCancelBtn = MarsTheme.circleIconButton(
            context,
            R.drawable.ic_close,
            "Отменить цитату",
            bg = Color.TRANSPARENT,
            iconTint = MarsTheme.TEXT_MUTED,
            sizeDp = 24,
            strokeColor = 0
        ).apply {
            setOnClickListener { host.clearQuote() }
        }
        composerQuoteView.addView(quoteCancelBtn, LinearLayout.LayoutParams(dp(24), dp(24)))
        composer.addView(composerQuoteView, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(MarsTheme.SPACE_XS_DP) })

        // Поле ввода: многострочное, чистое, отзывчивое.
        // Подложки у поля НЕТ (`background = null`): внутри капсулы композера
        // больше не рисуется второй прямоугольник — рамка у композера одна.
        // Вертикальные отступы поля 12/10 (были 10/8): капсула композера теперь карточная
        // (RADIUS_CARD_DP=12), и при 5 строках её высота ~5*24+22 ≈ 142dp — первая и
        // последняя строки с отступом 8dp визуально упирались в верхний/нижний край
        // почти без воздуха. 12/10 дают честный зазор сверху и снизу на любой высоте.
        val input = EditText(context).apply {
            hint = ComposerLayoutPresenter.HINT
            setTextColor(MarsTheme.TEXT_STRONG)
            setHintTextColor(MarsTheme.TEXT_MUTED)
            textSize = MarsTheme.TEXT_BODY_SP
            background = null
            setPadding(dp(MarsTheme.SPACE_MD_DP), dp(MarsTheme.SPACE_MD_DP), dp(MarsTheme.SPACE_MD_DP), dp(MarsTheme.SPACE_SM_DP))
            // Текст прижат к верхнему левому углу: капсула растёт вниз, а не «центрирует»
            // первую строку по мере набора.
            gravity = Gravity.TOP or Gravity.START
            // Высота одной строки гарантирована даже до первой раскладки: пустое поле не
            // схлопывается в полоску и не прыгает при появлении первой буквы.
            minHeight = dp(42)
            // Флаги и геометрия — из [ComposerInputTypePolicy] (чистая JVM-политика с тестами).
            // Порядок критичен (ловушка TextView): setSingleLine(false) внутри себя вызывает
            // setMaxLines(Integer.MAX_VALUE), поэтому предел строк ставится ПОСЛЕДНИМ — иначе
            // он сбрасывается, поле растёт без границы и вылезает за капсулу на чипы.
            inputType = ComposerInputTypePolicy.INPUT_TYPE
            isSingleLine = false
            maxLines = ComposerInputTypePolicy.maxLines()
            // Перенос по словам (а не горизонтальный скролл) + скролл ВНУТРИ поля:
            // длинный текст листается в поле, не растягивая композер.
            setHorizontallyScrolling(false)
            isVerticalScrollBarEnabled = false
            // Font padding включён: при выключенном высокие глифы («Й», «Щ», «д», «у») и
            // курсор подрезались сверху и снизу — верхние и нижние выносные элементы
            // упирались в границу поля.
            includeFontPadding = true
            // Ровный межстрочный ритм: 1.05 множителя + 2dp добавки на строку.
            setLineSpacing(dp(2).toFloat(), 1.05f) // оптическая компенсация
            // Пиксельный потолок высоты: пять строк + вертикальные отступы поля (12 + 8).
            // Держит капсулу в рамках даже если платформа проигнорирует maxLines
            // (не наезжает на нижнюю панель кнопок). Вертикальные отступы должны совпадать
            // с setPadding выше — иначе потолок посчитан для другой геометрии поля.
            maxHeight = ComposerInputTypePolicy.maxHeightPx(
                lineHeightPx = paint.fontMetricsInt.let { it.descent - it.ascent },
                verticalPaddingPx = dp(MarsTheme.SPACE_MD_DP) + dp(MarsTheme.SPACE_SM_DP),
            )
            imeOptions = ComposerInputTypePolicy.IME_OPTIONS
            setOnEditorActionListener { _, action, _ ->
                // Отправляет только явный IME_ACTION_SEND; Enter и прочие действия отдаём полю,
                // чтобы многострочный ввод продолжал вставлять перевод строки.
                if (ComposerInputTypePolicy.isSendAction(action)) { host.sendMessage(); true } else false
            }
            // A15: серверный черновик composer. Запись дебаунсится политикой
            // [ServerDraftSyncPolicy] (~2 с покоя между запросами); программная вставка
            // (восстановление черновика, steer-leftover) записью НЕ считается.
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: android.text.Editable?) {
                    host.onComposerTextChanged(s?.toString().orEmpty())
                }
            })
        }
        composer.addView(input, LinearLayout.LayoutParams(-1, -2))

        // Нижний уровень капсулы: слева одна кнопка «Контекст» (кольцо + подпись),
        // справа — только необходимое: скрепка, голос, звезда отправки.
        val composerBottomBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            // Ровный воздух между подложкой поля ввода и рядом кнопок: 6dp — один ритм с шагом
            // между самими кнопками, поэтому панель не «прилипает» к рамке поля.
            setPadding(0, dp(MarsTheme.SPACE_SM_DP), 0, 0)
        }

        // Слева: контролы модели/уровня размышлений/контекста. Экран их больше не
        // показывает (всё второстепенное — в окне контекста), но поля ComposerViews
        // и обработчики остаются на месте: на них смотрят update*-методы Activity.
        val chipsScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            visibility = View.GONE
        }
        val chipsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val modelBtn = Button(context).apply {
            text = host.modelChipLabel()
            textSize = MarsTheme.TEXT_CAPTION_SP
            contentDescription = "Модель"
            background = MarsTheme.pill(context, MarsTheme.GLASS_CHIP, strokeColor = MarsTheme.BORDER_SUBTLE)
            setPadding(dp(MarsTheme.SPACE_SM_DP), 0, dp(MarsTheme.SPACE_SM_DP), 0)
            minimumHeight = 0
            minHeight = 0
            setTextColor(MarsTheme.ACCENT_TEXT)
            typeface = Typeface.DEFAULT_BOLD
            isAllCaps = false
            setOnClickListener { host.chooseModel() }
        }
        chipsRow.addView(modelBtn, LinearLayout.LayoutParams(-2, dp(24)).apply { marginEnd = dp(MarsTheme.SPACE_XS_DP) })

        val reasoningBtn = Button(context).apply {
            text = "Авто"
            textSize = MarsTheme.TEXT_CAPTION_SP
            contentDescription = "Уровень размышлений"
            background = MarsTheme.pill(context, MarsTheme.GLASS_CHIP, strokeColor = MarsTheme.BORDER_SUBTLE)
            setPadding(dp(MarsTheme.SPACE_SM_DP), 0, dp(MarsTheme.SPACE_SM_DP), 0)
            minimumHeight = 0
            minHeight = 0
            setTextColor(MarsTheme.TEXT_MUTED)
            typeface = Typeface.DEFAULT_BOLD
            isAllCaps = false
            visibility = View.GONE
            setOnClickListener { host.chooseReasoningEffort() }
        }
        chipsRow.addView(reasoningBtn, LinearLayout.LayoutParams(-2, dp(24)).apply { marginEnd = dp(MarsTheme.SPACE_XS_DP) })


        val workspaceBtn = Button(context).apply {
            text = host.workspaceChipLabel()
            textSize = MarsTheme.TEXT_CAPTION_SP
            contentDescription = "Рабочее пространство"
            background = MarsTheme.pill(context, MarsTheme.GLASS_CHIP, strokeColor = MarsTheme.BORDER_SUBTLE)
            setPadding(dp(MarsTheme.SPACE_SM_DP), 0, dp(MarsTheme.SPACE_SM_DP), 0)
            minimumHeight = 0
            minHeight = 0
            setTextColor(MarsTheme.TEXT_MUTED)
            typeface = Typeface.DEFAULT_BOLD
            isAllCaps = false
            isSingleLine = true
            maxEms = 11
            ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
            setOnClickListener { host.chooseWorkspace() }
        }
        chipsRow.addView(workspaceBtn, LinearLayout.LayoutParams(-2, dp(24)).apply { marginEnd = dp(MarsTheme.SPACE_XS_DP) })

        // A14: расход/стоимость сессии. Отдельная пилюля от контекстного заполнения:
        // первый показывает кумулятивные токены и деньги (`GET api/session/usage`),
        // второй — процент окна из metering-кадров. NaN-подобный «$0.00» не показываем.
        val usageIndicator = TextView(context).apply {
            textSize = MarsTheme.TEXT_CAPTION_SP
            background = MarsTheme.pill(context, MarsTheme.GLASS_CHIP, strokeColor = MarsTheme.BORDER_SUBTLE)
            setPadding(dp(7), dp(2), dp(7), dp(2)) // оптическая компенсация
            setTextColor(MarsTheme.TEXT_MUTED)
            visibility = View.GONE
            setOnClickListener { host.showSessionUsageDetails() }
        }

        // Строка контекста живёт ПОД ШАПКОЙ (собрана выше), а не в капсуле композера:
        // это постоянный индикатор экрана, а не часть панели ввода. Здесь её больше нет.

        // A9: чип набора инструментов сессии. Подпись и видимость решает [SessionToolsetsPresenter],
        // tap открывает множественный выбор из справочника тулсетов.
        val toolsetsChip = Button(context).apply {
            text = host.toolsetsChipLabel()
            textSize = MarsTheme.TEXT_CAPTION_SP
            contentDescription = host.toolsetsChipDescription()
            background = MarsTheme.pill(context, MarsTheme.GLASS_CHIP, strokeColor = MarsTheme.BORDER_SUBTLE)
            setPadding(dp(MarsTheme.SPACE_SM_DP), 0, dp(MarsTheme.SPACE_SM_DP), 0)
            minimumHeight = 0
            minHeight = 0
            setTextColor(MarsTheme.TEXT_MUTED)
            typeface = Typeface.DEFAULT_BOLD
            isAllCaps = false
            visibility = View.GONE
            setOnClickListener { host.showToolsetsDialog() }
        }
        chipsRow.addView(toolsetsChip, LinearLayout.LayoutParams(-2, dp(24)).apply { marginStart = dp(MarsTheme.SPACE_XS_DP) })

        // A10: чип квоты провайдера. Провайдер без квоты показывает это словами, а не пустотой:
        // состояние берётся из полей ответа (supported/status), а не из HTTP-кода.
        val quotaChip = TextView(context).apply {
            textSize = MarsTheme.TEXT_CAPTION_SP
            background = MarsTheme.pill(context, MarsTheme.GLASS_CHIP, strokeColor = MarsTheme.BORDER_SUBTLE)
            setPadding(dp(7), dp(2), dp(7), dp(2)) // оптическая компенсация
            setTextColor(MarsTheme.TEXT_MUTED)
            visibility = View.GONE
            setOnClickListener { host.showQuotaDetails() }
        }
        chipsRow.addView(quotaChip, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(MarsTheme.SPACE_XS_DP) })

        chipsScroll.addView(chipsRow)

        // Всё второстепенное (чипы модели/мышления/режима/воркспейса, набор инструментов,
        // квота, расход сессии) остаётся в дереве — обработчики и поля Activity живы, — но
        // собрано в скрытую полосу: на экране этих мелких кнопок больше нет, они разложены
        // по полочкам в окне контекста (showContextUsageDetails).
        val legacyControlsStrip = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
        }
        legacyControlsStrip.addView(
            usageIndicator,
            LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(MarsTheme.SPACE_XS_DP) },
        )
        legacyControlsStrip.addView(chipsScroll, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(MarsTheme.SPACE_XS_DP) })
        composerBottomBar.addView(legacyControlsStrip, LinearLayout.LayoutParams(0, -2))

        // Слева — единственная кнопка-капсула «Контекст»: кольцо заполнения + краткая
        // подпись. Тап открывает окно контекста и параметры диалога.
        // Ширина подписи ограничена БЮДЖЕТОМ (ComposerGeometryPolicy), а не «на глазок»:
        // на 411dp капсула (кольцо + подпись) вместе с рядом действий раньше выходила за
        // правый край, и LinearLayout молча обрезал «отправку» — она «вылезала за рамки».
        // Бюджет считается из ширины экрана минус поля и минус фиксированный ряд кнопок,
        // поэтому переполнение становится невозможным на любой ширине, а подпись
        // сокращается многоточием внутри своего потолка.
        val contextCapsule = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = MarsTheme.pill(context, MarsTheme.GLASS_CHIP, strokeColor = MarsTheme.BORDER_SUBTLE)
            setPadding(dp(MarsTheme.SPACE_SM_DP), dp(3), dp(MarsTheme.SPACE_MD_DP), dp(3)) // оптическая компенсация
            isClickable = true
            isFocusable = true
            contentDescription = "Окно контекста и параметры диалога"
            setOnClickListener { host.showContextUsageDetails() }
        }
        contextCapsule.addView(contextRing, LinearLayout.LayoutParams(dp(24), dp(24)))
        contextCapsule.addView(
            contextCaption,
            LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(MarsTheme.SPACE_SM_DP) },
        )
        composerBottomBar.addView(contextCapsule, LinearLayout.LayoutParams(-2, -2))
        // Визуал капсулы 30dp (кольцо 24 + поля 3/3), но зона нажатия — 48dp: расширение
        // уходит в отступы панели (8dp над рядом и 8dp под ним), не задевая поле ввода.
        MarsTheme.expandTouchTarget(contextCapsule)

        // Воздух между кнопкой контекста и группой действий.
        composerBottomBar.addView(View(context), LinearLayout.LayoutParams(0, dp(1), 1f))

        // Справа: кнопки действий (поиск, вложение, голос, озвучка, отправка/стоп)
        val actionsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        // Вход в поиск по диалогу: ВИДИМАЯ лупа в шапке экрана (ниже) открывает панель
        // поиска над транскриптом (под статус-строкой). С панели композера кнопка убрана —
        // владелец: «сделать просто лупу сверху вместо непонятной кнопки» ( жалоба 3).
        // Поле ComposerViews и обработчик сохранены ради проводки Activity.
        val searchEntryBtn = MarsTheme.circleIconButton(
            context,
            R.drawable.ic_search,
            "Поиск по диалогу",
            bg = Color.TRANSPARENT,
            iconTint = MarsTheme.TEXT_MUTED,
            sizeDp = 34,
            strokeColor = 0
        ).apply {
            visibility = View.GONE
            setOnClickListener { host.openTranscriptSearch() }
        }
        actionsRow.addView(searchEntryBtn, LinearLayout.LayoutParams(dp(34), dp(34)))

        // Единый размер и тональность трёх кнопок справа: 36dp, один шаг 4dp
        // ([ComposerBottomBarPolicy.ACTION_GAP_DP]), один тон. Шаг 4 вместо 6 — это 8dp
        // бюджета ширины на 411dp@1.3: раньше сумма капсулы контекста и ряда действий
        // переполняла строку, и LinearLayout молча обрезал «отправку».
        // Скрепка и микрофон — тёмное стекло с тонкой гранью ([MarsTheme.COMPOSER_ACTION_BG]):
        // акцент в композере один, поэтому второстепенные действия не красятся в рубин.
        val attachBtn = MarsTheme.circleIconButton(
            context,
            R.drawable.ic_attach,
            "Прикрепить файл",
            bg = MarsTheme.COMPOSER_ACTION_BG,
            iconTint = MarsTheme.TEXT_EM,
            sizeDp = 36,
            strokeColor = MarsTheme.COMPOSER_ACTION_BORDER
        ).apply {
            setOnClickListener { host.chooseAttachment() }
        }
        actionsRow.addView(
            attachBtn,
            LinearLayout.LayoutParams(dp(36), dp(36)).apply {
                marginStart = dp(MarsTheme.SPACE_XS_DP)
                gravity = Gravity.CENTER_VERTICAL
            },
        )

        val voiceButton = MarsTheme.circleIconButton(
            context,
            R.drawable.ic_mic,
            "Голосовой ввод, удержание — голосовой диалог",
            bg = MarsTheme.COMPOSER_ACTION_BG,
            iconTint = MarsTheme.TEXT_EM,
            sizeDp = 36,
            strokeColor = MarsTheme.COMPOSER_ACTION_BORDER
        ).apply {
            setOnClickListener { host.startVoiceInput() }
            // Долгое нажатие — hands-free диалог: тап остаётся одиночной репликой, а удержание
            // включает режим, в котором микрофон не закрывается между вопросами.
            setOnLongClickListener {
                val enabled = host.toggleHandsFree()
                Toast.makeText(
                    context,
                    if (enabled) "Голосовой диалог включён" else "Голосовой диалог выключен",
                    Toast.LENGTH_SHORT
                ).show()
                true
            }
        }
        actionsRow.addView(
            voiceButton,
            LinearLayout.LayoutParams(dp(36), dp(36)).apply {
                marginStart = dp(MarsTheme.SPACE_XS_DP)
                gravity = Gravity.CENTER_VERTICAL
            },
        )

        // Озвучка: кнопка скрыта с панели (вход — окно контекста), обработчики сохранены.
        val volumeButton = MarsTheme.circleIconButton(
            context,
            R.drawable.ic_volume,
            "Озвучить ответ, удержание — автоозвучивание",
            bg = Color.TRANSPARENT,
            iconTint = MarsTheme.TEXT_MUTED,
            sizeDp = 34,
            strokeColor = 0
        ).apply {
            visibility = View.GONE
            setOnClickListener { host.speakLastMessage() }
            // Явное действие пользователя: долгое нажатие переключает режим «читать ответы
            // вслух» (persisted). Автоматически режим никогда не включается.
            setOnLongClickListener {
                val enabled = host.toggleAutoSpeak()
                Toast.makeText(
                    context,
                    if (enabled) "Озвучивание ответов включено"
                    else "Озвучивание ответов выключено",
                    Toast.LENGTH_SHORT,
                ).show()
                true
            }
        }
        actionsRow.addView(volumeButton, LinearLayout.LayoutParams(dp(34), dp(34)))

        // Кнопка отправки — фирменная звезда Марса (ic_send) в ТЁМНОМ ореоле, 36dp: тот же
        // размер и шаг, что у скрепки и микрофона, но собственный тон — глубокий рубиново-
        // космический ореол с деликатным кольцом. Заливки [MarsTheme.ACCENT] здесь больше нет:
        // акцент держат кольцо ореола и свечение звезды, а не красная бляшка.
        val sendButton = MarsTheme.circleIconButton(
            context,
            R.drawable.ic_send,
            "Отправить",
            bg = MarsTheme.SEND_HALO_BG,
            iconTint = MarsTheme.SEND_STAR_TINT,
            sizeDp = 36,
            strokeColor = MarsTheme.SEND_HALO_BORDER
        ).apply {
            setOnClickListener {
                if (host.isTyping()) {
                    host.cancelStream()
                } else {
                    host.sendMessage()
                }
            }
        }
        actionsRow.addView(
            sendButton,
            LinearLayout.LayoutParams(dp(36), dp(36)).apply {
                marginStart = dp(MarsTheme.SPACE_XS_DP)
                gravity = Gravity.CENTER_VERTICAL
            },
        )

        composerBottomBar.addView(actionsRow, LinearLayout.LayoutParams(-2, -2))
        composer.addView(composerBottomBar, LinearLayout.LayoutParams(-1, -2))

        root.addView(composer, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(MarsTheme.SPACE_XS_DP) })

        return Scaffold(
            root = root,
            networkBanner = networkBanner,
            sessionTitle = sessionTitle,
            activityModeChip = activityModeChip,
            miniPlayer = MiniPlayerViews(
                box = miniPlayerBox,
                title = miniPlayerTitle,
                playBtn = miniPlayerPlayBtn,
                remoteLabel = miniPlayerRemote,
                listenBtn = miniListenBtn,
                volume = miniPlayerVolume,
                cover = miniCover,
                coverPlaceholder = miniCoverPlaceholder,
                heartBtn = miniHeartBtn,
            ),
            statusView = statusView,
            search = SearchViews(searchPlate, searchInput, searchCounter),
            attachmentChips = attachmentChips,
            transcript = TranscriptViews(scroll, messages, scrollToBottomFab),
            quickChipsScroll = quickChipsScroll,
            smartChipsRow = smartChipsRow,
            todo = TodoViews(todoWidgetPlate, todoWidgetHeader, todoWidgetTitle, todoWidgetChevron, todoWidgetContainer),
            liveRun = LiveRunViews(liveRunPlate, liveRunLabel, liveRunDetail),
            queue = QueueViews(queuePlate, queueTitle, queueRows, queueDiscardAll),
            goal = GoalViews(goalPlate, goalDot, goalTitle, goalDetail, goalDismiss),
            composer = ComposerViews(
                quoteView = composerQuoteView,
                quoteTitle = composerQuoteTitle,
                quoteExcerpt = composerQuoteExcerpt,
                input = input,
                modelBtn = modelBtn,
                reasoningBtn = reasoningBtn,
                workspaceBtn = workspaceBtn,
                contextRing = contextRing,
                contextRow = contextRow,
                contextCaption = contextCaption,
                usageIndicator = usageIndicator,
                toolsetsChip = toolsetsChip,
                quotaChip = quotaChip,
                voiceBtn = voiceButton,
                volumeBtn = volumeButton,
                sendButton = sendButton,
            ),
        )
    }
}
