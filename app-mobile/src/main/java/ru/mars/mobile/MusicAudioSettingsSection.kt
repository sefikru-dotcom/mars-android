package ru.mars.mobile

import android.app.Dialog
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Switch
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

/** Перерисовка всего тела диалога на месте: секции «Плеер», «Звук», «Воспроизведение», «Поток». */
private fun MusicActivity.renderSettingsBody(body: LinearLayout) {
    body.removeAllViews()
    renderPlayerBody(body)
    renderSoundBody(body)
    renderPlaybackBody(body)
    renderQualityBody(body)
}

/**
 * Секция «Плеер»: поведение, которое человек слышит каждый день и которого раньше
 * в приложении не было вовсе. Это не обработка звука — поэтому отдельно от «Звука».
 *
 * Тумблеры пишут через [MusicExtraSettings] и сразу применяются к живому плееру
 * ([MarsMusicPlayer.setMusicExtra]) — здесь только разметка и перерисовка.
 */
private fun MusicActivity.renderPlayerBody(body: LinearLayout) {
    val state = musicExtra.state
    body.addView(MarsDialog.caption(this, "Плеер"))

    body.addView(
        switchRow(
            label = "Пропуск тишины",
            hint = "Пропускать беззвучные участки в треке",
            checked = state.skipSilence,
        ) { enabled ->
            musicExtra.setSkipSilence(enabled)
            applyMusicExtra()
        },
    )

    body.addView(
        switchRow(
            label = "Пауза при отключении наушников",
            hint = if (state.pauseOnHeadsetsUnplugged) {
                "Музыка остановится, когда выдернут провод"
            } else {
                "Музыка продолжит играть вслух — в общественном месте это слышно вокруг"
            },
            checked = state.pauseOnHeadsetsUnplugged,
        ) { enabled ->
            musicExtra.setPauseOnHeadsetsUnplugged(enabled)
            applyMusicExtra()
        },
    )

    body.addView(
        switchRow(
            label = "Приглушать при звонке",
            hint = if (state.pauseOnAudioFocusLoss) {
                if (state.duckInsteadOfPause) "Громкость упадёт, трек не остановится"
                else "Трек встанет на паузу до конца звонка"
            } else {
                "Музыка не реагирует на звонки и навигатор"
            },
            checked = state.pauseOnAudioFocusLoss,
        ) { enabled ->
            musicExtra.setPauseOnAudioFocusLoss(enabled)
            applyMusicExtra()
            renderSettingsBody(body)
        },
    )

    // Режим реакции: два разных поведения, а не «ещё один тумблер». Показываем только
    // когда реакция включена — иначе человек настраивал бы то, что не работает.
    if (state.pauseOnAudioFocusLoss) {
        val duckRow = switchRow(
            label = "Не останавливать, а тише",
            hint = "Удобно для подкастов и навигации: трек продолжается",
            checked = state.duckInsteadOfPause,
        ) { enabled ->
            musicExtra.setDuckInsteadOfPause(enabled)
            applyMusicExtra()
            renderSettingsBody(body)
        }
        body.addView(duckRow)
    }

    body.addView(
        switchRow(
            label = "Усиление громкости",
            hint = "Тихие треки и записи с телефона звучат громче",
            checked = state.loudnessGainEnabled,
        ) { enabled ->
            musicExtra.setLoudnessEnabled(enabled)
            applyMusicExtra()
            renderSettingsBody(body)
        },
    )

    if (state.loudnessGainEnabled) {
        body.addView(sliderRow(
            label = "Усиление · ${MusicExtraPolicy.gainLabel(state.loudnessGainMb)}",
            progress = state.loudnessGainMb,
            max = MusicExtraPolicy.MAX_GAIN_MB,
            enabled = true,
            onChange = { value ->
                musicExtra.setLoudnessGain(value)
                applyMusicExtra()
            },
            caption = { MusicExtraPolicy.gainLabel(it) },
        ).also { row ->
            (row.layoutParams as? LinearLayout.LayoutParams)?.bottomMargin = dp(14)
        })
    }
}

/**
 * Применяет снимок поведения к живому плееру и обновляет шестерёнку.
 * Один вызов на все тумблеры секции: иначе легко забыть одно поле.
 */
private fun MusicActivity.applyMusicExtra() {
    MarsMusicPlayer.setMusicExtra(musicExtra.state)
    updateSettingsIcon()
}

/**
 * Строка «подпись + пояснение + переключатель». Платформенный Switch берётся ради
 * привычного вида, но зона нажатия расширяется до 48 dp ([MarsTheme.expandTouchTarget]):
 * сам переключатель — цель 27 dp, и попасть в него пальцем тяжело.
 */
private fun MusicActivity.switchRow(
    label: String,
    hint: String,
    checked: Boolean,
    onToggle: (Boolean) -> Unit,
): LinearLayout {
    val row = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(4), 0, dp(4))
    }
    val top = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    val labelView = TextView(this).apply {
        text = label
        textSize = MarsTheme.TEXT_BODY_SP
        setTextColor(MarsTheme.TEXT_STRONG)
    }
    top.addView(labelView, LinearLayout.LayoutParams(0, -2, 1f))
    val toggle = Switch(this).apply {
        isChecked = checked
        setOnCheckedChangeListener { _, value -> onToggle(value) }
    }
    top.addView(toggle, LinearLayout.LayoutParams(-2, dp(MarsTheme.TOUCH_TARGET_DP)))
    row.addView(top, LinearLayout.LayoutParams(-1, -2))
    val hintView = TextView(this).apply {
        text = hint
        textSize = MarsTheme.TEXT_CAPTION_SP
        setTextColor(MarsTheme.TEXT_MUTED)
        setPadding(0, dp(2), 0, dp(6))
    }
    row.addView(hintView, LinearLayout.LayoutParams(-1, -2))
    // Тап по всей строке переключает: сам Switch — цель 27 dp.
    row.setOnClickListener { toggle.isChecked = !toggle.isChecked }
    return row
}

/** Краткий бейдж в шапке диалога: что сейчас нестандартно. */
private fun MusicActivity.musicSettingsBadge(): String {
    val parts = mutableListOf<String>()
    if (audioFx.state.enabled) parts.add("звук вкл")
    if (playback.state.speed != 1.0f) parts.add("скорость ${formatSpeed(playback.state.speed)}")
    MarsMusicPlayer.sleepDeadlineMs?.let { parts.add("таймер сна") }
    if (streamQuality.value.isExplicit) parts.add(streamQuality.value.label)
    // Отклонения поведения плеера — в том же бейдже: иначе включённый пропуск тишины
    // или выключенная пауза наушников не видны ни в шапке экрана, ни здесь.
    MusicExtraPolicy.badge(musicExtra.state)
        .takeIf { it != "по умолчанию" }
        ?.let(parts::add)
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
            body.addView(eqBandRow(band, curve[band], state.enabled))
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
    // Дедлайн живёт в процессном плеере (одноразовый Runnable), а не в настройке:
    // диалог лишь отражает его остаток и заводит/снимает.
    val sleepLeft = MusicPlaybackPolicy.sleepRemainingMs(
        MarsMusicPlayer.sleepDeadlineMs, System.currentTimeMillis(),
    )
    val activeMinutes = sleepLeft?.let { ((it + 59_999) / 60_000).toInt() } ?: 0
    MusicPlaybackPolicy.SLEEP_TIMER_MINUTES.forEach { minutes ->
        val selected = activeMinutes == minutes
        val pill = MarsDialog.pill(
            this,
            if (minutes == 0) "Выключен" else "$minutes мин",
            bg = if (selected) MarsTheme.ACCENT_BG else MarsTheme.SURFACE_SUBTLE,
            fg = if (selected) MarsTheme.ACCENT_TEXT else MarsTheme.TEXT_EM,
            border = if (selected) MarsTheme.ACCENT_BORDER else MarsTheme.BORDER_MUTED,
        ) {
            MarsMusicPlayer.setSleepTimer(minutes)
            updateEqIcon()
            renderSettingsBody(body)
        }
        body.addView(pill, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
    }
    // Честное ограничение: таймер живёт в процессе и сбрасывается его смертью.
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
        MarsMusicPlayer.sleepDeadlineMs != null ||
        streamQuality.value.isExplicit ||
        // Поведение плеера тоже считается: выключенная пауза наушников — отклонение,
        // которое обязано быть видно на шестерёнке, иначе его не найти.
        MusicExtraPolicy.badge(musicExtra.state) != "по умолчанию"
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
