package ru.mars.mobile

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.LayerDrawable
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Job
import ru.mars.mobile.service.MarsMusicService
import ru.mars.network.api.MarsApi
import ru.mars.network.cache.MusicOfflineCache
import ru.mars.network.cache.SharedPreferencesKeyValueStore
import ru.mars.network.model.HistoryEntry
import ru.mars.network.model.MusicShelf
import ru.mars.network.model.MusicTrack
import ru.mars.network.model.Playlist
import ru.mars.network.repository.AlbumResult
import ru.mars.network.repository.MusicAlbum
import ru.mars.network.repository.MusicAlbumSummary
import ru.mars.network.repository.MusicArtist
import ru.mars.network.repository.MusicRepository

class MusicActivity : ComponentActivity(), MarsMusicPlayer.MarsMusicListener {
    internal lateinit var repository: MusicRepository
    internal lateinit var results: LinearLayout
    internal lateinit var title: TextView
    internal lateinit var artistView: TextView
    internal lateinit var time: TextView
    internal lateinit var seek: SeekBar
    internal lateinit var playButton: ImageButton
    internal lateinit var artwork: ImageView
    internal var tracks = emptyList<MusicTrack>()
    internal var job: Job? = null
    /**
     * Офлайн-снимок вкладок музыки ([MusicOfflineCache]): при сбое сети «Обзор» и
     * «Плейлисты» показывают последний успешный ответ с подписью возраста вместо
     * экрана ошибки. Решение «снимок есть / снимка нет» — чистая
     * [MusicOfflineFallbackPolicy]. Файл стирается на выходе из аккаунта
     * ([AuthExitStores.MUSIC_OFFLINE_PREFS]): снимок чарта = история прослушивания.
     */
    internal val offlineCache by lazy {
        MusicOfflineCache(
            SharedPreferencesKeyValueStore(
                getSharedPreferences(AuthExitStores.MUSIC_OFFLINE_PREFS, Context.MODE_PRIVATE),
            ),
        )
    }
    /** Local history of successful searches (newest first); pure policy in [MusicSearchHistoryPolicy]. */
    internal lateinit var searchHistory: MusicSearchHistory
    /** Monotonic id of the in-flight search run; stale runs are dropped by [SearchRunGuard]. */
    internal var searchRunId = 0
    /** Живые подсказки поиска (GET /api/suggestions); правила запроса/панели в [SearchSuggestionsPolicy]. */
    internal var searchSuggestions = emptyList<String>()
    internal var suggestionsJob: Job? = null
    /** Монотонный id запуска подсказок; устаревшие ответы отбрасывает [SearchRunGuard]. */
    internal var suggestionsRunId = 0

    internal var currentTab = MusicTab.CHART
    /** Активный экран нижней навигации после редизайна (Главная/Поиск/Медиатека). */
    internal var currentScreen = MusicScreen.HOME
    /** Активный подраздел медиатеки. */
    internal var librarySection = MusicLibrarySection.FAVORITES
    /** Данные карусели главной и выбранная карточка. */
    internal var carouselFolders: List<ru.mars.network.model.MusicFolder> = emptyList()
    internal var carouselIndex = 0
    /** Кнопки подразделов медиатеки по секциям (для подсветки активной). */
    internal val librarySectionButtons = linkedMapOf<MusicLibrarySection, android.widget.TextView>()
    /**
     * Идентификаторы лайкнутых треков — вычисляемое представление общего кэша
     * [MusicSession.favoriteIds]: единый источник для чарта, поиска, очереди,
     * раскрытого плеера и мини-плееров (иначе лайк в одном месте не виден в другом).
     */
    internal val favoriteIds: Set<String> get() = MusicSession.favoriteIds
    /** Последний загруженный в полосу URL обложки: перезагрузка только при смене. */
    internal var barArtworkUrl: String? = null
    /** Иконка-заглушка под обложкой полосы плеера (видна, пока обложки нет). */
    internal var barCoverPlaceholder: ImageView? = null
    internal val heartButtons = HashMap<String, MutableList<ImageButton>>()

    internal val trackRows = HashMap<String, MutableList<TrackRowHolder>>()
    /** Server-side playlists of the «Плейлисты» tab, newest first as the service returns them. */
    internal var playlists = emptyList<Playlist>()
    /** Server-side listening history of the «История» tab; also the queue for history playback. */
    internal var historyEntries = emptyList<HistoryEntry>()
    /** Opened playlist: its id/title drive the drill-down header and the tracks shown. */
    internal var openPlaylist: Playlist? = null
    /** In-flight playlists/history fetch, separate from the chart [job] so tabs never cancel each other. */
    internal var libraryJob: Job? = null
    /**
     * Last id handed to /api/history/record. Mars Connect re-broadcasts the same track on
     * every pause/resume/progress frame, so the raw callback would write the history many
     * times a minute; the pure [HistoryRecordPolicy] gates the duplicate writes.
     */
    internal var lastRecordedTrackId: String? = null
    internal lateinit var searchInput: EditText
    internal lateinit var clearSearchBtn: ImageButton
    /** Overlay with recent searches; floats above the results list, never replaces it. */
    internal lateinit var historyOverlay: ScrollView
    internal lateinit var historyPanel: LinearLayout
    internal lateinit var statusText: TextView
    internal lateinit var shuffleBtn: ImageButton
    internal lateinit var repeatBtn: ImageButton
    /** «Предыдущий трек» in the player bar (assigned in MusicPlayerBarSection). */
    internal lateinit var prevBtn: ImageButton
    /** «Следующий трек» in the player bar (assigned in MusicPlayerBarSection). */
    internal lateinit var nextBtn: ImageButton
    /** «Радио по треку» in the player bar: appends similar tracks to the queue. */
    internal lateinit var radioBtn: ImageButton
    /** «Текст песни» in the player bar: opens the lyrics dialog for the current track. */
    internal lateinit var lyricsBtn: ImageButton
    /**
     * Host view for the remote-session chip (W3) inside the mini player bar; the chip
     * itself is added/removed by [updateRemoteChip] as the first child of the bar.
     */
    internal var remoteChipHost: LinearLayout? = null
    internal var remoteChip: View? = null
    /** Слайдер громкости в мини-плеере (0..100); обновляется из [MusicSession]. */
    internal var volumeSeek: SeekBar? = null
    /** Иконка громкости рядом со слайдером мини-плеера. */
    internal var volumeIcon: ImageView? = null
    /** Кнопка «Медиатека» в шапке (волна 39): заменила прежний «динамик». */
    internal lateinit var libraryBtn: ImageButton
    /** Persisted sound settings (preset, on/off, Bass Boost, Virtualizer); pure logic in [AudioFxPolicy]. */
    internal lateinit var audioFx: AudioFxSettings
    /** Persisted stream profile; the player owns the live URL/rebind contract. */
    internal lateinit var streamQuality: StreamQualitySettings
    /** Persisted playback settings (скорость, ручная кривая EQ, таймер сна); pure logic in [MusicPlaybackPolicy]. */
    internal lateinit var playback: MusicPlaybackSettings
    /**
     * Persisted ПОВЕДЕНИЕ плеера (пропуск тишины, пауза на наушниках, реакция на звонок,
     * усиление громкости); pure logic in [MusicExtraPolicy]. Отдельно от [audioFx]:
     * это не обработка звука, а поведение.
     */
    internal lateinit var musicExtra: MusicExtraSettings
    /** Единственная шестерёнка шапки: настройки звука и качества потока (волна 39). */
    internal lateinit var settingsBtn: ImageButton
    /** In-flight radio fetch; guards against double taps (same debounce as [lyricsJob]). */
    internal var radioJob: Job? = null
    /** In-flight lyrics fetch; the dialog body is updated when it completes. */
    internal var lyricsJob: Job? = null
    /**
     * Запрос страницы исполнителя (GET /api/artist/…). Один на диалог: пока он в
     * полёте, повторный тап по имени не запускает второй (см. [MusicArtistPolicy.canStartRequest]).
     */
    internal var artistJob: Job? = null
    /**
     * Запрос альбомов исполнителя (`GET /api/search?type=albums`). Отдельный от
     * [artistJob]: песни и альбомы грузятся параллельно, и медленный поиск не
     * задерживает страницу исполнителя. Гейт тот же — [MusicArtistPolicy.canStartRequest].
     */
    internal var albumsJob: Job? = null
    /** Запрос содержимого альбома (`GET /api/album/{browseId}`); один на диалог. */
    internal var albumJob: Job? = null
    /** True while the user's finger owns the seek thumb: the ticker must not fight the drag. */
    internal var isDraggingSeek = false
    /**
     * Раскрытый плеер (оверлей поверх контента этой же Activity). Создаётся лениво при
     * первом открытии: до этого момента ни одного лишнего вида в дереве нет. Отдельной
     * Activity он быть не может — воспроизведение прервалось бы на её запуске.
     */
    internal var fullPlayer: FullPlayerHolder? = null
    /** Last dragged-to position; applied to the player once, on release (see [SeekDragPolicy]). */
    internal var pendingSeekMs = SeekDragPolicy.NO_PENDING_SEEK
    /** Running play/pause glyph crossfades, one per button; ended at their final frame in onPause/onStop. */
    internal val iconCrossfades = HashMap<ImageButton, AnimatorSet>()
    private val ticker = object : Runnable {
        override fun run() {
            if (::seek.isInitialized) {
                // Skip thumb/time updates mid-drag, otherwise the 500 ms ticker keeps
                // snapping the thumb back and precise seeking on touch is impossible.
                if (SeekDragPolicy.tickerMayUpdate(isDraggingSeek)) {
                    seek.progress = MarsMusicPlayer.currentPosition
                    time.text = "${fmt(MarsMusicPlayer.currentPosition)} / ${fmt(MarsMusicPlayer.duration)}"
                }
                // Раскрытый плеер идёт по тому же тикеру: между кадрами состояния плеера
                // позиция в нём обязана двигаться (иначе тумб замирает на открытии).
                updateFullPlayerProgress(MarsMusicPlayer.currentPosition, MarsMusicPlayer.duration)
                seek.postDelayed(this, TICKER_INTERVAL_MS)
            }
        }
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        // Единая identity устройства на процесс: сессия в [MusicSession] уже создала
        // репозиторий — берём его, иначе deviceId разойдётся и эхо-подавление сломается.
        repository = MusicSession.repository ?: MarsConnectDevice.createRepository(this)
        searchHistory = MusicSearchHistory(
            PrefsMusicSearchHistoryStorage(getSharedPreferences("mars-music-search-history", MODE_PRIVATE))
        )
        audioFx = AudioFxSettings(
            PrefsAudioFxStorage(getSharedPreferences("mars-music-audiofx", MODE_PRIVATE))
        )
        streamQuality = StreamQualitySettings(
            PrefsStreamQualityStorage(getSharedPreferences("mars-music-preferences", MODE_PRIVATE))
        )
        playback = MusicPlaybackSettings(
            PrefsMusicPlaybackStorage(getSharedPreferences("mars-music-playback", MODE_PRIVATE))
        )
        musicExtra = MusicExtraSettings(
            PrefsMusicExtraStorage(getSharedPreferences("mars-music-extra", MODE_PRIVATE))
        )
        // The process-scoped player re-applies the saved preset to every fresh audio session.
        MarsMusicPlayer.setAudioFx(audioFx.state)
        MarsMusicPlayer.setStreamQuality(streamQuality.value)
        MarsMusicPlayer.setPlaybackState(playback.state)
        // Поведение плеера (наушники/звонок/тишина/усиление) — в тот же процессный плеер.
        MarsMusicPlayer.setMusicExtra(musicExtra.state)
        setContentView(buildView())
        // Экран — лишь наблюдатель процессной сессии: кадры сервера, список устройств
        // и пульт живут в [MusicSession], здесь только перерисовка. Подписка
        // регистрируется в onStart (см. ниже) — фоновый экран не перерисовывается.
        requestNotificationPermission()
        seek.post(ticker)
        updateNavStyles()
        selectScreen(MusicScreen.HOME, initial = true)
        updateQueueIcons()
        updateEqIcon()
        updateQualityIcon()
        // Таймер сна больше не требует UI-тикера: он живёт одноразовым Runnable
        // в процессном объекте плеера и срабатывает даже после смерти Activity.
        refreshFavoriteIds()
    }

    /**
     * Переключение экрана нижней навигации. `initial = true` — первый показ
     * (не перезаписывает выбор пользователя повторным вызовом).
     */
    internal fun selectScreen(screen: MusicScreen, initial: Boolean = false) {
        if (!initial && currentScreen == screen) return
        currentScreen = screen
        updateNavStyles()
        showStatus(null)
        job?.cancel()
        libraryJob?.cancel()
        when (screen) {
            MusicScreen.HOME -> loadHomeTab()
            MusicScreen.SEARCH -> {
                resetList()
                updateSearchHistoryOverlay()
            }
            MusicScreen.LIBRARY -> {
                resetList()
                results.addView(
                    buildLibrarySectionRow(),
                    LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }, // оптическая компенсация: зазор к содержимому медиатеки
                )
                loadLibrarySection(librarySection)
            }
        }
    }

    /** Содержимое активного подраздела медиатеки (прежние вкладки внутри одного экрана). */
    internal fun loadLibrarySection(section: MusicLibrarySection) {
        librarySection = section
        updateLibrarySectionStyles()
        when (section) {
            MusicLibrarySection.FAVORITES -> loadFavorites()
            MusicLibrarySection.PLAYLISTS -> loadPlaylists()
            MusicLibrarySection.HISTORY -> loadHistory()
            MusicLibrarySection.FLOW -> loadFlow()
            MusicLibrarySection.QUEUE -> renderQueue()
            MusicLibrarySection.CHART -> loadHome()
        }
    }

    /** Re-loads the content of the currently active screen (used by the clear-search button). */
    internal fun reloadActiveTab() {
        when (currentScreen) {
            MusicScreen.HOME -> loadHomeTab()
            MusicScreen.SEARCH -> {
                resetList()
                updateSearchHistoryOverlay()
            }
            MusicScreen.LIBRARY -> {
                resetList()
                results.addView(
                    buildLibrarySectionRow(),
                    LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }, // оптическая компенсация: зазор к содержимому медиатеки
                )
                loadLibrarySection(librarySection)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Single ticker chain: drop stale posts (the initial onCreate one included),
        // then restart the 500 ms progress ticker with an immediate first update.
        if (::seek.isInitialized) {
            seek.removeCallbacks(ticker)
            seek.post(ticker)
        }
    }

    override fun onPause() {
        finishIconCrossfades()
        super.onPause()
    }

    override fun onStart() {
        super.onStart()
        // Тот же контракт, что у хаба и чата: подписка живёт, пока экран виден.
        // addObserver сразу отдаёт текущий снимок — чип, слайдеры и строка
        // «играет здесь» перерисовываются без отдельного запроса к серверу.
        MusicSession.addObserver(sessionObserver)
        // registerListener сразу отдаёт текущее состояние: полоса не «мигает» на возврате.
        MarsMusicPlayer.registerListener(this)
    }

    override fun onStop() {
        // No animator or ticker may outlive the visible session (no Activity leak):
        // crossfades snap to their final frame, the progress ticker is detached.
        finishIconCrossfades()
        if (::seek.isInitialized) seek.removeCallbacks(ticker)
        MusicSession.removeObserver(sessionObserver)
        // Колбэки плеера тоже только пока экран виден: notifyProgress идёт с тикером
        // ~500 мс и в фоне дёргал бы renderProgress у невидимого экрана.
        MarsMusicPlayer.unregisterListener(this)
        super.onStop()
    }

    override fun onDestroy() {
        finishIconCrossfades()
        // Оверлей раскрытого плеера снимается вместе с экраном: он держит ссылки на
        // ImageView/SeekBar и колбэк «назад», которым больше некуда возвращаться.
        fullPlayer?.let { holder ->
            holder.root.animate().cancel()
            holder.backCallback.isEnabled = false
            (holder.root.parent as? ViewGroup)?.removeView(holder.root)
        }
        fullPlayer = null
        MusicSession.removeObserver(sessionObserver)
        MarsMusicPlayer.unregisterListener(this)
        seek.removeCallbacks(ticker)
        // Ни один фоновый запрос не переживает экран: отменяется весь набор, а не только
        // чартовый job (иначе колбэк приходит в уничтоженную Activity). Состав набора и
        // его отмена закреплены тестом MusicJobSetTest.
        MusicJobSet.cancelAll(
            charts = job,
            library = libraryJob,
            radio = radioJob,
            lyrics = lyricsJob,
            artist = artistJob,
            albums = albumsJob,
            album = albumJob,
            suggestions = suggestionsJob,
        )
        super.onDestroy()
    }

    // Проверки lateinit-полей для секций-расширений (план §4.2): `::x.isInitialized`
    // компилятор разрешает только внутри класса, поэтому хост отдаёт предикаты.
    internal fun isHistoryOverlayReady(): Boolean = ::historyOverlay.isInitialized
    internal fun isSearchHistoryReady(): Boolean = ::searchHistory.isInitialized
    internal fun isStatusTextReady(): Boolean = ::statusText.isInitialized
    internal fun isResultsReady(): Boolean = ::results.isInitialized
    internal fun isPlayerActionBtnsReady(): Boolean = ::radioBtn.isInitialized && ::lyricsBtn.isInitialized
    internal fun isQueueIconBtnsReady(): Boolean = ::shuffleBtn.isInitialized && ::repeatBtn.isInitialized

    /**
     * Наблюдатель процессной [MusicSession]: каждый новый снимок remote-сессии
     * перерисовывает чип, слайдер громкости и строку «Играет на X» в плеерах.
     * Подписка открывается в [MarsApplication] и живёт всё время процесса.
     */
    private val sessionObserver = MusicSession.Observer { view ->
        runOnUiThread {
            if (isDestroyed) return@runOnUiThread
            updateRemoteChip()
            updateVolumeSliders()
            updateFullPlayerRemoteRow()
        }
    }

    /** True once [MarsMusicService] was started for the current playback run; resets on stop. */
    internal var musicServiceStarted = false

    /** Android 13+: без POST_NOTIFICATIONS медиа-нотификация в шторке не видна. */
    private fun requestNotificationPermission() {
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            androidx.core.app.ActivityCompat.requestPermissions(
                this, arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIFICATIONS
            )
        }
    }

    override fun onStateChanged(track: MusicTrack?, isPlaying: Boolean) = renderPlayerState(track, isPlaying)

    override fun onProgress(currentMs: Int, totalMs: Int) = renderProgress(currentMs, totalMs)

    /** Explicit loading placeholder for the chart list (also shown before a retry). */
    internal fun showLoading() {
        showStatus(null)
        resetList()
        results.addView(TextView(this).apply {
            text = "Загружаем чарт…"
            setTextColor(MarsTheme.TEXT_MUTED)
            gravity = Gravity.CENTER
            setPadding(0, dp(32), 0, dp(32)) // визуальный ритм пустого состояния, не сетка
        })
    }


    /**
     * Shared error/retry state for the track list. Clears the previous cards and the
     * [tracks] backing list first, so a failed load can never leave a stale chart on
     * screen that still starts playback on tap; then shows [message] with a retry.
     */
    internal fun showListError(message: String, retryDescription: String, onRetry: () -> Unit) {
        tracks = emptyList()
        resetList()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, dp(32), 0, dp(32)) // визуальный ритм пустого состояния, не сетка
        }
        box.addView(TextView(this).apply {
            text = message
            setTextColor(MarsTheme.TEXT_MUTED)
            gravity = Gravity.CENTER
        })
        val retryBtn = MarsTheme.circleIconButton(
            this,
            R.drawable.ic_refresh,
            retryDescription,
            bg = MarsTheme.SURFACE,
            iconTint = MarsTheme.ACCENT,
            sizeDp = 42
        ).apply {
            setOnClickListener { onRetry() }
        }
        box.addView(retryBtn, LinearLayout.LayoutParams(dp(48), dp(48)).apply { topMargin = dp(MarsTheme.SPACE_MD_DP) })
        results.addView(box, LinearLayout.LayoutParams(-1, -2))
    }

    internal fun selectTab(tab: MusicTab) {
        // Прежний диспетчер вкладок сохранён для совместимости: все прежние
        // вкладки теперь живут внутри экрана «Медиатека».
        val section = when (tab) {
            MusicTab.CHART -> MusicLibrarySection.CHART
            MusicTab.FLOW -> MusicLibrarySection.FLOW
            MusicTab.FOR_YOU -> MusicLibrarySection.FAVORITES
            MusicTab.FAVORITES -> MusicLibrarySection.FAVORITES
            MusicTab.QUEUE -> MusicLibrarySection.QUEUE
            MusicTab.PLAYLISTS -> MusicLibrarySection.PLAYLISTS
            MusicTab.HISTORY -> MusicLibrarySection.HISTORY
        }
        selectScreen(MusicScreen.LIBRARY)
        loadLibrarySection(section)
    }

    // ------------------------------------------------------------------ библиотека

    /**
     * Renders the [state] of a library section into the results list: loading/error/empty
     * get their own placeholder (the error one carries a retry), [content] fills the rows.
     * A failed fetch never leaves the previous cards on screen.
     */
    internal fun renderLibrary(state: LibraryUiState, onRetry: () -> Unit, content: () -> Unit) {
        tracks = emptyList() // stale chart cards must not stay clickable under a library section
        resetList()
        when (state) {
            LibraryUiState.Loading -> results.addView(libraryPlaceholder("Загружаем…"))
            LibraryUiState.Empty -> results.addView(libraryPlaceholder("Здесь пока пусто"))
            is LibraryUiState.Error -> showListError(
                message = state.message,
                retryDescription = "Повторить загрузку",
                onRetry = onRetry,
            )
            LibraryUiState.Content -> content()
        }
    }

    internal fun libraryPlaceholder(text: String): TextView = TextView(this).apply {
        this.text = text
        setTextColor(MarsTheme.TEXT_MUTED)
        gravity = Gravity.CENTER
        setPadding(0, dp(32), 0, dp(32)) // визуальный ритм пустого состояния, не сетка
    }

    /**
     * Section header card: a left caption plus an optional right action pill. Returns
     * null when there is nothing to caption and no action to offer.
     */
    internal fun headerCard(title: String, action: String? = null, onAction: (() -> Unit)? = null): View? {
        if (action == null && title.isBlank()) return null
        val row = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(MarsTheme.SPACE_MD_DP), dp(10), dp(MarsTheme.SPACE_SM_DP), dp(10)) // 10dp — оптическая компенсация: вертикаль карточки заголовка
            background = MarsTheme.card(this@MusicActivity, MarsTheme.SURFACE, radiusDp = MarsTheme.RADIUS_CARD_DP)
        }
        row.addView(TextView(this).apply {
            text = title
            textSize = MarsTheme.TEXT_LABEL_SP
            setTextColor(MarsTheme.TEXT_MUTED)
            typeface = Typeface.DEFAULT_BOLD
            isSingleLine = true
            ellipsize = android.text.TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(0, -2, 1f))
        if (action != null && onAction != null) {
            row.addView(TextView(this).apply {
                text = action
                textSize = MarsTheme.TEXT_LABEL_SP
                setTextColor(MarsTheme.ACCENT_TEXT)
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setPadding(dp(14), dp(MarsTheme.SPACE_SM_DP), dp(14), dp(MarsTheme.SPACE_SM_DP)) // 14dp — оптическая компенсация: горизонталь action-пилюли
                background = MarsTheme.button(this@MusicActivity, MarsTheme.ACCENT_BG, 10, MarsTheme.ACCENT)
                isClickable = true
                isFocusable = true
                setOnClickListener { onAction() }
            }, LinearLayout.LayoutParams(-2, -2))
        }
        return row.also { it.layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) } } // оптическая компенсация: зазор под карточкой заголовка
    }

    // ------------------------------------------------------------- исполнитель

    /** Clears the rendered list plus per-row caches (hearts, highlighted rows). */
    internal fun resetList() {
        results.removeAllViews()
        heartButtons.clear()
        trackRows.clear()
    }

    /** Row tap: an inactive row starts playback, the active row toggles play/pause. */
    internal fun onTrackRowClicked(index: Int) {
        val track = tracks.getOrNull(index) ?: return
        val state = TrackRowUiState.resolve(track.id, MarsMusicPlayer.currentTrack?.id, MarsMusicPlayer.isPlaying)
        if (state.tapStartsPlayback) MarsMusicPlayer.playTrack(index, tracks) else MarsMusicPlayer.togglePlay()
    }

    internal fun onQueueAddClicked(track: MusicTrack) {
        MarsMusicPlayer.enqueue(track)
        // Real state feedback: a finished/empty session resumes on this very track.
        showStatus(
            if (MarsMusicPlayer.currentTrack?.id == track.id) "Играет: ${track.title}"
            else "Добавлено в очередь: ${track.title}"
        )
    }

    internal fun fmt(ms: Int) = String.format("%02d:%02d", ms / 60000, (ms / 1000) % 60)
    internal fun dp(v: Int) = MarsTheme.dp(this, v)

    // Проверки lateinit-полей для секций-расширений: ::x.isInitialized компилятор
    // разрешает только внутри самого класса, поэтому хост отдаёт готовые предикаты
    // (образец — ChatActivity). false = шапка экрана ещё не достроена.
    internal fun isEqReady(): Boolean = ::settingsBtn.isInitialized && ::audioFx.isInitialized
    internal fun isQualityReady(): Boolean = ::settingsBtn.isInitialized && ::streamQuality.isInitialized
    /** Обе настройки живут на одной шестерёнке (волна 39); плюс настройки воспроизведения (волна 40). */
    internal fun isSettingsReady(): Boolean =
        ::settingsBtn.isInitialized && ::audioFx.isInitialized && ::streamQuality.isInitialized &&
            ::playback.isInitialized && ::musicExtra.isInitialized

    companion object {
        /** База музыки — из единого источника маршрута (напрямую либо через белый узел). */
        private val BASE_URL: String get() = MarsApi.BASE_URL + "/music"
        /** Request code for the Android 13+ POST_NOTIFICATIONS runtime prompt. */
        private const val REQUEST_NOTIFICATIONS = 0x4D54
        /** Progress ticker period while the screen is visible (thumb + time label). */
        private const val TICKER_INTERVAL_MS = 500L
    }
}
