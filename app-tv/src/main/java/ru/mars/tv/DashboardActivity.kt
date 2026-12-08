package ru.mars.tv

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import ru.mars.network.cache.ProjectsOfflineCache
import ru.mars.network.cache.SharedPreferencesKeyValueStore
import ru.mars.network.credential.AndroidKeyStoreCredentialStore
import ru.mars.tv.cron.TvCronActivity
import ru.mars.tv.insights.TvInsightsActivity
import ru.mars.tv.kanban.TvKanbanActivity
import ru.mars.tv.memory.TvMemoryActivity
import ru.mars.tv.profiles.TvProfilesActivity
import ru.mars.tv.projects.HttpTvProjectsGateway
import ru.mars.tv.projects.TvProjectsActivity
import ru.mars.tv.projects.TvProjectsController
import ru.mars.tv.projects.TvProjectsGateway
import ru.mars.tv.projects.TvProjectsMetrics
import ru.mars.tv.projects.TvProjectsSurface
import ru.mars.tv.skills.TvSkillsActivity
import ru.mars.tv.spaces.TvSpacesActivity
import ru.mars.tv.todos.TvTodosActivity
import java.util.Date

/**
 * TV dashboard — the entry screen, and an INFORMATION hub rather than a button grid.
 *
 * Three layers over the navigation grid:
 *
 * - CLOCK HEADER — big HH:mm plus a muted weekday+date line ([TvDashboardClockSpec]
 *   owns the formats); refreshed every 30 s, callbacks removed in onDestroy.
 * - STATUS CARD — live prod metrics (`/dashboard/api/metrics`, refresh every 60 s):
 *   how many services are actually running and how loaded the host is. Wording and
 *   tone are [TvDashboardPolicy]'s; the screen only paints them. Before this wave the
 *   dashboard said nothing about the system, so answering "is everything up?" meant
 *   opening Projects and waiting for its metrics there.
 * - NOW PLAYING PLATE — the global transport ([TvMusicPlayer]) keeps playing across
 *   screens, so the dashboard mirrors it exactly like the chat header mini player
 *   (shared pure rules: [TvMiniPlayerSpec]): visible only while a track is bound,
 *   caption «title · artist», and a D-pad-focusable Play/Pause toggle. The plate joins
 *   the focus grid, and hiding it never drops the focus.
 *
 * Honesty rules that are deliberate, not incidental:
 * - no metrics means the card is GONE — never dashes, never a green "online" badge;
 * - a cached snapshot is labelled as cached, so an old picture cannot pass for live;
 * - "all services running" is said only when every service reports active; an empty
 *   payload is "нет данных", not health.
 *
 * The full breakdown stays on the Projects screen — same parser, same gateway, so the
 * two screens cannot disagree about the same numbers.
 */
class DashboardActivity : AppCompatActivity(), TvProjectsSurface {

    private lateinit var store: AndroidKeyStoreCredentialStore
    private val handler = Handler(Looper.getMainLooper())
    private val clock = object : Runnable {
        override fun run() {
            val now = Date()
            findViewById<TextView>(R.id.time)?.text = TvDashboardClockSpec.timeText(now)
            findViewById<TextView>(R.id.dateLine)?.text = TvDashboardClockSpec.dateText(now)
            handler.postDelayed(this, 30_000L)
        }
    }

    /** Метрики обновляются реже часов: раз в минуту, а не каждые 30 с. */
    private val metricsTick = object : Runnable {
        override fun run() {
            controller?.load()
            handler.postDelayed(this, METRICS_REFRESH_MS)
        }
    }

    private var controller: TvProjectsController? = null
    private var metrics: TvProjectsMetrics? = null

    private lateinit var nowPlayingRow: View
    private lateinit var nowPlayingText: TextView
    private lateinit var nowPlayingToggle: Button
    private lateinit var statusCard: View
    private lateinit var statusServices: TextView
    private lateinit var statusServicesDetail: TextView
    private lateinit var statusHost: TextView

    /**
     * Системная настройка «уменьшить движение»: читается ОДИН раз на экран и передаётся
     * в политику движения ([TvMotionPolicy]) — подъём под фокусом и кроссфейд фона
     * схлопываются в мгновенную смену состояния.
     */
    private val reducedMotion: Boolean by lazy {
        TvMotionPolicy.isReducedMotion(
            Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = AndroidKeyStoreCredentialStore(this)
        // FCM push (волна 4): регистрация токена на сервере при входе на дашборд
        // (credential уже прочитан выше) + запрос POST_NOTIFICATIONS на Android 13+.
        ru.mars.tv.push.TvPushTokenSync.syncNow(this)
        ru.mars.tv.push.TvPushNotifications.ensurePostPermission(this)
        setContentView(R.layout.activity_dashboard)
        TvLiveBackground.attach(this)
        // Resuming the transport from the dashboard toggle needs the application context
        // (audio focus + wake mode live there — same entry the chat/music screens use).
        TvMusicPlayer.attachContext(this)

        statusCard = findViewById(R.id.statusCard)
        statusServices = findViewById(R.id.statusServices)
        statusServicesDetail = findViewById(R.id.statusServicesDetail)
        statusHost = findViewById(R.id.statusHost)
        nowPlayingRow = findViewById(R.id.nowPlayingRow)
        nowPlayingText = findViewById(R.id.nowPlayingText)
        nowPlayingToggle = findViewById(R.id.nowPlayingToggle)
        nowPlayingToggle.setOnClickListener {
            TvMusicPlayer.togglePlayPause()
            renderNowPlaying()
        }
        wireNavigation()
        TvFocusLift.attachAll(
            reducedMotion,
            findViewById(R.id.chatButton),
            findViewById(R.id.projectsButton),
            findViewById(R.id.todosButton),
            findViewById(R.id.musicButton),
            findViewById(R.id.cronButton),
            findViewById(R.id.kanbanButton),
            findViewById(R.id.insightsButton),
            findViewById(R.id.spacesButton),
            findViewById(R.id.profilesButton),
            findViewById(R.id.memoryButton),
            findViewById(R.id.skillsButton),
            findViewById(R.id.settingsButton),
            nowPlayingToggle,
            statusCard,
        )
        // Позиция D-pad помнится между запусками: возврат на дашборд ставит курсор
        // туда, где человек его оставил, а не на первую кнопку. При первом входе —
        // «Чат» как точка старта.
        TvFocusMemory.restore(this.window.decorView, findViewById(R.id.chatButton))
        clock.run()
        setUpMetrics()
    }

    private fun wireNavigation() {
        findViewById<Button>(R.id.chatButton).setOnClickListener {
            TvTransitions.start(this, Intent(this, TvChatActivity::class.java), reducedMotion)
        }
        findViewById<Button>(R.id.projectsButton).setOnClickListener {
            TvTransitions.start(this, Intent(this, TvProjectsActivity::class.java), reducedMotion)
        }
        findViewById<Button>(R.id.todosButton).setOnClickListener {
            TvTransitions.start(this, Intent(this, TvTodosActivity::class.java), reducedMotion)
        }
        findViewById<Button>(R.id.musicButton).setOnClickListener {
            TvTransitions.start(this, Intent(this, TvMusicActivity::class.java), reducedMotion)
        }
        findViewById<Button>(R.id.cronButton).setOnClickListener {
            TvTransitions.start(this, Intent(this, TvCronActivity::class.java), reducedMotion)
        }
        findViewById<Button>(R.id.kanbanButton).setOnClickListener {
            TvTransitions.start(this, Intent(this, TvKanbanActivity::class.java), reducedMotion)
        }
        findViewById<Button>(R.id.insightsButton).setOnClickListener {
            TvTransitions.start(this, Intent(this, TvInsightsActivity::class.java), reducedMotion)
        }
        findViewById<Button>(R.id.spacesButton).setOnClickListener {
            TvTransitions.start(this, Intent(this, TvSpacesActivity::class.java), reducedMotion)
        }
        findViewById<Button>(R.id.profilesButton).setOnClickListener {
            TvTransitions.start(this, Intent(this, TvProfilesActivity::class.java), reducedMotion)
        }
        findViewById<Button>(R.id.memoryButton).setOnClickListener {
            TvTransitions.start(this, Intent(this, TvMemoryActivity::class.java), reducedMotion)
        }
        findViewById<Button>(R.id.skillsButton).setOnClickListener {
            TvTransitions.start(this, Intent(this, TvSkillsActivity::class.java), reducedMotion)
        }
        findViewById<Button>(R.id.settingsButton).setOnClickListener {
            TvTransitions.start(this, Intent(this, TvSettingsActivity::class.java), reducedMotion)
        }
        // Карточка статуса ведёт на полный разбор — тот же экран, что и кнопка «Проекты».
        statusCard.setOnClickListener {
            TvTransitions.start(this, Intent(this, TvProjectsActivity::class.java), reducedMotion)
        }
    }

    // ── Метрики ────────────────────────────────────────────────────────────────

    private fun setUpMetrics() {
        val gateway: TvProjectsGateway = HttpTvProjectsGateway(METRICS_URL)
        val cache = ProjectsOfflineCache(
            SharedPreferencesKeyValueStore(getSharedPreferences(PREFS, Context.MODE_PRIVATE))
        )
        controller = TvProjectsController(this, gateway, cache).also { it.load() }
        handler.postDelayed(metricsTick, METRICS_REFRESH_MS)
    }

    override fun showLoading() {
        // Дашборд НЕ показывает спиннер: карточка статуса вспомогательная, и мигающая
        // загрузка на первом экране хуже, чем честно скрытая карточка.
        if (metrics == null) renderStatus(null)
    }

    override fun showMetrics(
        metrics: TvProjectsMetrics,
        status: TvOfflineCacheStatus,
        badgeText: String?,
    ) {
        this.metrics = metrics
        renderStatus(metrics, status)
    }

    override fun showError(message: String) {
        // Нет данных — карточка скрыта. Ошибку называет экран «Проекты», где человек
        // уже спрашивает «что не так»; красный текст на первом экране читается как
        // поломка самого приложения.
        renderStatus(null)
    }

    private fun renderStatus(
        metrics: TvProjectsMetrics?,
        status: TvOfflineCacheStatus = TvOfflineCacheStatus.LIVE,
    ) {
        if (!TvDashboardPolicy.showServices(metrics)) {
            statusCard.visibility = View.GONE
            // Фокус не должен остаться на скрытой карточке.
            if (statusCard.hasFocus()) findViewById<View>(R.id.chatButton)?.requestFocus()
            return
        }
        statusCard.visibility = View.VISIBLE
        val tally = TvDashboardPolicy.tally(metrics)
        statusServices.text = getString(R.string.tv_dash_services, tally.active, tally.total)
        val label = TvDashboardPolicy.servicesLabel(tally) +
            if (status == TvOfflineCacheStatus.CACHED) CACHED_SUFFIX else ""
        statusServicesDetail.text = label
        statusServicesDetail.setTextColor(
            ContextCompat.getColor(
                this,
                when (TvDashboardPolicy.servicesTone(tally)) {
                    TvDashboardPolicy.Tone.GOOD -> R.color.mars_status_online
                    TvDashboardPolicy.Tone.BAD -> R.color.mars_accent_text
                    TvDashboardPolicy.Tone.NEUTRAL -> R.color.mars_muted_on_glass
                },
            )
        )
        val host = TvDashboardPolicy.hostLine(metrics?.host)
        statusHost.text = host
        statusHost.visibility = if (host.isEmpty()) View.GONE else View.VISIBLE
    }

    // ── Транспорт ──────────────────────────────────────────────────────────────

    /**
     * Mirrors the global transport into the plate (same onResume/onPause slot contract
     * as the chat header — screens are exclusive, the last resumed one owns the mirror).
     */
    override fun onResume() {
        super.onResume()
        TvMusicPlayer.onTransportChanged = { runOnUiThread { renderNowPlaying() } }
        renderNowPlaying()
        // Возврат на дашборд — естественный момент обновить статус: человек пришёл
        // посмотреть, всё ли в порядке, а не ждать минуту до следующего тика.
        controller?.load()
    }

    override fun onPause() {
        TvMusicPlayer.onTransportChanged = null
        // Позиция D-pad сохраняется здесь, а не в onSaveInstanceState: тот нужен для
        // поворота и не переживает полное закрытие приложения.
        TvFocusMemory.save(window.decorView)
        super.onPause()
    }

    /** Plate rendering — every decision (visibility/caption/toggle) is [TvMiniPlayerSpec]'s. */
    private fun renderNowPlaying() {
        val track = TvMusicPlayer.currentTrack
        val visible = TvMiniPlayerSpec.visible(track)
        // Hiding a plate that holds the focus would drop it; the grid recovers it instead.
        if (!visible && nowPlayingToggle.hasFocus()) {
            findViewById<View>(R.id.chatButton)?.requestFocus()
        }
        nowPlayingRow.visibility = if (visible) View.VISIBLE else View.GONE
        if (!visible) return
        nowPlayingText.text = TvMiniPlayerSpec.line(track)
        val playing = TvMusicPlayer.isPlaying
        nowPlayingToggle.text = TvMiniPlayerSpec.toggleLabel(playing)
        nowPlayingToggle.setCompoundDrawablesRelativeWithIntrinsicBounds(
            if (playing) R.drawable.ic_pause else R.drawable.ic_play, 0, 0, 0)
        nowPlayingToggle.compoundDrawableTintList =
            ContextCompat.getColorStateList(this, R.color.icon_focus_tint)
    }

    override fun onDestroy() {
        handler.removeCallbacks(clock)
        handler.removeCallbacks(metricsTick)
        controller?.destroy()
        controller = null
        super.onDestroy()
    }

    private companion object {
        const val METRICS_URL = "https://marscore.ru/dashboard/api/metrics"
        const val PREFS = "tv_dashboard_projects"
        const val METRICS_REFRESH_MS = 60_000L
        const val CACHED_SUFFIX = " · кэш"
    }
}
