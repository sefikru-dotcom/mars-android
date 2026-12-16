package ru.mars.mobile

import ru.mars.ui.MarsGradients
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import ru.mars.network.api.MarsApi
import ru.mars.network.cache.ProjectsOfflineCache
import ru.mars.network.cache.SharedPreferencesKeyValueStore
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * «Проекты» — хаб управления, а не одна лента карточек.
 *
 * Экран собран из трёх рабочих вкладок ([ProjectsTab]) на общем shell разделов
 * ([SectionScaffold]): 3D-обои Марса, safe-area и шапка остаются едиными со
 * всем приложением.
 * - **Обзор** ([ProjectsOverviewSection]): сводка здоровья, «требует
 *   внимания», закреплённые проекты;
 * - **Проекты** ([ProjectsCatalogSection]): каталог сервисов и NFC-меток с
 *   поиском, фильтрами и закреплением;
 * - **Инфраструктура** ([ProjectsInfraSection]): серверы, VPN, туннели,
 *   бэкапы, алерты и журнал рестартов.
 *
 * Данные — один запрос `/dashboard/api/metrics` (тот же, что рисует веб-версию),
 * разбор — [ProjectsMetricsParser] и [DashboardProjectsParser]. Лестница
 * «сеть → снимок → вшитый фолбэк» сохранена без изменения семантики: сбой сети
 * НЕ затирает показанный снимок, а вшитый список остаётся окончательным
 * фолбэком [ProjectsListPolicy].
 *
 * Состояние каталога (запрос, фильтр, закрепление) хранится в prefs и входит в
 * logout-cleanup ([AuthExitStores]).
 */
class ProjectsActivity : ComponentActivity() {

    private lateinit var scaffold: SectionScaffold.Parts

    /** Контейнер активной вкладки. */
    private lateinit var tabHost: LinearLayout

    /** Полоса вкладок «Обзор · Проекты · Инфраструктура». */
    private lateinit var tabsBar: LinearLayout

    private val updated: TextView get() = scaffold.statusLine
    private val progress: View get() = scaffold.progress

    private var loading = false
    private var refreshJob: Job? = null

    /** На экране сейчас данные из кэша (сбой сети их не затирает, лишь добавляет бейдж). */
    private var cacheShown = false

    /** Активная вкладка хаба. */
    private var activeTab: ProjectsTab = ProjectsTab.OVERVIEW

    /** Последний разобранный ответ дашборда (null — данных ещё нет). */
    private var metrics: ParsedMetrics? = null

    /** Проекты из последнего ответа дашборда. */
    private var dashProjects: List<DashboardProject> = emptyList()

    /** Сколько проектов сейчас на экране (для offline-строки). */
    private var projectsShown = 0

    /** Состояние каталога: сохраняется между запусками. */
    private var catalogState = ProjectsCatalogState()

    /**
     * Офлайн-кэш сырого JSON метрик (core-network): мгновенный показ при старте,
     * фоновый HTTP обновляет снимок; при сбое сети остаёмся на кэше с бейджем
     * «Кэш (N мин назад)» (политика [OfflineCacheUiPolicy]).
     */
    private val offlineCache by lazy {
        ProjectsOfflineCache(
            SharedPreferencesKeyValueStore(
                getSharedPreferences(PROJECTS_OFFLINE_PREFS, Context.MODE_PRIVATE),
            ),
        )
    }

    /** Хранилище состояния каталога (запрос/фильтр/закрепление). */
    private val catalogPrefs by lazy {
        getSharedPreferences(PROJECTS_CATALOG_PREFS, Context.MODE_PRIVATE)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        catalogState = loadCatalogState()
        setContentView(buildView())
        // Один источник: метрики и проекты приходят в одном ответе дашборда.
        showCachedMetrics()
        loadMetrics()
        refreshJob = lifecycleScope.launch {
            while (isActive) {
                delay(25_000)
                loadMetrics()
            }
        }
    }

    override fun onDestroy() {
        refreshJob?.cancel()
        super.onDestroy()
    }

    private fun buildView(): View {
        scaffold = SectionScaffold.create(
            this,
            "Проекты",
            onRefresh = {
                loadMetrics()
            },
            bottomBar = { root -> NavBarNavigation.attach(this, root, AppDestination.PROJECTS) },
        )

        updated.visibility = View.VISIBLE
        updated.text = "Загрузка метрик…"
        updated.setTextColor(MarsTheme.TEXT_MUTED)

        tabsBar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        tabHost = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(tabsBar, ViewGroup.LayoutParams(-1, -2))
            addView(tabHost, ViewGroup.LayoutParams(-1, -2))
        }
        scaffold.content.addView(
            ScrollView(this).apply {
                addView(content, ViewGroup.LayoutParams(-1, -2))
                isFillViewport = true
            },
            LinearLayout.LayoutParams(-1, 0, 1f)
        )
        renderTabs()
        return scaffold.root
    }

    /** Полоса вкладок: три равные цели, активная подчёркнута акцентом. */
    private fun renderTabs() {
        tabsBar.removeAllViews()
        ProjectsHubPolicy.tabs.forEach { tab ->
            val selected = tab == activeTab
            val badge = if (tab == ProjectsTab.PROJECTS) ProjectsHubPolicy.projectsTabBadge(dashProjects) else 0
            val cell = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                minimumHeight = MarsTheme.dp(this@ProjectsActivity, 48)
                contentDescription = tab.label + if (badge > 0) ", требуют внимания: $badge" else ""
                setOnClickListener { selectTab(tab) }
                setPadding(0, MarsTheme.dp(this@ProjectsActivity, 10), 0, 0)
            }
            val labelRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                addView(TextView(this@ProjectsActivity).apply {
                    text = tab.label
                    textSize = MarsTheme.TEXT_BODY_SP
                    typeface = if (selected) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                    setTextColor(if (selected) MarsTheme.TEXT_STRONG else MarsTheme.TEXT_MUTED)
                    // Волна 36-A: таб не должен упираться в край без ellipsize
                    // («Инфраструктура» на узком экране).
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                }, LinearLayout.LayoutParams(-2, ViewGroup.LayoutParams.WRAP_CONTENT))
                if (badge > 0) {
                    addView(TextView(this@ProjectsActivity).apply {
                        text = badge.toString()
                        textSize = MarsTheme.TEXT_CAPTION_SP
                        typeface = Typeface.DEFAULT_BOLD
                        gravity = Gravity.CENTER
                        setTextColor(MarsTheme.STATUS_ERROR)
                        setPadding(MarsTheme.dp(this@ProjectsActivity, 6), 0, MarsTheme.dp(this@ProjectsActivity, 6), 0)
                        background = MarsTheme.pill(
                            this@ProjectsActivity,
                            MarsGradients.withAlpha(MarsTheme.STATUS_ERROR, 0x26),
                            MarsGradients.withAlpha(MarsTheme.STATUS_ERROR, 0x4d),
                        )
                    }, LinearLayout.LayoutParams(-2, MarsTheme.dp(this@ProjectsActivity, 18)).apply {
                        marginStart = MarsTheme.dp(this@ProjectsActivity, 6)
                    })
                }
            }
            cell.addView(labelRow, LinearLayout.LayoutParams(-2, ViewGroup.LayoutParams.WRAP_CONTENT))
            // Волна 36-A: индикатор активного таба — шириной по labelRow (текст + бейдж),
            // а не по всей ячейке: раньше полоса шире слова начиналась левее текста.
            cell.addView(View(this@ProjectsActivity).apply {
                setBackgroundColor(if (selected) MarsTheme.ACCENT else android.graphics.Color.TRANSPARENT)
            }, LinearLayout.LayoutParams(-2, MarsTheme.dp(this@ProjectsActivity, 2)).apply {
                topMargin = MarsTheme.dp(this@ProjectsActivity, 8)
            })
            tabsBar.addView(cell, LinearLayout.LayoutParams(0, -2, 1f))
        }
    }

    /** Переключение вкладки: только перерисовка, без сети. */
    private fun selectTab(tab: ProjectsTab) {
        if (tab == activeTab) return
        activeTab = tab
        renderTabs()
        renderActiveTab()
    }

    /** Рисует активную вкладку из текущих данных. */
    private fun renderActiveTab() {
        tabHost.removeAllViews()
        val view = when (activeTab) {
            ProjectsTab.OVERVIEW -> buildOverviewTab()
            ProjectsTab.PROJECTS -> buildCatalogTab()
            ProjectsTab.INFRA -> buildInfraTab()
        }
        tabHost.addView(view, ViewGroup.LayoutParams(-1, -2))
    }

    private fun loadMetrics() {
        if (loading || isFinishing) return
        loading = true
        progress.visibility = View.VISIBLE
        if (!cacheShown) updated.text = "Обновление…"
        lifecycleScope.launch {
            val raw = withContext(Dispatchers.IO) { runCatching { fetch() }.getOrNull() }
            loading = false
            progress.visibility = View.GONE
            if (raw == null) {
                onFetchFailure()
            } else {
                offlineCache.saveProjectsJson(raw)
                renderLive(raw)
            }
        }
    }

    /** Сеть отработала: LIVE-рендер свежего JSON (кэш уже сохранён вызывающим). */
    private fun renderLive(raw: String) {
        val data = runCatching { JSONObject(raw) }.getOrNull()
        if (data == null) {
            onFetchFailure()
            return
        }
        cacheShown = false
        render(data)
        // Проекты — из ТОГО ЖЕ ответа: список совпадает с веб-вкладкой «Проекты».
        // Сбой сети ниже отрисует пригодный снимок, а не вшитый список.
        dashProjects = renderProjectSection(
            live = DashboardProjectsParser.parse(data),
            cached = null,
            savedAtMs = null,
        )
        renderTabs()
        renderActiveTab()
    }

    /**
     * Сбой сети: если кэш пригоден, показываем снимок с бейджем возраста — сбой
     * не затирает то, что уже видел человек. Иначе — честный фолбэк: проекты из
     * вшитого списка с предупреждающим бейджем.
     */
    private fun onFetchFailure() {
        val decision = decisionFor(OfflineFetchState.FAILURE)
        if (decision.showCachedContent) {
            if (!cacheShown) renderCachedContent()
            if (cacheShown) {
                updated.text = listOfNotNull(decision.badgeText, decision.bannerText)
                    .joinToString("  ·  ")
                updated.setTextColor(MarsTheme.STATUS_WARNING)
                return
            }
        }
        cacheShown = false
        renderFallback()
    }

    /** Мгновенный показ кэшированного JSON при старте экрана (до ответа сети). */
    private fun showCachedMetrics() {
        val decision = decisionFor(OfflineFetchState.PENDING)
        if (!decision.showCachedContent) return
        renderCachedContent()
        if (cacheShown) {
            updated.text = decision.badgeText ?: ""
            updated.setTextColor(MarsTheme.TEXT_MUTED)
        }
    }

    /** Рендер содержимого из кэша; cacheShown=false, если JSON битый или пустой. */
    private fun renderCachedContent() {
        val json = offlineCache.loadProjectsJson()
        val data = json?.let { runCatching { JSONObject(it) }.getOrNull() }
        if (data == null) {
            cacheShown = false
            return
        }
        val parsed = ProjectsMetricsParser.parse(data)
        metrics = parsed
        // Проекты живут в том же ответе, что и метрики: снимок даёт список без
        // отдельного запроса — секция показывает его с бейджем возраста.
        dashProjects = renderProjectSection(
            live = null,
            cached = DashboardProjectsParser.parse(data),
            savedAtMs = offlineCache.getSavedTimestamp(),
        )
        cacheShown = parsed.services.isNotEmpty() || dashProjects.isNotEmpty() || parsed.hosts.isNotEmpty()
        if (!cacheShown) {
            metrics = null
            dashProjects = emptyList()
            return
        }
        renderTabs()
        renderActiveTab()
    }

    /**
     * Список проектов по решению [ProjectsListPolicy] (через [ProjectsHubPolicy.resolveProjects]).
     *
     * @param live проекты свежего ответа дашборда; null — сети не было/сбой.
     * @param cached проекты последнего снимка; null — снимка нет.
     * @param savedAtMs момент сохранения снимка (для бейджа возраста).
     */
    private fun renderProjectSection(
        live: List<DashboardProject>?,
        cached: List<DashboardProject>?,
        savedAtMs: Long?,
    ): List<DashboardProject> {
        val resolution = ProjectsHubPolicy.resolveProjects(
            live = live,
            cached = cached,
            savedAtMs = savedAtMs,
            nowMs = System.currentTimeMillis(),
            staticProjects = MarsProjects.all,
        )
        projectsShown = resolution.projects.size
        return resolution.projects
    }

    /** Тон бейджа секции → цвет темы. */
    internal fun toneColor(tone: ProjectsListTone): Int = when (tone) {
        ProjectsListTone.OK -> MarsTheme.STATUS_ONLINE
        ProjectsListTone.NEUTRAL -> MarsTheme.TEXT_MUTED
        ProjectsListTone.WARNING -> MarsTheme.STATUS_WARNING
    }

    /** Решение политики свежести по фактам: фаза запроса + возраст снимка в кэше. */
    private fun decisionFor(state: OfflineFetchState): OfflineUiDecision =
        OfflineCacheUiPolicy.evaluate(
            surface = MobileOfflineSurface.PROJECTS,
            fetchState = state,
            livePayloadEmpty = false,
            snapshotTakenAtMs = offlineCache.getSavedTimestamp(),
            nowMs = System.currentTimeMillis(),
        )

    private fun fetch(): String {
        val c = URL(METRICS_URL).openConnection() as HttpURLConnection
        return try {
            c.connectTimeout = 8000
            c.readTimeout = 10000
            c.requestMethod = "GET"
            c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    private fun render(data: JSONObject) {
        val parsed = ProjectsMetricsParser.parse(data)
        metrics = parsed
        val summary = ProjectsSummary.of(parsed.services)
        updated.text = ProjectsSummary.statusLine(summary, freshnessOf(parsed.timestamp))
        updated.visibility = View.VISIBLE
        updated.setTextColor(if (summary.hasOffline) MarsTheme.STATUS_WARNING else MarsTheme.TEXT_MUTED)
        if (parsed.services.isEmpty() && parsed.hosts.isEmpty() && dashProjects.isEmpty()) {
            renderFallback()
        }
    }

    /**
     * Честная свежесть данных: «ts» ответа (когда метрики сняты) плюс давность
     * «N мин назад»; время запроса — только фолбэк, когда в ответе нет «ts».
     */
    private fun freshnessOf(ts: String): String = ProjectsSummary.freshnessText(
        dataTs = ts,
        ageText = MetricsTimestamp.ageText(ts, System.currentTimeMillis()),
        clock = clock(),
    )

    private fun renderFallback() {
        // Вшитый [MarsProjects.all] не рисуется в обход политики: он — окончательный
        // фолбэк списка проектов, а не содержимое экрана при живых метриках.
        val shown = if (projectsShown > 0) projectsShown else MarsProjects.all.size
        updated.text = ProjectsSummary.offlineLine(shown)
        updated.visibility = View.VISIBLE
        updated.setTextColor(MarsTheme.STATUS_WARNING)
        metrics = null
        if (dashProjects.isEmpty()) {
            dashProjects = renderProjectSection(live = null, cached = null, savedAtMs = null)
        }
        // Волна 42: фолбэк меняет данные экрана — значит вкладку и полосу табов
        // надо перестроить. Без этого холодный старт без сети оставлял экран
        // пустым: вкладка собиралась в buildView() по пустым dashProjects, а
        // статус-строка уже сообщала «проектов: 5».
        renderTabs()
        renderActiveTab()
    }

    // --- Контракт секций: данные и действия ------------------------------------------------

    /** Метрики последнего ответа (null — данных ещё нет или фолбэк). */
    internal fun hubMetrics(): ParsedMetrics? = metrics

    /** Проекты последнего ответа. */
    internal fun hubProjects(): List<DashboardProject> = dashProjects

    /** Текущее состояние каталога. */
    internal fun hubCatalog(): ProjectsCatalogState = catalogState

    /**
     * Применяет новое состояние каталога: сохраняет в prefs и перерисовывает
     * активную вкладку. Сеть не трогает — фильтр работает по уже полученным данным.
     */
    internal fun applyCatalog(next: ProjectsCatalogState) {
        val reconciled = ProjectsHubPolicy.reconcilePinned(next.pinned, dashProjects)
        catalogState = if (reconciled != null) next.copy(pinned = reconciled) else next
        saveCatalogState(catalogState)
        renderActiveTab()
    }

    /** Открывает адрес проекта во внешнем браузере; битый URL не роняет экран. */
    internal fun openProjectUrl(url: String) {
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
            .onFailure {
                android.widget.Toast.makeText(this, "Не удалось открыть $url", android.widget.Toast.LENGTH_SHORT).show()
            }
    }

    /** Открывает полноэкранную карточку проекта. */
    internal fun openProjectDetail(project: DashboardProject) {
        startActivity(ProjectsDetailActivity.intent(this, project))
    }

    // --- Состояние каталога ----------------------------------------------------------------

    private fun loadCatalogState(): ProjectsCatalogState {
        val pinned = catalogPrefs.getStringSet(KEY_PINNED, emptySet()).orEmpty()
        val filter = ProjectsFilter.entries
            .firstOrNull { it.name == catalogPrefs.getString(KEY_FILTER, null) }
            ?: ProjectsFilter.ALL
        return ProjectsCatalogState(
            query = catalogPrefs.getString(KEY_QUERY, "").orEmpty(),
            filter = filter,
            pinned = pinned,
        )
    }

    private fun saveCatalogState(state: ProjectsCatalogState) {
        catalogPrefs.edit()
            .putString(KEY_QUERY, state.query)
            .putString(KEY_FILTER, state.filter.name)
            .putStringSet(KEY_PINNED, state.pinned)
            .apply()
    }

    private fun clock() = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())

    companion object {
        private val METRICS_URL: String get() = MarsApi.BASE_URL + "/dashboard/api/metrics"
        /** Приватный prefs-файл офлайн-кэша метрик и проектов (входит в logout-cleanup). */
        private const val PROJECTS_OFFLINE_PREFS = "mars_projects_offline"
        /** Состояние каталога: запрос, фильтр, закреплённые проекты. */
        internal const val PROJECTS_CATALOG_PREFS = "mars_projects_catalog"
        private const val KEY_QUERY = "query"
        private const val KEY_FILTER = "filter"
        private const val KEY_PINNED = "pinned"
        /** Бейджи, означающие работающий проект (статусы дашборда + вшитый фолбэк). */
        private val ACTIVE_STATUSES = ProjectsListPolicy.ACTIVE_STATUSES
    }
}
