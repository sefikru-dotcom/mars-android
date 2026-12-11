package ru.mars.mobile

import android.app.Dialog
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView

/**
 * Единые «Настройки музыки» (волна 40): один диалог из шестерёнки шапки со
 * секциями «Звук» (обработка, пресеты + ручной 5-полосный эквалайзер, Bass Boost,
 * Virtualizer), «Воспроизведение» (скорость, таймер сна) и «Поток» (профиль качества).
 *
 * Состояние живёт в хосте: [AudioFxSettings] (`audioFx`), [MusicPlaybackSettings]
 * (`playback`) и [StreamQualitySettings] (`streamQuality`) — все три сохраняются
 * через SharedPreferences и применяются в процессный [MarsMusicPlayer]; здесь только
 * диалоги и их перерисовка на месте.
 */
internal fun MusicActivity.onMusicSettingsClicked() {
    val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    var dialogRef: Dialog? = null
    dialogRef = MarsDialog.show(this) { root ->
        root.addView(MarsDialog.header(this, "Настройки музыки", musicSettingsBadge()))
        renderSettingsBody(body)
        root.addView(body, LinearLayout.LayoutParams(-1, -2))
        root.addView(MarsDialog.quietButton(this, "Закрыть") { dialogRef?.dismiss() })
        emptyList()
    }
}

/** Перерисовка всего тела диалога на месте: секции «Звук», «Воспроизведение», «Поток». */
private fun MusicActivity.renderSettingsBody(body: LinearLayout) {
    body.removeAllViews()
    renderSoundBody(body)
    renderPlaybackBody(body)
    renderQualityBody(body)
}

/** Краткий бейдж в шапке диалога: что сейчас нестандартно. */
private fun MusicActivity.musicSettingsBadge(): String {
    val parts = mutableListOf<String>()
    if (audioFx.state.enabled) parts.add("звук вкл")
    if (playback.state.speed != 1.0f) parts.add("скорость ${formatSpeed(playback.state.speed)}")
    if (playback.state.sleepTimerMinutes > 0) parts.add("сон ${playback.state.sleepTimerMinutes} мин")
    if (streamQuality.value.isExplicit) parts.add(streamQuality.value.label)
    return if (parts.isEmpty()) "по умолчанию" else parts.joinToString(" · ")
}

/**
 * Секция «Звук»: тумблер обработки, пресеты эквалайзера, пять ползунков ручной
 * кривой (60/230/910/3600/14000 Гц) поверх пресета, Bass Boost и Virtualizer.
 * Пресет заполняет ползунки; ручная правка любого ползунка переводит эквалайзер
 * в «Свой» (кривая сохраняется отдельно и применяется поверх пресета).
 */
private fun MusicActivity.renderSoundBody(body: LinearLayout) {
    val state = audioFx.state
    val play = playback.state

    body.addView(MarsDialog.caption(this, "Звук"))
    val toggle = MarsDialog.pill(
        this,
        if (state.enabled) "Включена" else "Выключена",
        bg = if (state.enabled) MarsTheme.ACCENT_BG else MarsTheme.SURFACE_SUBTLE,
        fg = if (state.enabled) MarsTheme.ACCENT_TEXT else MarsTheme.TEXT_MUTED,
        border = if (state.enabled) MarsTheme.ACCENT_BORDER else MarsTheme.BORDER_MUTED,
    ) {
        audioFx.setEnabled(!state.enabled)
        onAudioFxChanged()
        renderSettingsBody(body)
    }
    body.addView(toggle, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) })

    body.addView(MarsDialog.caption(this, "Пресет эквалайзера"))
    val isCustom = play.eqCurveDb != null
    AudioFxPreset.values().forEach { preset ->
        val selected = state.preset == preset && !isCustom
        val pill = MarsDialog.pill(
            this,
            preset.title,
            bg = if (selected) MarsTheme.ACCENT_BG else MarsTheme.SURFACE_SUBTLE,
            fg = if (selected) MarsTheme.ACCENT_TEXT else MarsTheme.TEXT_EM,
            border = if (selected) MarsTheme.ACCENT_BORDER else MarsTheme.BORDER_MUTED,
        ) {
            // Выбор пресета сбрасывает ручную кривую — ползунки снова показывают пресет.
            playback.setEqCurve(null)
            audioFx.setPreset(preset)
            onAudioFxChanged()
            renderSettingsBody(body)
        }
        body.addView(pill, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
    }
    if (isCustom) {
        val customPill = MarsDialog.pill(
            this, "Свой",
            bg = MarsTheme.ACCENT_BG, fg = MarsTheme.ACCENT_TEXT, border = MarsTheme.ACCENT_BORDER,
        )
        body.addView(customPill, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
    }

    body.addView(MarsDialog.caption(this, "Эквалайзер"))
    val curve = play.eqCurveDb ?: state.preset.curveDb.copyOf(MusicPlaybackPolicy.EQ_BANDS)
    MusicPlaybackPolicy.EQ_BANDS.let { bands ->
        for (band in 0 until bands) {
            body.addView(eqBandRow(body, band, curve[band], state.enabled))
        }
    }

    body.addView(sliderRow(
        label = bassBoostCaption(state.bassBoost),
        progress = state.bassBoost,
        max = AudioFxPolicy.MAX_BASS_BOOST,
        enabled = state.enabled,
        onChange = { value ->
            audioFx.setBassBoost(value)
            onAudioFxChanged()
        },
        caption = { bassBoostCaption(it) },
    ))

    body.addView(sliderRow(
        label = virtualizerCaption(state.virtualizerStrength),
        progress = state.virtualizerStrength,
        max = AudioFxPolicy.MAX_BASS_BOOST,
        enabled = state.enabled,
        onChange = { value ->
            audioFx.setVirtualizer(value)
            onAudioFxChanged()
        },
        caption = { virtualizerCaption(it) },
    ).also { row ->
        (row.layoutParams as LinearLayout.LayoutParams).bottomMargin = dp(14)
    })
}

/** Строка одного ползунка эквалайзера: подпись «60 Гц · +3 дБ» + SeekBar −15..+15 дБ. */
private fun MusicActivity.eqBandRow(
    body: LinearLayout,
    band: Int,
    valueDb: Int,
    enabled: Boolean,
): LinearLayout {
    val hz = MusicPlaybackPolicy.EQ_BAND_HZ[band]
    val label = TextView(this).apply {
        text = eqBandCaption(hz, valueDb)
        textSize = MarsTheme.TEXT_CAPTION_SP
        setTextColor(MarsTheme.TEXT_MUTED)
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        setPadding(0, dp(6), 0, dp(6))
    }
    val seek = SeekBar(this).apply {
        max = (MusicPlaybackPolicy.EQ_MAX_DB - MusicPlaybackPolicy.EQ_MIN_DB)
        progress = valueDb - MusicPlaybackPolicy.EQ_MIN_DB
        progressTintList = ColorStateList.valueOf(MarsTheme.ACCENT)
        thumbTintList = ColorStateList.valueOf(MarsTheme.ACCENT)
        isEnabled = enabled
        alpha = if (enabled) 1f else 0.4f
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar?, value: Int, fromUser: Boolean) {
                if (!fromUser) return
                val db = value + MusicPlaybackPolicy.EQ_MIN_DB
                label.text = eqBandCaption(hz, db)
                // Ручная правка любого ползунка = «Свой» пресет: вся кривая уходит в playback.
                val current = playback.state.eqCurveDb
                    ?: audioFx.state.preset.curveDb.copyOf(MusicPlaybackPolicy.EQ_BANDS)
                val next = current.copyOf()
                next[band] = db.coerceIn(MusicPlaybackPolicy.EQ_MIN_DB, MusicPlaybackPolicy.EQ_MAX_DB)
                playback.setEqCurve(next)
                onPlaybackChanged()
            }
            override fun onStartTrackingTouch(bar: SeekBar?) {}
            override fun onStopTrackingTouch(bar: SeekBar?) {}
        })
    }
    return LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(label, LinearLayout.LayoutParams(-1, -2))
        addView(seek, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
    }
}

/** Общая строка «подпись + ползунок» для Bass Boost / Virtualizer. */
private fun MusicActivity.sliderRow(
    label: String,
    progress: Int,
    max: Int,
    enabled: Boolean,
    onChange: (Int) -> Unit,
    caption: (Int) -> String,
): LinearLayout {
    val labelView = TextView(this).apply {
        text = label
        textSize = MarsTheme.TEXT_CAPTION_SP
        setTextColor(MarsTheme.TEXT_MUTED)
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        setPadding(0, dp(6), 0, dp(6))
    }
    val seek = SeekBar(this).apply {
        this.max = max
        this.progress = progress
        progressTintList = ColorStateList.valueOf(MarsTheme.ACCENT)
        thumbTintList = ColorStateList.valueOf(MarsTheme.ACCENT)
        isEnabled = enabled
        alpha = if (enabled) 1f else 0.4f
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar?, value: Int, fromUser: Boolean) {
                if (!fromUser) return
                labelView.text = caption(value)
                onChange(value)
            }
            override fun onStartTrackingTouch(bar: SeekBar?) {}
            override fun onStopTrackingTouch(bar: SeekBar?) {}
        })
    }
    return LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(labelView, LinearLayout.LayoutParams(-1, -2))
        addView(seek, LinearLayout.LayoutParams(-1, -2))
    }
}

/** Секция «Воспроизведение»: скорость и таймер сна. */
private fun MusicActivity.renderPlaybackBody(body: LinearLayout) {
    val play = playback.state
    body.addView(MarsDialog.caption(this, "Воспроизведение"))

    body.addView(MarsDialog.caption(this, "Скорость"))
    MusicPlaybackPolicy.SPEED_OPTIONS.forEach { speed ->
        val selected = play.speed == speed
        val pill = MarsDialog.pill(
            this,
            speedLabel(speed),
            bg = if (selected) MarsTheme.ACCENT_BG else MarsTheme.SURFACE_SUBTLE,
            fg = if (selected) MarsTheme.ACCENT_TEXT else MarsTheme.TEXT_EM,
            border = if (selected) MarsTheme.ACCENT_BORDER else MarsTheme.BORDER_MUTED,
        ) {
            playback.setSpeed(speed)
            onPlaybackChanged()
            renderSettingsBody(body)
        }
        body.addView(pill, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
    }

    body.addView(MarsDialog.caption(this, "Таймер сна"))
    MusicPlaybackPolicy.SLEEP_TIMER_MINUTES.forEach { minutes ->
        val selected = play.sleepTimerMinutes == minutes
        val pill = MarsDialog.pill(
            this,
            if (minutes == 0) "Выключен" else "$minutes мин",
            bg = if (selected) MarsTheme.ACCENT_BG else MarsTheme.SURFACE_SUBTLE,
            fg = if (selected) MarsTheme.ACCENT_TEXT else MarsTheme.TEXT_EM,
            border = if (selected) MarsTheme.ACCENT_BORDER else MarsTheme.BORDER_MUTED,
        ) {
            playback.setSleepTimer(minutes)
            onPlaybackChanged()
            renderSettingsBody(body)
        }
        body.addView(pill, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
    }
    // Подсказка про честное ограничение: таймер живёт в процессе, при смерти
    // процесса он сбрасывается — поэтому прогресс показываем в шапке диалога.
    body.addView(MarsDialog.caption(this, "Таймер сбрасывается при закрытии приложения"))
}

/** Pushes the persisted sound + playback state into the live player and refreshes the header icon. */
private fun MusicActivity.onAudioFxChanged() {
    MarsMusicPlayer.setAudioFx(audioFx.state)
    MarsMusicPlayer.setPlaybackState(playback.state)
    updateEqIcon()
}

/** Применяет настройки воспроизведения (скорость/кривая/таймер) к живому плееру. */
private fun MusicActivity.onPlaybackChanged() {
    MarsMusicPlayer.setPlaybackState(playback.state)
    updateEqIcon()
}

/**
 * Подсветка единственной шестерёнки шапки: акцент, когда ANY настройка отклонена
 * от умолчаний — иначе «скудные» настройки не видно. Подпись озвучивает состояние.
 */
internal fun MusicActivity.updateEqIcon() {
    if (!isEqReady()) return
    updateSettingsIcon()
}

/** То же для профиля потока и настроек воспроизведения: всё живёт на одной кнопке. */
internal fun MusicActivity.updateQualityIcon() {
    if (!isQualityReady()) return
    updateSettingsIcon()
}

/** Единая перекраска шестерёнки: акцент при любом нестандартном значении. */
private fun MusicActivity.updateSettingsIcon() {
    if (!isSettingsReady()) return
    val touched = audioFx.state.enabled ||
        audioFx.state.virtualizerStrength > 0 ||
        playback.state.speed != 1.0f ||
        playback.state.eqCurveDb != null ||
        playback.state.sleepTimerMinutes > 0 ||
        streamQuality.value.isExplicit
    settingsBtn.imageTintList = ColorStateList.valueOf(
        if (touched) MarsTheme.ACCENT else MarsTheme.TEXT_MUTED
    )
    settingsBtn.contentDescription =
        "Настройки музыки: звук ${if (audioFx.state.enabled) "включён" else "выключен"}, " +
            "скорость ${formatSpeed(playback.state.speed)}, " +
            "поток ${streamQuality.value.label}"
}

/** Opens the explicit original/standard/economy stream profile picker. */
internal fun MusicActivity.onQualityClicked() {
    val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    var dialogRef: Dialog? = null
    dialogRef = MarsDialog.show(this) { root ->
        root.addView(MarsDialog.header(this, "Качество потока", streamQuality.value.label))
        renderQualityBody(body)
        root.addView(body, LinearLayout.LayoutParams(-1, -2))
        root.addView(MarsDialog.quietButton(this, "Закрыть") { dialogRef?.dismiss() })
        emptyList()
    }
}

/** Renders selectable quality pills and applies a choice without rebuilding the screen. */
private fun MusicActivity.renderQualityBody(body: LinearLayout) {
    body.removeAllViews()
    val selected = streamQuality.value
    body.addView(MarsDialog.caption(this, "Поток"))
    StreamQuality.selectable.forEach { quality ->
        val isSelected = quality == selected
        val pill = MarsDialog.pill(
            this,
            quality.label,
            bg = if (isSelected) MarsTheme.ACCENT_BG else MarsTheme.SURFACE_SUBTLE,
            fg = if (isSelected) MarsTheme.ACCENT_TEXT else MarsTheme.TEXT_EM,
            border = if (isSelected) MarsTheme.ACCENT_BORDER else MarsTheme.BORDER_MUTED,
        ) {
            streamQuality.set(quality)
            MarsMusicPlayer.setStreamQuality(quality)
            updateQualityIcon()
            renderQualityBody(body)
        }
        body.addView(pill, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
    }
}

/** Старый вход «Звук» — теперь открывает тот же единый диалог. */
internal fun MusicActivity.onEqClicked() = onMusicSettingsClicked()

/** «BASS BOOST · 65%»: hardware scale 0..1000 shown as percent, WebUI-style caption. */
private fun MusicActivity.bassBoostCaption(strength: Int): String =
    "BASS BOOST · ${AudioFxPolicy.sanitizeStrength(strength) / 10}%"

/** «VIRTUALIZER · 40%»: ширина стерео, 0% = выключен. */
private fun MusicActivity.virtualizerCaption(strength: Int): String =
    "VIRTUALIZER · ${AudioFxPolicy.sanitizeStrength(strength) / 10}%"

/** Подпись ползунка эквалайзера: «910 Гц · +6 дБ» (частота + знак усиления). */
private fun eqBandCaption(hz: Int, db: Int): String =
    "${if (hz >= 1000) "${hz / 1000} кГц" else "$hz Гц"} · ${if (db >= 0) "+" else ""}$db дБ"

/** Подпись скорости без запрещённых глифов: «Обычная» для 1.0, иначе число с запятой («1,25»). */
private fun speedLabel(speed: Float): String =
    if (speed == 1.0f) "Обычная" else formatSpeed(speed)

/** Число скорости с русской десятичной запятой (без глифа-множителя). */
private fun formatSpeed(speed: Float): String = speed.toString().replace('.', ',')

/**
 * Тикер таймера сна (волна 40): раз в 10 секунд сверяет дедлайн с часами и
 * ставит плеер на паузу по достижении. Живёт в Activity — при смерти процесса
 * таймер сбрасывается (честное ограничение, подписано в диалоге).
 */
internal fun MusicActivity.startSleepTimerTicker() {
    val handler = Handler(Looper.getMainLooper())
    val tick = object : Runnable {
        override fun run() {
            val deadline = MarsMusicPlayer.sleepDeadlineMs
            if (deadline != null && SystemClock.elapsedRealtime() >= 0 &&
                System.currentTimeMillis() >= deadline
            ) {
                if (MarsMusicPlayer.isPlaying) MarsMusicPlayer.pause()
                playback.setSleepTimer(0)
                MarsMusicPlayer.setPlaybackState(playback.state)
                updateEqIcon()
            }
            handler.postDelayed(this, 10_000)
        }
    }
    handler.postDelayed(tick, 10_000)
}
