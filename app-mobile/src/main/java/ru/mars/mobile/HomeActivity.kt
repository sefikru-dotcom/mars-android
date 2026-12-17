package ru.mars.mobile

import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import ru.mars.network.api.MarsApi
import ru.mars.network.cache.ProjectsOfflineCache
import ru.mars.network.cache.SharedPreferencesKeyValueStore
import ru.mars.network.credential.AndroidKeyStoreCredentialStore
import ru.mars.network.model.MusicTrack
import ru.mars.network.model.SessionItem
import ru.mars.network.repository.SessionListOutcome
import ru.mars.network.repository.SessionRepository

/**
 * Главный экран — «живой хаб» (волна 38, переделка под владельца).
 *
 * Порядок блоков сверху вниз: Чат (крупный, первый) → Проекты → Музыка →
 * Хост (в самом низу). Блоки «Сервер» и «Бэкапы» убраны как мусор, сетка
 * плиток разделов удалена целиком — сами разделы живут в нижнем баре и на
 * экране «Ещё». Карточка «Сейчас» ([HomeHubPolicy]) убрана: она дублировала
 * новый блок «Чат» (тот же живой ход + последний диалог), дубль удалён.
 *
 * Каждый блок строит своя чистая политика ([HomeChatPolicy],
 * [HomeProjectsPolicy], [HomeBlocksPolicy]) — без Android, покрыта
 * JVM-тестами; экран только раскладывает готовые снимки в карточки
 * [MarsTheme]. Музыкальный блок — [HomeStatusBlocks.buildMusicBlock].
 */
class HomeActivity : ComponentActivity() {

    private lateinit var store: AndroidKeyStoreCredentialStore
    private lateinit var blocksBox: LinearLayout
    /** Прокрутка контента: нужна вкладке «Главная» для возврата наверх. */
    private var scrollView: ScrollView? = null
    /** Парсованные метрики дашборда для блока «Хост». */
    private var hostVitals: HomeBlocksPolicy.HostVitals? = null
    /** Каталог проектов дашборда для блока «Проекты». */
    private var dashboardProjects: List<DashboardProject> = emptyList()

    private var sessions: List<SessionItem> = emptyList()
    /**
     * Факт загрузки списка диалогов для блока «Чат».
     *
     * [SessionRepository.getSessions] на неудачном HTTP возвращает ПУСТОЙ список,
     * а не исключение, поэтому без этого поля главная в офлайне утверждала бы
     * «Диалогов пока нет», хотя список вообще не загружался.
     */
    private var sessionsLoadState: HomeChatPolicy.LoadState = HomeChatPolicy.LoadState.LOADING
    /** Последний снимок remote-сессии Mars Connect (обновляется наблюдателем). */
    private var remoteSession: RemoteSessionView = RemoteSessionView()

    private var loadSessionsJob: Job? = null
    private var loadMetricsJob: Job? = null

    private val musicListener = object : MarsMusicPlayer.MarsMusicListener {
        override fun onStateChanged(track: MusicTrack?, isPlaying: Boolean) = rerender()
        override fun onProgress(currentMs: Int, totalMs: Int) {}
    }

    /**
     * Снимок сессии приходит с потока OkHttp ([MusicSession.publish] из кадра сервера),
     * а `rerender()` строит View — значит переключение на главный поток обязательно.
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
            // Уход на экран входа — тоже переход: общий ритм, иначе он один во всём
            // клиенте щёлкал бы системной анимацией.
            ScreenTransitions.start(this, Intent(this, MainActivity::class.java))
            finish()
            return
        }
        refreshAll()
    }

    /**
     * Подписки живут ровно столько, сколько экран виден: иначе хаб перерисовывал
     * бы блоки по каждому кадру сервера, пока пользователь уже в чате.
     */
    override fun onStart() {
        super.onStart()
        MusicSession.addObserver(sessionObserver)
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
        // Корень БЕЗ боковых полей (волна 39): бар внизу обязан идти во всю
        // ширину, как на остальных экранах. Когда бар лежал в корне с полями
        // GUTTER, он был на 32dp уже контента — это и читалось как «обрезанный».
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(MarsTheme.SCREEN_VEIL)
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(MarsTheme.GUTTER_DP), dp(MarsTheme.SPACE_SM_DP),
                dp(MarsTheme.GUTTER_DP), dp(MarsTheme.SPACE_MD_DP))
        }
        ViewCompat.setOnApplyWindowInsetsListener(column) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(dp(MarsTheme.GUTTER_DP), bars.top + dp(MarsTheme.SPACE_SM_DP),
                dp(MarsTheme.GUTTER_DP), dp(MarsTheme.SPACE_MD_DP))
            insets
        }
        ViewCompat.requestApplyInsets(column)
        root.addView(column, LinearLayout.LayoutParams(-1, 0, 1f))

        // Шапка: только бренд. Строка живого статуса не нужна — состояние несёт
        // блок «Чат» (число диалогов и живой ход в своей шапке).
        val header = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(MarsTheme.SPACE_MD_DP))
        }
        header.addView(TextView(this).apply {
            text = "МАРС"
            textSize = MarsTheme.TEXT_HEADLINE_SP
            setTextColor(MarsTheme.TEXT_STRONG)
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.08f
        }, LinearLayout.LayoutParams(0, -2, 1f))
        column.addView(header)

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        scrollView = scroll
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        // Живые блоки в итоговом порядке владельца: Чат → Проекты → Музыка → Хост.
        blocksBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(blocksBox)
        // Нижний отступ под FAB: без него кнопка наезжает на последний блок.
        content.addView(View(this), LinearLayout.LayoutParams(1, dp(FAB_CLEARANCE_DP)))

        // FAB «Новый чат» поверх контента.
        val fabBox = FrameLayout(this)
        val fab = MarsTheme.circleIconButton(
            this, R.drawable.ic_add, "Новый чат",
            bg = MarsTheme.ACCENT, iconTint = MarsTheme.TEXT_STRONG, sizeDp = 56,
            strokeColor = MarsTheme.ACCENT_BORDER,
        ).apply {
            setOnClickListener { ScreenTransitions.start(this@HomeActivity, AppNavIntents.chatIntent(this@HomeActivity)) }
        }
        fabBox.addView(fab, FrameLayout.LayoutParams(dp(56), dp(56), Gravity.BOTTOM or Gravity.END).apply {
            bottomMargin = dp(MarsTheme.SPACE_SM_DP)
        })

        val body = FrameLayout(this)
        body.addView(scroll.apply { addView(content) }, FrameLayout.LayoutParams(-1, -1))
        body.addView(fabBox, FrameLayout.LayoutParams(-1, -1))
        column.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))

        // Единый нижний бар всех экранов; «Ещё» ведёт на MoreActivity.
        NavBarNavigation.attach(
            this, root as ViewGroup, section = null,
            reselect = NavBarNavigation.Reselect.SCROLL_TOP,
            onScrollTop = { scrollTop() },
        )
        return root
    }

    /** Прокрутка главной к началу: повторный тап по активной вкладке. */
    private fun scrollTop() {
        scrollView?.smoothScrollTo(0, 0)
    }

    // --- Данные ---------------------------------------------------------------------------------

    private fun refreshAll() {
        loadSessions()
        loadMetrics()
    }

    private fun loadSessions() {
        val c = store.read() ?: return
        loadSessionsJob?.cancel()
        sessionsLoadState = HomeChatPolicy.LoadState.LOADING
        loadSessionsJob = lifecycleScope.launch {
            // Волна 42: исход загрузки различается явно ([SessionListOutcome]).
            // `getSessions` на сбой сети отдаёт пустой список, и главная в офлайне
            // утверждала «Диалогов пока нет», хотя данных не получали вовсе.
            val outcome = withContext(Dispatchers.IO) {
                runCatching { SessionRepository().loadSessions(ChatActivity.BASE_URL, c) }
            }
            val loaded = outcome.getOrNull()
            // HTTP 401 — это не «нет связи», а «токен не принят сервером». Без этого
            // различения хаб с мёртвым credential навсегда писал «Нет связи» и не
            // показывал пути к входу: пользователь оставался заперт в нерабочем экране.
            if (loaded is SessionListOutcome.Failed && loaded.httpCode == 401) {
                requestReauthentication("Токен не принят сервером. Войдите снова.")
                return@launch
            }
            sessionsLoadState = if (loaded is SessionListOutcome.Loaded) {
                HomeChatPolicy.LoadState.LOADED
            } else {
                HomeChatPolicy.LoadState.FAILED
            }
            sessions = (loaded as? SessionListOutcome.Loaded)?.sessions.orEmpty()
            rerender()
        }
    }

    /**
     * Мёртвый credential: очищает локальные данные и уводит на экран входа с пояснением.
     *
     * Тот же порядок, что у [ChatActivity] при отказе сервера: сначала чистка черновиков
     * и кэшей (новая авторизация не должна видеть прежних), затем очистка хранилища
     * credential и переход в [MainActivity] с уведомлением.
     */
    private fun requestReauthentication(notice: String) {
        AuthExitStores.cleanup(this).run()
        runCatching { store.clear() }
        startActivity(
            Intent(this, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_AUTH_NOTICE, notice)
        )
        finish()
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
                if (json != null) {
                    // Сырые метрики разбираются чистыми политиками: экран только
                    // раскладывает готовые снимки в карточки.
                    hostVitals = runCatching { HomeBlocksPolicy.parseHostVitals(json) }.getOrNull()
                    dashboardProjects = runCatching { DashboardProjectsParser.parse(json) }.getOrDefault(emptyList())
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
        renderBlocks()
    }

    /**
     * Подпись последнего отрисованного состояния блоков: `null` — экран ещё не рисовал.
     *
     * Хаб живёт дольше одного показа: `onResume` и колбэки музыки приходят пачками, а
     * `renderBlocks()` снимает и заново строит четыре карточки. Пока данные те же,
     * пересборка — чистая трата бюджета кадра, и попадает она ровно в переход («ушёл в
     * раздел — вернулся»), потому что `onResume` вызывается вместе с анимацией окна.
     */
    private var blocksFingerprint: String? = null

    /**
     * Живые блоки в итоговом порядке владельца: Чат → Проекты → Музыка → Хост.
     *
     * Блок показывается только при наличии данных, кроме музыки: она рисуется
     * всегда, потому что «ничего не играет» — тоже информация и точка входа.
     */
    private fun renderBlocks() {
        // Отпечаток считается по тем же значениям, что принимает рендер: изменилось
        // что-то видимое — пересобираем, нет — оставляем живое дерево на месте.
        // Первый вызов всегда проходит (`blocksFingerprint == null`).
        val next = HomeBlocksFingerprint.of(
            sessions = sessions,
            projects = dashboardProjects,
            vitals = hostVitals,
            track = MarsMusicPlayer.currentTrack,
            isPlaying = MarsMusicPlayer.isPlaying,
            remote = remoteSession,
        )
        if (!HomeBlocksFingerprint.shouldRebuild(blocksFingerprint, next)) return
        blocksFingerprint = next
        blocksBox.removeAllViews()
        blocksBox.addView(HomeChatSection.run {
            buildChatBlock(
                HomeChatPolicy.block(sessions, loadState = sessionsLoadState),
                // Переходы хаба идут общим ритмом клиента: иначе каждый вход в раздел
                // получает системную анимацию окна со СВОИМ таймингом, и на фоне 260 мс
                // кроссфейда заставки это и читается как «подтормаживает».
                onOpenSession = { id ->
                    ScreenTransitions.start(this@HomeActivity, AppNavIntents.openSessionIntent(this@HomeActivity, id))
                },
                onOpenList = { ScreenTransitions.start(this@HomeActivity, AppNavIntents.sessionListIntent(this@HomeActivity)) },
            )
        })
        if (dashboardProjects.isNotEmpty()) {
            val block = HomeProjectsPolicy.block(dashboardProjects)
            blocksBox.addView(HomeProjectsSection.run {
                buildProjectsBlock(
                    block,
                    projectByKey = dashboardProjects.associateBy { it.key },
                    onOpenProject = { p -> startActivity(ProjectsDetailActivity.intent(this@HomeActivity, p)) },
                )
            })
        }
        // Музыку рисует общий блок главной (HomeStatusBlocks.buildMusicBlock):
        // сигнатура стабильна, тело принадлежит музыкальному блоку.
        blocksBox.addView(HomeStatusBlocks.run {
            buildMusicBlock(MarsMusicPlayer.currentTrack, MarsMusicPlayer.isPlaying, remoteSession)
        })
        hostVitals?.let { blocksBox.addView(HomeBlocksView.run { buildVitalsBlock(it) }) }
    }

    // --- Действия -------------------------------------------------------------------------------

    private fun handleDeepLink(incoming: Intent?) {
        val raw = incoming?.data?.toString() ?: return
        val link = AppDeepLink.parse(raw) ?: return
        // Метаданные: deep-link открывает сразу несколько экранов (раздел → диалог),
        // и каждый переход обязан держать один и тот же ритм клиента.
        AppNavIntents.deepLinkIntents(this, link).forEach { ScreenTransitions.start(this, it) }
    }

    companion object {
        private val METRICS_URL: String get() = MarsApi.BASE_URL + "/dashboard/api/metrics"
        private const val PROJECTS_PREFS = "mars_projects_offline"

        /** Воздух между последним блоком и FAB (кнопка живёт поверх контента). */
        private const val FAB_CLEARANCE_DP = 24
    }
}
