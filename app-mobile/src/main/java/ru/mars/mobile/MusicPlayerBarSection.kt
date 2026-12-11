package ru.mars.mobile

import android.content.res.ColorStateList
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import ru.mars.mobile.service.MarsMusicService
import ru.mars.network.model.MusicTrack

/**
 * Нижняя панель плеера: сборка вида, отрисовка состояния и прогресса.
 *
 * Вынесено из [MusicActivity] (W1, шаг 15). `onStateChanged`/`onProgress` — методы
 * интерфейса [MarsMusicPlayer.MarsMusicListener], их нельзя сделать extension-функциями,
 * поэтому в хосте остались двухстрочные делегаты на [renderPlayerState] и
 * [renderProgress]; вся отрисовка и обращения к плееру — здесь.
 */

internal fun MusicActivity.buildPlayerBar(): View {
    val playerPanel = MusicBarGestureLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = MarsTheme.card(this@buildPlayerBar, MarsTheme.SURFACE_CARD, radiusDp = MarsTheme.RADIUS_PANEL_DP, strokeColor = MarsTheme.BORDER)
        setPadding(dp(MarsTheme.SPACE_MD_DP), dp(MarsTheme.SPACE_MD_DP), dp(MarsTheme.SPACE_MD_DP), dp(MarsTheme.SPACE_MD_DP))
    }
    // W3: remote-session chip («Играет на <устройство>» + «Слушать здесь») lives as the
    // first child of the bar; updateRemoteChip adds/removes it on remote/local frames.
    remoteChipHost = playerPanel

    val trackRow = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    // Обложка текущего трека: компактная 40dp со скруглением карточки. Пока картинка
    // не загружена (или её нет у трека), на её месте — иконка ноты: полоса не «прыгает»
    // при появлении кадра обложки (тот же приём, что в MusicMiniBarView — эталон).
    val coverWrap = android.widget.FrameLayout(this).apply {
        clipToOutline = true
        background = MarsTheme.card(this@buildPlayerBar, MarsTheme.SURFACE_SUBTLE, radiusDp = MarsTheme.RADIUS_CARD_DP, strokeColor = MarsTheme.BORDER_SUBTLE)
        outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
    }
    barCoverPlaceholder = ImageView(this).apply {
        setImageResource(R.drawable.ic_music)
        imageTintList = ColorStateList.valueOf(MarsTheme.ACCENT)
        scaleType = ImageView.ScaleType.CENTER
    }
    coverWrap.addView(barCoverPlaceholder, android.widget.FrameLayout.LayoutParams(-1, -1))
    artwork = ImageView(this).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        visibility = View.GONE
    }
    coverWrap.addView(artwork, android.widget.FrameLayout.LayoutParams(-1, -1))
    trackRow.addView(coverWrap, LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(MarsTheme.SPACE_SM_DP) })

    val info = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(MarsTheme.SPACE_MD_DP), 0, dp(MarsTheme.SPACE_SM_DP), 0)
    }
    title = TextView(this).apply {
        text = "Ничего не играет"
        textSize = MarsTheme.TEXT_BODY_SP
        setTextColor(MarsTheme.TEXT_STRONG)
        typeface = Typeface.DEFAULT_BOLD
        isSingleLine = true
        ellipsize = android.text.TextUtils.TruncateAt.END
    }
    info.addView(title)

    artistView = TextView(this).apply {
        text = "Mars Audio"
        textSize = MarsTheme.TEXT_LABEL_SP
        setTextColor(MarsTheme.ACCENT_TEXT)
        isSingleLine = true
        ellipsize = android.text.TextUtils.TruncateAt.END
        setPadding(0, dp(MarsTheme.SPACE_XS_DP) - dp(2), 0, 0) // оптическая компенсация: half-step между строками подписи
        // Переход к исполнителю текущего трека: цвет акцента — единственная
        // подсказка кликабельности, поэтому он же и в палитре.
        isClickable = true
        isFocusable = true
        setOnClickListener { onArtistClicked(MarsMusicPlayer.currentTrack?.artist) }
    }
    info.addView(artistView)

    trackRow.addView(info, LinearLayout.LayoutParams(0, -2, 1f))

    // Per-track actions: «Радио» (append similar tracks) and «Текст песни» (lyrics dialog).
    // Disabled until something is loaded in the player (see updatePlayerActionStates).
    radioBtn = MarsTheme.circleIconButton(
        this,
        R.drawable.ic_radio,
        "Радио по треку",
        bg = MarsTheme.SURFACE_SUBTLE,
        iconTint = MarsTheme.TEXT_MUTED,
        sizeDp = 34
    ).apply {
        setOnClickListener { onRadioClicked() }
    }
    trackRow.addView(radioBtn, LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginStart = dp(MarsTheme.SPACE_XS_DP) })

    lyricsBtn = MarsTheme.circleIconButton(
        this,
        R.drawable.ic_lyrics,
        "Текст песни",
        bg = MarsTheme.SURFACE_SUBTLE,
        iconTint = MarsTheme.TEXT_MUTED,
        sizeDp = 34
    ).apply {
        setOnClickListener { onLyricsClicked() }
    }
    trackRow.addView(lyricsBtn, LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginStart = dp(6) }) // оптическая компенсация: плотнее к «Радио»

    playerPanel.addView(trackRow)

    // Progress Seek Bar
    seek = SeekBar(this).apply {
        max = 1
        progressTintList = ColorStateList.valueOf(MarsTheme.ACCENT)
        thumbTintList = ColorStateList.valueOf(MarsTheme.ACCENT)
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(b: SeekBar?, p: Int, u: Boolean) {
                if (!u) return
                // During the drag only the time label previews the position; the player
                // is seeked once on release — no MediaPlayer.seekTo spam mid-gesture.
                pendingSeekMs = p
                time.text = "${fmt(p)} / ${fmt(MarsMusicPlayer.duration)}"
            }
            override fun onStartTrackingTouch(b: SeekBar?) { isDraggingSeek = true }
            override fun onStopTrackingTouch(b: SeekBar?) {
                isDraggingSeek = false
                SeekDragPolicy.pendingSeekTarget(pendingSeekMs, MarsMusicPlayer.duration)
                    ?.let { MarsMusicPlayer.seekTo(it) }
                pendingSeekMs = SeekDragPolicy.NO_PENDING_SEEK
            }
        })
    }
    playerPanel.addView(seek, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(MarsTheme.SPACE_SM_DP) })

    val timeRow = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        // Выравнивание со слайдером громкости: SeekBar рисует трек с отступом под
        // полосн/thumb, поэтому timeRow сдвинут вправо на тот же визуальный inset.
        setPadding(dp(6), 0, dp(6), 0) // оптическая компенсация: inset трека SeekBar
    }
    time = TextView(this).apply {
        text = "00:00 / 00:00"
        textSize = MarsTheme.TEXT_CAPTION_SP
        setTextColor(MarsTheme.TEXT_MUTED)
    }
    timeRow.addView(time, LinearLayout.LayoutParams(0, -2, 1f))
    playerPanel.addView(timeRow)

    // Controls (Shuffle, Previous, Play/Pause, Next, Repeat)
    val controls = LinearLayout(this).apply {
        gravity = Gravity.CENTER
        setPadding(0, dp(MarsTheme.SPACE_XS_DP), 0, 0)
    }

    shuffleBtn = MarsTheme.circleIconButton(
        this,
        R.drawable.ic_shuffle,
        MusicA11yPolicy.shuffleAction(shuffleOn = false),
        bg = MarsTheme.SURFACE_SUBTLE,
        iconTint = MarsTheme.TEXT_MUTED,
        sizeDp = 38
    ).apply {
        setOnClickListener { MarsMusicPlayer.toggleShuffle(); updateQueueIcons() }
    }
    controls.addView(shuffleBtn, LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(MarsTheme.SPACE_SM_DP) })

    val prevBtn = MarsTheme.circleIconButton(
        this,
        R.drawable.ic_skip_prev,
        "Предыдущий трек",
        bg = MarsTheme.SURFACE_SUBTLE,
        iconTint = MarsTheme.TEXT,
        sizeDp = 42
    ).apply {
        setOnClickListener {
            if (isRemoteSessionActive()) MusicSession.sendRemoteCommand("prev") else MarsMusicPlayer.previous()
        }
    }
    this.prevBtn = prevBtn
    controls.addView(prevBtn, LinearLayout.LayoutParams(dp(44), dp(44)))

    playButton = MarsTheme.circleIconButton(
        this,
        R.drawable.ic_play,
        MusicA11yPolicy.playPauseAction(isPlaying = false),
        bg = MarsTheme.ACCENT,
        iconTint = MarsTheme.TEXT_STRONG,
        sizeDp = 50,
        strokeColor = 0
    ).apply {
        setOnClickListener {
            if (isRemoteSessionActive()) {
                val view = MusicSession.currentView()
                MusicSession.sendRemoteCommand(if (view.isPlaying) "pause" else "play")
            } else MarsMusicPlayer.togglePlay()
        }
    }
    val playParams = LinearLayout.LayoutParams(dp(52), dp(52)).apply {
        marginStart = dp(10) // оптическая компенсация: зазор вокруг главной кнопки Play
        marginEnd = dp(10) // оптическая компенсация
    }
    controls.addView(playButton, playParams)

    val nextBtn = MarsTheme.circleIconButton(
        this,
        R.drawable.ic_skip_next,
        "Следующий трек",
        bg = MarsTheme.SURFACE_SUBTLE,
        iconTint = MarsTheme.TEXT,
        sizeDp = 42
    ).apply {
        setOnClickListener {
            if (isRemoteSessionActive()) MusicSession.sendRemoteCommand("next") else MarsMusicPlayer.next()
        }
    }
    this.nextBtn = nextBtn
    controls.addView(nextBtn, LinearLayout.LayoutParams(dp(44), dp(44)))

    repeatBtn = MarsTheme.circleIconButton(
        this,
        R.drawable.ic_repeat,
        MusicA11yPolicy.repeatAction(MusicQueueManager.RepeatMode.OFF),
        bg = MarsTheme.SURFACE_SUBTLE,
        iconTint = MarsTheme.TEXT_MUTED,
        sizeDp = 38
    ).apply {
        setOnClickListener { MarsMusicPlayer.cycleRepeatMode(); updateQueueIcons() }
    }
    controls.addView(repeatBtn, LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginStart = dp(MarsTheme.SPACE_SM_DP) })

    playerPanel.addView(controls)

    // Громкость мини-плеера: иконка + слайдер 0..100 в одной строке. Локально крутит
    // свой плеер, при чужой remote-сессии — пульт на активное устройство (MusicSession).
    val volumeRow = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(MarsTheme.SPACE_SM_DP), 0, 0)
    }
    volumeIcon = MarsTheme.circleIconButton(
        this,
        R.drawable.ic_volume,
        "Громкость",
        bg = MarsTheme.SURFACE_SUBTLE,
        iconTint = MarsTheme.TEXT_MUTED,
        sizeDp = 30
    ).apply {
        isClickable = false
        isFocusable = false
    }
    volumeRow.addView(volumeIcon, LinearLayout.LayoutParams(dp(32), dp(32)))
    volumeSeek = SeekBar(this).apply {
        max = 100
        // Стартовое значение — из политики, а не ноль: до первого кадра сессии ручка
        // обязана стоять на актуальной громкости (иначе плеер стартует «на минимуме»).
        progress = MusicVolumePolicy.sliderValue(MusicSession.currentView(), MusicSession.localVolume)
        progressTintList = ColorStateList.valueOf(MarsTheme.ACCENT)
        thumbTintList = ColorStateList.valueOf(MarsTheme.ACCENT)
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(b: SeekBar?, p: Int, fromUser: Boolean) {
                if (!fromUser) return
                val view = MusicSession.currentView()
                MusicSession.setVolume(
                    volume = MusicVolumePolicy.toFraction(p),
                    onLocal = MusicVolumePolicy.isLocalTarget(view),
                )
            }
            override fun onStartTrackingTouch(b: SeekBar?) = Unit
            override fun onStopTrackingTouch(b: SeekBar?) = Unit
        })
    }
    volumeRow.addView(volumeSeek, LinearLayout.LayoutParams(0, -2, 1f).apply {
        marginStart = dp(MarsTheme.SPACE_SM_DP)
        // Выравнивание со слайдером прогресса: оба SeekBar лежат в одной вертикали
        // мини-плеера и стартуют с одного левого края (после icon 32dp + SM).
        marginEnd = dp(6) // оптическая компенсация: inset трека SeekBar справа
    })
    playerPanel.addView(volumeRow)

    // MUS-M3: тап по полосе (обложка/название — не по кнопкам) и свайп вверх открывают
    // раскрытый плеер. Зоны контролов передаются явно: касание, начавшееся на перемотке
    // или кнопке, остаётся их жестом.
    attachBarGesture(
        playerPanel,
        listOfNotNull(seek, radioBtn, lyricsBtn, shuffleBtn, prevBtn, playButton, nextBtn, repeatBtn, volumeSeek),
    )

    // Первый кадр громкости сразу после сборки панели: ручка не ждёт первого кадра
    // сессии (программная установка — не пользовательская команда, fromUser=false).
    updateVolumeSliders()

    return playerPanel
}

/**
 * Один кадр состояния плеера: подписи, глиф, иконки очереди и перекраска списка.
 * Вызывается из [MusicActivity.onStateChanged] — сам override остался в хосте.
 */
internal fun MusicActivity.renderPlayerState(track: MusicTrack?, isPlaying: Boolean) {
    runOnUiThread {
        syncMusicService(track, isPlaying)
        title.text = track?.title ?: "Ничего не играет"
        // Подпись узла «название» (открывает раскрытый плеер) называет действие и трек:
        // статичная строка потеряла бы имя песни для TalkBack.
        renderBarTitleTarget(track)
        // Мини-плеер: альбом дописывается в ТУ ЖЕ строку, что и исполнитель —
        // второй строки у подписи нет (на 411dp после обложки и двух кнопок
        // остаётся ~229dp, третья строка выломала бы однострочную вёрстку блока).
        // Исполнитель стоит первым, поэтому ellipsize срезает хвост альбома, а не
        // имя; навигация к альбому остаётся в строке трека — тап по мини-плееру
        // по-прежнему ведёт к исполнителю (см. artistView.setOnClickListener).
        artistView.text = track
            ?.let { TrackSubtitlePolicy.subtitle(it.artist, it.albumTitle, null) }
            ?: "Mars Audio"
        setPlayPauseGlyph(playButton, isPlaying)
        // MUS-M1: the main button's description is the ACTION the tap performs —
        // «Пауза» while playing, «Воспроизвести» while paused — refreshed on every
        // transport state change from the shared pure policy.
        playButton.contentDescription = MusicA11yPolicy.playPauseAction(isPlaying)
        seek.max = MarsMusicPlayer.duration.coerceAtLeast(1)
        updateQueueIcons()
        updatePlayerActionStates()
        // Раскрытый плеер обновляется на КАЖДЫЙ кадр состояния плеера, а не только при
        // открытии: иначе автопереход на следующий трек оставлял бы в нём название,
        // артиста и обложку предыдущего (реальный баг веб-версии).
        updateFullPlayer()
        refreshTrackRows()
        updateRemoteChip()
        updateVolumeSliders()
        // Keep the queue tab in sync with player state (active track, play/pause,
        // auto-advance): re-render it whenever the queue view is on screen.
        if (currentScreen == MusicScreen.LIBRARY && librarySection == MusicLibrarySection.QUEUE && isResultsReady()) renderQueue()
        recordPlayedTrack(track)
        // Обложка полосы: грузим только при РЕАЛЬНОЙ смене URL (иначе каждый кадр
        // прогресса дёргал бы загрузчик); нет thumbnail — видна иконка-заглушка.
        val barUrl = MusicFullPlayerPolicy.artworkUrl(track)
        if (barArtworkUrl != barUrl) {
            barArtworkUrl = barUrl
            if (barUrl != null) {
                artwork.visibility = View.VISIBLE
                ImageLoader.load(barUrl, artwork)
            } else {
                artwork.visibility = View.GONE
                artwork.setImageDrawable(null)
            }
        }
        barCoverPlaceholder?.visibility = if (barUrl == null) View.VISIBLE else View.GONE
    }
}

/**
 * Один кадр прогресса: максимум и позиция seek-бара плюс подпись времени.
 * Пока палец владеет тумбом ([isDraggingSeek]), позиция не трогается.
 * Вызывается из [MusicActivity.onProgress] — сам override остался в хосте.
 */
internal fun MusicActivity.renderProgress(currentMs: Int, totalMs: Int) {
    runOnUiThread {
        seek.max = totalMs.coerceAtLeast(1)
        // Раскрытый плеер живёт на том же тикере: его тумб и подпись времени обновляются
        // вместе с нижней полосой (при перетаскивании позиция не трогается — SeekDragPolicy).
        updateFullPlayerProgress(currentMs, totalMs)
        if (isDraggingSeek) return@runOnUiThread // thumb belongs to the finger, not the player
        seek.progress = currentMs
        time.text = "${fmt(currentMs)} / ${fmt(totalMs)}"
    }
}

/**
 * Keeps the shade notification in step with playback: a track starting raises the
 * foreground service (the activity is visible here, so the Android 12+ background-FGS
 * ban does not apply); the service tears itself down when playback dies, so we only
 * reset the flag and let it own its lifecycle.
 */
internal fun MusicActivity.syncMusicService(track: MusicTrack?, isPlaying: Boolean) {
    if (track != null && !musicServiceStarted) {
        MarsMusicService.start(this)
        musicServiceStarted = true
    } else if (track == null && !isPlaying) {
        musicServiceStarted = false
    }
}

/**
 * Обновляет слайдеры громкости обоих плееров из процессной [MusicSession]:
 * своё устройство — [MusicSession.localVolume], чужая сессия — громкость активного
 * устройства из снимка. Вызывается на каждый кадр сессии и на каждый кадр плеера.
 */
internal fun MusicActivity.updateVolumeSliders() {
    val view = MusicSession.currentView()
    val value = MusicVolumePolicy.sliderValue(view, MusicSession.localVolume)
    volumeSeek?.let { if (it.progress != value) it.progress = value }
    fullPlayer?.let { h ->
        if (h.volumeSeek.progress != value) h.volumeSeek.progress = value
    }
}

/**
 * 36-C: every track-dependent player control gets a VISIBLE disabled state while
 * no track is loaded (isEnabled=false + alpha 0.4 + contentDescription marked
 * unavailable). The rule itself is the pure [MusicPlayerStatePolicy]; this function
 * is the thin view layer applying it to the mini bar and the full player alike.
 */
internal fun MusicActivity.updatePlayerActionStates() {
    if (!isPlayerActionBtnsReady()) return
    val hasTrack = MarsMusicPlayer.currentTrack != null
    val busy = radioJob?.isActive == true
    fun apply(button: ImageButton, baseDescription: String, control: MusicPlayerStatePolicy.TrackControl) {
        val enabled = MusicPlayerStatePolicy.isControlEnabled(control, hasTrack) &&
            !(control == MusicPlayerStatePolicy.TrackControl.RADIO && busy)
        button.isEnabled = enabled
        button.alpha = if (enabled) MusicPlayerStatePolicy.ENABLED_ALPHA else MusicPlayerStatePolicy.DISABLED_ALPHA
        button.contentDescription = MusicPlayerStatePolicy.contentDescription(baseDescription, enabled)
    }
    apply(radioBtn, "Радио по треку", MusicPlayerStatePolicy.TrackControl.RADIO)
    apply(lyricsBtn, "Текст песни", MusicPlayerStatePolicy.TrackControl.LYRICS)
    apply(playButton, MusicA11yPolicy.playPauseAction(MarsMusicPlayer.isPlaying), MusicPlayerStatePolicy.TrackControl.PLAY_PAUSE)
    apply(prevBtn, "Предыдущий трек", MusicPlayerStatePolicy.TrackControl.PREV)
    apply(nextBtn, "Следующий трек", MusicPlayerStatePolicy.TrackControl.NEXT)
    apply(shuffleBtn, MusicA11yPolicy.shuffleAction(MarsMusicPlayer.isShuffled), MusicPlayerStatePolicy.TrackControl.SHUFFLE)
    apply(repeatBtn, MusicA11yPolicy.repeatAction(MarsMusicPlayer.repeatMode), MusicPlayerStatePolicy.TrackControl.REPEAT)
    // Seek sliders and the volume slider are track/session dependent too.
    listOf(seek, volumeSeek, fullPlayer?.seek, fullPlayer?.volumeSeek).forEach { bar ->
        bar?.let {
            it.isEnabled = hasTrack
            it.alpha = MusicPlayerStatePolicy.alpha(hasTrack)
        }
    }
    // Full player transport buttons.
    fullPlayer?.let { h ->
        apply(h.shuffle, MusicA11yPolicy.shuffleAction(MarsMusicPlayer.isShuffled), MusicPlayerStatePolicy.TrackControl.SHUFFLE)
        apply(h.prev, "Предыдущий трек", MusicPlayerStatePolicy.TrackControl.PREV)
        apply(h.play, MusicA11yPolicy.playPauseAction(MarsMusicPlayer.isPlaying), MusicPlayerStatePolicy.TrackControl.PLAY_PAUSE)
        apply(h.next, "Следующий трек", MusicPlayerStatePolicy.TrackControl.NEXT)
        apply(h.loop, MusicA11yPolicy.repeatAction(MarsMusicPlayer.repeatMode), MusicPlayerStatePolicy.TrackControl.REPEAT)
        h.heart.alpha = MusicPlayerStatePolicy.alpha(hasTrack)
    }
}

internal fun MusicActivity.updateQueueIcons() {
    if (!isQueueIconBtnsReady()) return
    shuffleBtn.imageTintList = ColorStateList.valueOf(
        if (MarsMusicPlayer.isShuffled) MarsTheme.ACCENT else MarsTheme.TEXT_MUTED
    )
    // MUS-M3: the toggles announce the action the tap performs next
    shuffleBtn.contentDescription = MusicA11yPolicy.shuffleAction(MarsMusicPlayer.isShuffled)
    val repeatOne = MarsMusicPlayer.repeatMode == MusicQueueManager.RepeatMode.ONE
    repeatBtn.setImageResource(if (repeatOne) R.drawable.ic_repeat_one else R.drawable.ic_repeat)
    repeatBtn.imageTintList = ColorStateList.valueOf(
        if (MarsMusicPlayer.repeatMode == MusicQueueManager.RepeatMode.OFF) MarsTheme.TEXT_MUTED else MarsTheme.ACCENT
    )
    repeatBtn.contentDescription = MusicA11yPolicy.repeatAction(MarsMusicPlayer.repeatMode)
}
