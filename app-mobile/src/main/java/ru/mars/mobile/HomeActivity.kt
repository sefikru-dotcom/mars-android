package ru.mars.mobile

import android.animation.ObjectAnimator
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import ru.mars.network.cache.ProjectsOfflineCache
import ru.mars.network.cache.SharedPreferencesKeyValueStore
import ru.mars.network.credential.AndroidKeyStoreCredentialStore
import ru.mars.network.model.MusicTrack
import ru.mars.network.model.SessionItem
import ru.mars.network.repository.SessionRepository
import ru.mars.mobile.HomeBlocksView.buildBackupBlock
import ru.mars.mobile.HomeBlocksView.buildProjectsBlock
import ru.mars.mobile.HomeBlocksView.buildVitalsBlock
import ru.mars.mobile.HomeStatusBlocks.buildMusicBlock
import ru.mars.mobile.HomeStatusBlocks.buildServerBlock

/**
 * «Живой хаб» — стартовый экран приложения вместо левого бара (волна 28).
 *
 * Экран = верхняя зона «Сейчас» (живой ход / последний диалог / играющий трек —
 * решает чистая [HomeHubPolicy]) + сетка всех разделов [AppSectionsPolicy] +
 * FAB «Новый чат». Весь экран на фоне [MarsSpaceBackgroundView] (та же планета,
 * что на чате), плитки появляются каскадом (staggered) с учётом [MotionPolicy] —
 * при reduced motion каскад выключен.
 *
 * Навигация: это новый корень приложения. Из разделов сюда ведёт «Назад»
 * (см. [NavBackPolicy] — уровень HUB); системный Back с хаба — выход из приложения.
 * Deep-link `mars://…` так же открывает хаб первым шагом ([AppNavIntents]).
 */
class HomeActivity : ComponentActivity() {

    private lateinit var store: AndroidKeyStoreCredentialStore
    private lateinit var nowCardBox: LinearLayout
    private lateinit var sectionsGrid: LinearLayout
    private lateinit var statusLine: TextView
    /** Контейнер живых блоков (Сервер, Хост, Проекты, Бэкапы, Музыка). */
    private lateinit var blocksBox: LinearLayout
    /** Снимок связи с сервером — считается по ФАКТУ загрузки списка диалогов. */
    private var serverLink: HomeStatusBlocks.ServerLink =
        HomeStatusBlocks.ServerLink(reachable = null, lastSyncMillis = null, sessionCount = 0)
    /** Парсированные метрики дашборда для блоков «Хост/Проекты/Бэкапы». */
    private var hostVitals: HomeBlocksPolicy.HostVitals? = null
    private var projectsVitals: HomeBlocksPolicy.ProjectsVitals? = null
    private var backupVitals: HomeBlocksPolicy.BackupVitals? = null

    private var sessions: List<SessionItem> = emptyList()
    private var healthyServices: Int? = null
    private var totalServices: Int? = null
    /** Последний снимок remote-сессии Mars Connect (обновляется наблюдателем). */
    private var remoteSession: RemoteSessionView = RemoteSessionView()

    private var loadSessionsJob: Job? = null
    private var loadMetricsJob: Job? = null

    private val musicListener = object : MarsMusicPlayer.MarsMusicListener {
        override fun onStateChanged(track: MusicTrack?, isPlaying: Boolean) = rerenderNowCard()
        override fun onProgress(currentMs: Int, totalMs: Int) {}
    }

    /**
     * Снимок сессии приходит с потока OkHttp ([MusicSession.publish] из кадра сервера),
     * а `rerender()` строит View — значит переключение на главный поток обязательно.
     * В остальных экранах (список диалогов, музыка) это уже сделано; здесь его не было,
     * и кадр Mars Connect мог прийти в хаб с фонового потока.
     */
    private val sessionObserver = MusicSession.Observer { view ->
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            remoteSession = view
            rerender()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = AndroidKeyStoreCredentialStore(this)
        setContentView(MarsSpaceBackgroundView.wrap(this, buildView()))
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                // Хаб — корень: системный выход (drawer-шторки больше нет).
                isEnabled = false
                onBackPressedDispatcher.onBackPressed()
            }
        })
        handleDeepLink(intent)
        refreshAll()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleDeepLink(intent)
    }

    override fun onResume() {
        super.onResume()
        if (store.read() == null) {
            startActivity(Intent(this, MainActivity::class.java))
            finish()
            return
        }
        refreshAll()
    }

    /**
     * Подписка на процессную сессию музыки живёт ровно столько, сколько экран виден.
     *
     * Регистрация в `onCreate` (как было) держала экран подписанным в фоне: хаб
     * перерисовывал карточку «Сейчас» по каждому кадру сервера, пока пользователь
     * уже в чате. `addObserver` сразу отдаёт текущий снимок, поэтому возврат на
     * экран получает свежее состояние без отдельного запроса.
     */
    override fun onStart() {
        super.onStart()
        MusicSession.addObserver(sessionObserver)
        // Подписка на локальный плеер — тоже только пока экран виден: тикер прогресса
        // идёт каждые ~500 мс и в фоне перерисовывал бы карточку «Сейчас» вхолостую.
        // registerListener сразу отдаёт текущее состояние, поэтому onStart не «мигает».
        MarsMusicPlayer.registerListener(musicListener)
    }

    override fun onStop() {
        MusicSession.removeObserver(sessionObserver)
        MarsMusicPlayer.unregisterListener(musicListener)
        super.onStop()
    }

    override fun onDestroy() {
        loadSessionsJob?.cancel()
        loadMetricsJob?.cancel()
        MarsMusicPlayer.unregisterListener(musicListener)
        MusicSession.removeObserver(sessionObserver)
        super.onDestroy()
    }

    // --- Каркас ---------------------------------------------------------------------------------

    private fun buildView(): View {
        val dp = { v: Int -> MarsTheme.dp(this, v) }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(MarsTheme.SCREEN_VEIL)
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(dp(MarsTheme.GUTTER_DP), bars.top + dp(MarsTheme.SPACE_SM_DP),
                dp(MarsTheme.GUTTER_DP), bars.bottom + dp(MarsTheme.SPACE_MD_DP))
            insets
        }
        // Поля выставляются сразу, а insets только добавляют top/bottom: слушатель
        // мог ещё не сработать, и тогда экран липнет к краям (замер до правки: x=0…411 dp).
        root.setPadding(dp(MarsTheme.GUTTER_DP), dp(MarsTheme.SPACE_SM_DP),
            dp(MarsTheme.GUTTER_DP), dp(MarsTheme.SPACE_MD_DP))
        ViewCompat.requestApplyInsets(root)

        // Шапка: бренд + статус-строка (live-region для доступности).
        val header = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            // Ритм шапки — как у STANDARD в SectionScaffold (SPACE_MD), иначе
            // заголовок раздела стоит на разной высоте в зависимости от экрана.
            setPadding(0, 0, 0, dp(MarsTheme.SPACE_MD_DP))
        }
        header.addView(TextView(this).apply {
            text = "МАРС"
            textSize = MarsTheme.TEXT_HEADLINE_SP
            setTextColor(MarsTheme.TEXT_STRONG)
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.08f
        }, LinearLayout.LayoutParams(0, -2, 1f))
        statusLine = TextView(this).apply {
            text = ""
            textSize = MarsTheme.TEXT_CAPTION_SP
            setTextColor(MarsTheme.TEXT_MUTED)
            isSingleLine = true
            // Волна 36-A: статус-строка хаба обрезается многоточием, а не клиппится.
            ellipsize = android.text.TextUtils.TruncateAt.END
            setContentDescription("")
        }
        header.addView(statusLine)
        root.addView(header)

        val scroll = ScrollView(this).apply {
            id = SCROLL_ID
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        nowCardBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(nowCardBox)

        // Живые блоки состояния: что происходит на сервере, на хосте, в проектах,
        // в бэкапах и что играет. Идут ПЕРВЫМИ после карточки «Сейчас»: главная
        // отвечает на «всё ли в порядке», а не только на «куда пойти».
        blocksBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(blocksBox)

        content.addView(TextView(this).apply {
            text = "Разделы"
            textSize = MarsTheme.TEXT_LABEL_SP
            setTextColor(MarsTheme.TEXT_MUTED)
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.04f
            setPadding(0, dp(MarsTheme.SPACE_LG_DP), 0, dp(MarsTheme.SPACE_SM_DP))
        })
        sectionsGrid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(sectionsGrid)
        // Нижний отступ под FAB: без него кнопка наезжает на последнюю плитку
        // («Настройки») — замер до правки дал 37 px перекрытия.
        content.addView(View(this), LinearLayout.LayoutParams(1, dp(FAB_CLEARANCE_DP)))

        // FAB «Новый чат» поверх контента.
        val fabBox = FrameLayout(this)
        val fab = MarsTheme.circleIconButton(
            this, R.drawable.ic_add, "Новый чат",
            bg = MarsTheme.ACCENT, iconTint = MarsTheme.TEXT_STRONG, sizeDp = 56,
            strokeColor = MarsTheme.ACCENT_BORDER,
        ).apply {
            setOnClickListener { startActivity(AppNavIntents.chatIntent(this@HomeActivity)) }
        }
        // Поля НЕ дублируются: fabBox лежит внутри корня, у которого уже есть
        // GUTTER_DP. Второй отступ сдвигал кнопку на 32 dp от края, и она
        // висела левее правой границы сетки.
        fabBox.addView(fab, FrameLayout.LayoutParams(dp(56), dp(56), Gravity.BOTTOM or Gravity.END).apply {
            bottomMargin = dp(MarsTheme.SPACE_SM_DP)
        })

        val body = FrameLayout(this)
        body.addView(scroll.apply { addView(content) }, FrameLayout.LayoutParams(-1, -1))
        body.addView(fabBox, FrameLayout.LayoutParams(-1, -1))
        root.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))

        // Нижний бар быстрых переходов: Главная / Чат / Музыка / Ещё.
        // Рисуется ПОД контентом (не поверх), поэтому последний ряд плиток и
        // воздух под FAB остаются видимыми; safe-area снизу учитывает сам бар.
        val navBar = BottomNavBar(
            context = this,
            activeTab = NavBarPolicy.activeTabFor(null),
            onTabSelected = { tab -> onNavTabSelected(tab) },
        )
        val barView = navBar.build()
        root.addView(barView, LinearLayout.LayoutParams(-1, dp(NAV_BAR_HEIGHT_DP)))
        return root
    }

    /**
     * Переход по вкладке нижнего бара.
     *
     * Главная уже открыта, поэтому её вкладка только прокручивает экран наверх —
     * повторное открытие HomeActivity создало бы второй экземпляр хаба в стеке.
     * «Ещё» открывает самую широкую точку входа разделов — существующий экран
     * разделов не нужен: открываем хаб-список через историю, а пока это «Настройки»
     * как самый общий раздел с выходами во всё остальное.
     */
    private fun onNavTabSelected(tab: NavBarTab) {
        when (tab) {
            NavBarTab.HOME -> scrollTop()
            NavBarTab.CHAT -> startActivity(AppNavIntents.sessionListIntent(this))
            NavBarTab.MUSIC -> startActivity(AppNavIntents.sectionIntent(this, AppDestination.MUSIC))
            NavBarTab.MORE -> startActivity(AppNavIntents.sectionIntent(this, AppDestination.SETTINGS))
        }
    }

    /** Прокрутка главной к началу: повторный тап по активной вкладке. */
    private fun scrollTop() {
        (findViewById<View>(SCROLL_ID))?.let { view ->
            (view as? ScrollView)?.smoothScrollTo(0, 0)
        }
    }

    // --- Данные ---------------------------------------------------------------------------------

    private fun refreshAll() {
        loadSessions()
        loadMetrics()
    }

    private fun loadSessions() {
        val c = store.read() ?: return
        loadSessionsJob?.cancel()
        loadSessionsJob = lifecycleScope.launch {
            val fresh = withContext(Dispatchers.IO) {
                runCatching { SessionRepository().getSessions(ChatActivity.BASE_URL, c) }
            }
            // Состояние связи — по ФАКТУ ответа, а не по наличию токена:
            // успешный пустой список это «связь есть, диалогов нет», сбой сети —
            // «нет связи». Смешивать их нельзя, иначе пустота читается как авария.
            val ok = fresh.isSuccess
            sessions = fresh.getOrDefault(emptyList())
            serverLink = HomeStatusBlocks.linkFrom(
                succeeded = ok,
                count = sessions.size,
                nowMillis = System.currentTimeMillis(),
            )
            rerender()
        }
    }

    private fun loadMetrics() {
        loadMetricsJob?.cancel()
        loadMetricsJob = lifecycleScope.launch {
            val raw = withContext(Dispatchers.IO) {
                runCatching { fetchMetrics() }.getOrNull()
            }
            if (raw != null) {
                runCatching {
                    ProjectsOfflineCache(
                        SharedPreferencesKeyValueStore(
                            getSharedPreferences(PROJECTS_PREFS, Context.MODE_PRIVATE)
                        )
                    ).saveProjectsJson(raw)
                }
                val json = runCatching { JSONObject(raw) }.getOrNull()
                val parsed = runCatching { ProjectsMetricsParser.parse(JSONObject(raw)) }.getOrNull()
                if (parsed != null) {
                    totalServices = parsed.services.size
                    healthyServices = parsed.services.count { it.active }
                }
                if (json != null) {
                    // Сырые метрики разбираются отдельными чистыми политиками: экран
                    // только раскладывает готовые снимки в карточки.
                    hostVitals = runCatching { HomeBlocksPolicy.parseHostVitals(json) }.getOrNull()
                    projectsVitals = runCatching { HomeBlocksPolicy.parseProjectsVitals(json) }.getOrNull()
                    backupVitals = runCatching { HomeBlocksPolicy.parseBackupVitals(json) }.getOrNull()
                }
                rerender()
            }
        }
    }

    private fun fetchMetrics(): String {
        val token = store.read()?.accessToken.orEmpty()
        val req = Request.Builder()
            .url(METRICS_URL)
            .header("Authorization", "Bearer $token")
            .get()
            .build()
        // Общий клиент проекта: у `OkHttpClient()` свой пул соединений и потоки, и
        // никто их не закрывает. Хаб зовёт refreshAll на каждый onResume — новый клиент
        // на каждый показ экрана копил бы мёртвые пулы и потоки.
        return ru.mars.network.http.HttpClients.rest.newCall(req).execute().use { it.body?.string() ?: "" }
    }

    // --- Рендер ---------------------------------------------------------------------------------

    private fun rerender() {
        rerenderNowCard()
        renderBlocks()
        renderSections()
    }

    /**
     * Живые блоки состояния. Порядок — по важности для владельца:
     * связь с сервером → хост → проекты → бэкапы → музыка.
     *
     * Блок показывается только при наличии данных: пустая карточка «Хост» без
     * цифр хуже, чем её отсутствие. Музыка — исключение: она всегда рисуется,
     * потому что «ничего не играет» само по себе информация и точка входа в раздел.
     */
    private fun renderBlocks() {
        blocksBox.removeAllViews()
        blocksBox.addView(buildServerBlock(serverLink))
        hostVitals?.let { blocksBox.addView(buildVitalsBlock(it)) }
        projectsVitals?.let { blocksBox.addView(buildProjectsBlock(it)) }
        backupVitals?.let { blocksBox.addView(buildBackupBlock(it)) }
        val remoteLabel = if (remoteSession.hasRemotePlayback) {
            RemoteSessionPolicy.remoteChipLabel(remoteSession).ifBlank { null }
        } else null
        blocksBox.addView(buildMusicBlock(MarsMusicPlayer.currentTrack, MarsMusicPlayer.isPlaying, remoteLabel))
    }

    private fun rerenderNowCard() {
        nowCardBox.removeAllViews()
        val localTrack = MarsMusicPlayer.currentTrack
        val decision = HomeHubPolicy.decide(
            HomeHubInput(
                sessions = sessions,
                currentTrack = localTrack,
                isPlaying = MarsMusicPlayer.isPlaying,
                healthyServices = healthyServices,
                totalServices = totalServices,
                remoteSession = remoteSession,
            )
        )
        val card = decision.nowCard ?: return
        statusLine.text = when (card.kind) {
            HomeNowCard.Kind.LIVE_TURN -> "Живой ход"
            HomeNowCard.Kind.CONTINUE_CHAT -> "Продолжим"
            HomeNowCard.Kind.NOW_PLAYING -> "Музыка"
        }
        // Remote-сценарий: локально тихо, трек играет на другом устройстве.
        val remoteNote = if (localTrack == null && remoteSession.hasRemotePlayback) {
            RemoteSessionPolicy.remoteChipLabel(remoteSession).ifBlank { null }
        } else null
        nowCardBox.addView(buildNowCard(card, remoteNote))
    }

    private fun buildNowCard(card: HomeNowCard, remoteNote: String? = null): View {
        val dp = { v: Int -> MarsTheme.dp(this, v) }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = MarsTheme.clickableCard(this@HomeActivity, MarsTheme.SURFACE_CARD,
                radiusDp = MarsTheme.RADIUS_PANEL_DP, strokeColor = MarsTheme.ACCENT_BORDER)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            isClickable = true
            isFocusable = true
            contentDescription = "${card.title}. ${card.subtitle}"
            setOnClickListener { onNowCardClick(card.action) }
        }
        // Иконка-состояние слева.
        val iconRes = when (card.kind) {
            HomeNowCard.Kind.LIVE_TURN -> R.drawable.ic_nav_chat
            HomeNowCard.Kind.CONTINUE_CHAT -> R.drawable.ic_nav_chat
            HomeNowCard.Kind.NOW_PLAYING -> if (MarsMusicPlayer.isPlaying) R.drawable.ic_play else R.drawable.ic_nav_music
        }
        row.addView(ImageView(this).apply {
            setImageDrawable(ContextCompat.getDrawable(this@HomeActivity, iconRes))
            imageTintList = android.content.res.ColorStateList.valueOf(MarsTheme.ACCENT)
        }, LinearLayout.LayoutParams(dp(22), dp(22)))
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(TextView(this).apply {
            text = card.title
            textSize = MarsTheme.TEXT_BODY_SP
            setTextColor(MarsTheme.TEXT_STRONG)
            typeface = Typeface.DEFAULT_BOLD
            isSingleLine = true
            // Резерв под шеврон: без него длинный заголовок упирался в стрелку
            // и обрывался без многоточия (замер: зазор 3–4 dp).
            setPadding(0, 0, dp(MarsTheme.SPACE_MD_DP), 0)
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        texts.addView(TextView(this).apply {
            text = card.subtitle
            textSize = MarsTheme.TEXT_LABEL_SP
            setTextColor(MarsTheme.TEXT_MUTED)
            isSingleLine = true
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        if (remoteNote != null) {
            texts.addView(TextView(this).apply {
                text = remoteNote
                textSize = MarsTheme.TEXT_CAPTION_SP
                setTextColor(MarsTheme.TEXT_MUTED)
                isSingleLine = true
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(0, dp(MarsTheme.SPACE_XS_DP), 0, 0)
            })
        }
        row.addView(texts, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(12) })
        row.addView(ImageView(this).apply {
            setImageDrawable(ContextCompat.getDrawable(this@HomeActivity, R.drawable.ic_arrow_forward))
            imageTintList = android.content.res.ColorStateList.valueOf(MarsTheme.TEXT_MUTED)
        }, LinearLayout.LayoutParams(dp(18), dp(18)))
        return row.apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(4) } }
    }

    private fun renderSections() {
        val dp = { v: Int -> MarsTheme.dp(this, v) }
        sectionsGrid.removeAllViews()
        val sections = AppSectionsPolicy.sections
        val reduced = isReducedMotion()
        var index = 0
        var row: LinearLayout? = null
        sections.forEach { dest ->
            if (index % 2 == 0) {
                row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply {
                        bottomMargin = dp(MarsTheme.SPACE_SM_DP)
                    }
                }
                sectionsGrid.addView(row)
            }
            val tile = buildSectionTile(dest)
            // Staggered появление: каждая следующая плитка чуть позже (reduced motion → без задержки).
            if (!reduced) {
                tile.alpha = 0f
                tile.translationY = dp(10).toFloat()
                tile.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setStartDelay((index * 40L).coerceAtMost(400L))
                    .setDuration(MarsMotion.baseMs.toLong())
                    .start()
            }
            row!!.addView(tile, LinearLayout.LayoutParams(0, dp(TILE_HEIGHT_DP), 1f).apply {
                if (index % 2 == 1) marginStart = dp(MarsTheme.SPACE_MD_DP)
            })
            index++
        }
    }

    private fun buildSectionTile(dest: AppDestination): View {
        val dp = { v: Int -> MarsTheme.dp(this, v) }
        val iconRes = resources.getIdentifier(AppSectionsPolicy.iconKeyFor(dest), "drawable", packageName)
            .takeIf { it != 0 } ?: R.drawable.mars_planet
        val tile = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            // TOP, а не CENTER: при центрировании плитка с подписью сдвигает
            // иконку и заголовок вверх относительно соседки без подписи, и
            // иконки в ряду оказываются на разной высоте (замер: «Чат» выше
            // «Локально» на половину строки подписи).
            gravity = Gravity.CENTER_HORIZONTAL or Gravity.TOP
            background = MarsTheme.clickableCard(this@HomeActivity, MarsTheme.SURFACE,
                radiusDp = MarsTheme.RADIUS_PANEL_DP, strokeColor = MarsTheme.BORDER_SUBTLE)
            setPadding(dp(MarsTheme.SPACE_MD_DP), dp(MarsTheme.SPACE_SM_DP),
                dp(MarsTheme.SPACE_MD_DP), dp(MarsTheme.SPACE_SM_DP))
            isClickable = true
            isFocusable = true
            contentDescription = dest.title
            setOnClickListener { openSection(dest) }
        }
        // Плитки в одном ряду обязаны быть одной высоты: layoutParams с фиксированной
        // высотой задаёт renderSections(). До правки высота не задавалась вовсе, и
        // плитка с подписью (чат/проекты) вырастала на 17 dp выше соседки.
        tile.addView(ImageView(this).apply {
            setImageDrawable(ContextCompat.getDrawable(this@HomeActivity, iconRes))
            imageTintList = android.content.res.ColorStateList.valueOf(MarsTheme.TEXT_EM)
        }, LinearLayout.LayoutParams(dp(22), dp(22)))
        tile.addView(TextView(this).apply {
            text = dest.title
            textSize = MarsTheme.TEXT_LABEL_SP
            setTextColor(MarsTheme.TEXT)
            isSingleLine = true
            ellipsize = android.text.TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
            setPadding(0, dp(MarsTheme.SPACE_SM_DP), 0, 0)
        })
        val subtitle = when (dest) {
            AppDestination.PROJECTS -> HomeHubPolicy.projectsSubtitle(healthyServices, totalServices)
            AppDestination.MUSIC -> HomeHubPolicy.musicTileSubtitle(MarsMusicPlayer.currentTrack, remoteSession)
            AppDestination.CHAT -> sessions.firstOrNull()?.title
            else -> null
        }
        if (subtitle != null) {
            tile.addView(TextView(this).apply {
                text = subtitle
                textSize = MarsTheme.TEXT_CAPTION_SP
                setTextColor(MarsTheme.TEXT_MUTED)
                isSingleLine = true
                // Без ellipsize подпись обрывалась посреди слова и упиралась в
                // край карточки («[Workspace::v1: /root/workspac»).
                ellipsize = android.text.TextUtils.TruncateAt.END
                gravity = Gravity.CENTER
                setPadding(0, dp(MarsTheme.SPACE_XS_DP), 0, 0)
            })
        }
        return tile
    }

    // --- Действия -------------------------------------------------------------------------------

    private fun onNowCardClick(action: HomeAction) {
        when (action) {
            is HomeAction.OpenChat -> {
                val target = if (action.sessionId == ChatActivity.NEW_CHAT_NAV_KEY) {
                    AppNavIntents.chatIntent(this)
                } else {
                    AppNavIntents.openSessionIntent(this, action.sessionId)
                }
                startActivity(target)
            }
            is HomeAction.OpenSection -> openSection(action.destination)
            HomeAction.TogglePlayback -> MarsMusicPlayer.togglePlay()
        }
    }

    private fun openSection(dest: AppDestination) {
        if (dest == AppDestination.CHAT) {
            startActivity(AppNavIntents.sessionListIntent(this))
            return
        }
        startActivity(AppNavIntents.sectionIntent(this, dest, sessions.firstOrNull()?.id))
    }

    private fun handleDeepLink(incoming: Intent?) {
        val raw = incoming?.data?.toString() ?: return
        val link = AppDeepLink.parse(raw) ?: return
        AppNavIntents.deepLinkIntents(this, link).forEach { startActivity(it) }
    }

    private fun dp(v: Int) = MarsTheme.dp(this, v)

    private fun isReducedMotion(): Boolean = MotionPolicy.isReducedMotion(
        android.provider.Settings.Global.getFloat(
            contentResolver,
            android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        )
    )

    companion object {
        private const val METRICS_URL = "https://marscore.ru/dashboard/api/metrics"
        private const val PROJECTS_PREFS = "mars_projects_offline"

        /**
         * Высота плитки раздела. Фиксирована, чтобы плитки в ряду были одной
         * высоты независимо от наличия подписи: до правки плитка с подписью
         * вырастала на 17 dp выше соседки и ряд выглядел косым.
         *
         * 88, а не 96: при 96 сетка из шести рядов упиралась в FAB и кнопка
         * перекрывала угол «Настроек» на 21 dp (замер на 411×870 dp).
         */
        private const val TILE_HEIGHT_DP = 88

        /** Воздух между последним рядом и FAB (кнопка живёт поверх контента). */
        private const val FAB_CLEARANCE_DP = 24

        /** Высота нижнего бара быстрых переходов (совпадает с BottomNavBar). */
        private const val NAV_BAR_HEIGHT_DP = 56

        /** id прокручиваемого контента: нужен для возврата наверх с вкладки «Главная». */
        private const val SCROLL_ID = 0x4D415253 // "MARS"
    }
}
