package ru.mars.mobile

import android.content.res.ColorStateList
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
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
    // Wave 24: мини-плеер — «пилюля» без тяжёлой карточки: полупрозрачное стекло,
    // тонкая рамка, компактнее паддинги.
    val playerPanel = MusicBarGestureLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = MarsTheme.card(this@buildPlayerBar, MarsTheme.SURFACE_CARD, radiusDp = 16, strokeColor = MarsTheme.BORDER_SUBTLE)
        setPadding(dp(10), dp(8), dp(10), dp(8))
    }

    val trackRow = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    artwork = ImageView(this).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        background = MarsTheme.card(this@buildPlayerBar, MarsTheme.SURFACE_SUBTLE, radiusDp = 8)
        clipToOutline = true
    }
    trackRow.addView(artwork, LinearLayout.LayoutParams(dp(44), dp(44)))

    val info = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(10), 0, dp(6), 0)
    }
    title = TextView(this).apply {
        text = "Ничего не играет"
        textSize = 14f
        setTextColor(MarsTheme.TEXT_STRONG)
        typeface = Typeface.DEFAULT_BOLD
        isSingleLine = true
        ellipsize = android.text.TextUtils.TruncateAt.END
    }
    info.addView(title)

    artistView = TextView(this).apply {
        text = "Mars Audio"
        textSize = 12f
        setTextColor(MarsTheme.ACCENT_TEXT)
        isSingleLine = true
        ellipsize = android.text.TextUtils.TruncateAt.END
        setPadding(0, dp(1), 0, 0)
        isClickable = true
        isFocusable = true
        setOnClickListener { onArtistClicked(MarsMusicPlayer.currentTrack?.artist) }
    }
    info.addView(artistView)

    trackRow.addView(info, LinearLayout.LayoutParams(0, -2, 1f))

    // Per-track actions: ghost-кнопки вместо залитых плашек (wave 24).
    radioBtn = MarsTheme.ghostIconButton(
        this, R.drawable.ic_radio, "Радио по треку",
        iconTint = MarsTheme.TEXT_MUTED, sizeDp = 32,
    ).apply {
        setOnClickListener { onRadioClicked() }
    }
    trackRow.addView(radioBtn, LinearLayout.LayoutParams(dp(32), dp(32)))

    lyricsBtn = MarsTheme.ghostIconButton(
        this, R.drawable.ic_lyrics, "Текст песни",
        iconTint = MarsTheme.TEXT_MUTED, sizeDp = 32,
    ).apply {
        setOnClickListener { onLyricsClicked() }
    }
    trackRow.addView(lyricsBtn, LinearLayout.LayoutParams(dp(32), dp(32)).apply { marginStart = dp(2) })

    playerPanel.addView(trackRow)

    // Progress Seek Bar — тонкий, без подписей времени в мини-режиме (они в фулл-плеере)
    seek = SeekBar(this).apply {
        max = 1
        progressTintList = ColorStateList.valueOf(MarsTheme.ACCENT)
        thumbTintList = ColorStateList.valueOf(MarsTheme.ACCENT)
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(b: SeekBar?, p: Int, u: Boolean) {
                if (!u) return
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
    playerPanel.addView(seek, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })

    val timeRow = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
    }
    time = TextView(this).apply {
        text = "00:00 / 00:00"
        textSize = 10f
        setTextColor(MarsTheme.TEXT_MUTED)
    }
    timeRow.addView(time, LinearLayout.LayoutParams(0, -2, 1f))
    playerPanel.addView(timeRow)

    // Controls (Shuffle, Previous, Play/Pause, Next, Repeat) — ghost + primary play
    val controls = LinearLayout(this).apply {
        gravity = Gravity.CENTER
        setPadding(0, dp(2), 0, 0)
    }

    shuffleBtn = MarsTheme.ghostIconButton(
        this, R.drawable.ic_shuffle, MusicA11yPolicy.shuffleAction(shuffleOn = false),
        iconTint = MarsTheme.TEXT_MUTED, sizeDp = 34,
    ).apply {
        setOnClickListener { MarsMusicPlayer.toggleShuffle(); updateQueueIcons() }
    }
    controls.addView(shuffleBtn, LinearLayout.LayoutParams(dp(34), dp(34)).apply { marginEnd = dp(6) })

    val prevBtn = MarsTheme.ghostIconButton(
        this, R.drawable.ic_skip_prev, "Предыдущий трек",
        iconTint = MarsTheme.TEXT, sizeDp = 38,
    ).apply {
        setOnClickListener { MarsMusicPlayer.previous() }
    }
    controls.addView(prevBtn, LinearLayout.LayoutParams(dp(38), dp(38)))

    playButton = MarsTheme.primaryPlayButton(
        this, R.drawable.ic_play, MusicA11yPolicy.playPauseAction(isPlaying = false), sizeDp = 46,
    ).apply {
        setOnClickListener { MarsMusicPlayer.togglePlay() }
    }
    val playParams = LinearLayout.LayoutParams(dp(46), dp(46)).apply {
        marginStart = dp(8)
        marginEnd = dp(8)
    }
    controls.addView(playButton, playParams)

    val nextBtn = MarsTheme.ghostIconButton(
        this, R.drawable.ic_skip_next, "Следующий трек",
        iconTint = MarsTheme.TEXT, sizeDp = 38,
    ).apply {
        setOnClickListener { MarsMusicPlayer.next() }
    }
    controls.addView(nextBtn, LinearLayout.LayoutParams(dp(38), dp(38)))

    repeatBtn = MarsTheme.ghostIconButton(
        this, R.drawable.ic_repeat, MusicA11yPolicy.repeatAction(MusicQueueManager.RepeatMode.OFF),
        iconTint = MarsTheme.TEXT_MUTED, sizeDp = 34,
    ).apply {
        setOnClickListener { MarsMusicPlayer.cycleRepeatMode(); updateQueueIcons() }
    }
    controls.addView(repeatBtn, LinearLayout.LayoutParams(dp(34), dp(34)).apply { marginStart = dp(6) })

    playerPanel.addView(controls)

    // MUS-M3: тап по полосе (обложка/название — не по кнопкам) и свайп вверх открывают
    // раскрытый плеер. Зоны контролов передаются явно: касание, начавшееся на перемотке
    // или кнопке, остаётся их жестом.
    attachBarGesture(
        playerPanel,
        listOf(seek, radioBtn, lyricsBtn, shuffleBtn, prevBtn, playButton, nextBtn, repeatBtn),
    )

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
        // Keep the library queue section in sync with player state while it's on screen.
        if (currentTab == MusicTab.LIBRARY && isResultsReady()) loadLibrary()
        recordPlayedTrack(track)
        track?.thumbnail?.let {
            artwork.visibility = View.VISIBLE
            ImageLoader.load(it, artwork)
        } ?: run {
            artwork.visibility = View.GONE
        }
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

/** Radio/lyrics act on the current track only: dim and disable both without one. */
internal fun MusicActivity.updatePlayerActionStates() {
    if (!isPlayerActionBtnsReady()) return
    val hasTrack = MarsMusicPlayer.currentTrack != null
    val busy = radioJob?.isActive == true
    radioBtn.isEnabled = hasTrack && !busy
    radioBtn.alpha = if (hasTrack && !busy) 1f else 0.4f
    lyricsBtn.isEnabled = hasTrack
    lyricsBtn.alpha = if (hasTrack) 1f else 0.4f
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
