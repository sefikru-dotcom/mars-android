package ru.mars.mobile

import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView

/**
 * Секции «Чат» и «Голос» экрана «Настройки» (волна 41).
 *
 * Почему отдельным файлом, а не в [SettingsActivity]: экран уже 630 строк, и
 * добавление ещё пяти секций сделало бы его файлом-свалкой. Здесь — только
 * разметка, все тексты и правила в [SettingsExtraPolicy].
 *
 * ВАЖНО про prefs-файлы: каждая настройка пишется в ТОТ ЖЕ файл, который читает
 * её потребитель, иначе тумблер выглядит рабочим, но ничего не меняет:
 * - режим отображения хода → `mars-activity-mode` (читает [ChatInitSection]);
 * - автосжатие → `mars-auto-compression` (читает [ChatInitSection]);
 * - темп речи → [VoiceProsodyPrefs] (читает [ChatActivity]).
 */

/** Строка выбора из нескольких значений: подпись + ряд «таблеток». */
internal fun buildChoiceRow(
    context: Context,
    label: String,
    hint: String,
    options: List<Pair<String, Boolean>>,
    onPick: (Int) -> Unit,
): LinearLayout = LinearLayout(context).apply {
    orientation = LinearLayout.VERTICAL
    setPadding(
        MarsTheme.dp(context, MarsTheme.SPACE_MD_DP),
        MarsTheme.dp(context, MarsTheme.SPACE_MD_DP),
        MarsTheme.dp(context, MarsTheme.SPACE_MD_DP),
        MarsTheme.dp(context, MarsTheme.SPACE_MD_DP),
    )
    addView(TextView(context).apply {
        text = label
        textSize = MarsTheme.TEXT_BODY_SP
        setTextColor(MarsTheme.TEXT_STRONG)
    })
    addView(TextView(context).apply {
        text = hint
        textSize = MarsTheme.TEXT_LABEL_SP
        setTextColor(MarsTheme.TEXT_MUTED)
        setPadding(0, MarsTheme.dp(context, MarsTheme.SPACE_XS_DP), 0, 0)
    })

    val row = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(0, MarsTheme.dp(context, MarsTheme.SPACE_SM_DP), 0, 0)
    }
    options.forEachIndexed { index, (title, selected) ->
        val chip = TextView(context).apply {
            text = title
            textSize = MarsTheme.TEXT_LABEL_SP
            gravity = Gravity.CENTER
            setTextColor(if (selected) MarsTheme.ACCENT_TEXT else MarsTheme.TEXT_EM)
            background = MarsTheme.button(
                context,
                if (selected) MarsTheme.ACCENT_BG else MarsTheme.SURFACE_SUBTLE,
                radiusDp = MarsTheme.RADIUS_CHIP_DP,
                strokeColor = if (selected) MarsTheme.ACCENT_BORDER else MarsTheme.BORDER_MUTED,
            )
            val padH = MarsTheme.dp(context, MarsTheme.SPACE_MD_DP)
            setPadding(padH, MarsTheme.dp(context, MarsTheme.SPACE_SM_DP), padH, MarsTheme.dp(context, MarsTheme.SPACE_SM_DP))
            isClickable = true
            isFocusable = true
            minimumHeight = MarsTheme.dp(context, MarsTheme.TOUCH_TARGET_DP)
            contentDescription = "$label: $title"
            setOnClickListener { onPick(index) }
        }
        row.addView(chip, LinearLayout.LayoutParams(-2, -2).apply {
            marginEnd = MarsTheme.dp(context, MarsTheme.SPACE_XS_DP)
        })
    }
    addView(row, LinearLayout.LayoutParams(-1, -2))
}

/**
 * Секция «Чат»: показ хода модели и автосжатие контекста.
 *
 * Оба значения уже действуют в чате; здесь они получают видимое место, чтобы их
 * не приходилось искать в шапке диалога.
 */
internal fun SettingsActivity.buildChatSection(): LinearLayout {
    val card = buildCard()
    val dp = { v: Int -> MarsTheme.dp(this, v) }

    // Подзаголовок внутри карточки: «ПОКАЗ ХОДА» отделяет режим от автосжатия,
    // иначе два разных по смыслу пункта читались бы одной кучей.
    card.addView(buildExtraCardCaption(this, SettingsExtraPolicy.ACTIVITY_MODE_SECTION))
    val modeSelection = ActivityModeSelection(
        PrefsActivityModeStorage(getSharedPreferences("mars-activity-mode", Context.MODE_PRIVATE)),
    )
    card.addView(buildChoiceRow(
        context = this,
        label = "Показ хода",
        hint = modeSelection.buttonDescription(),
        options = ActivityDisplayMode.values().map { mode -> mode.label to (mode == modeSelection.current) },
        onPick = { index ->
            val mode = ActivityDisplayMode.values()[index]
            modeSelection.select(mode)
            // Перерисовка секции целиком: подсказка и подсветка меняются вместе.
            rebuildChatSection()
        },
    ))

    val divider = LinearLayout(this).apply {
        setBackgroundColor(MarsTheme.BORDER_MUTED)
    }
    card.addView(divider, LinearLayout.LayoutParams(-1, dp(1)).apply {
        setMargins(dp(MarsTheme.SPACE_MD_DP), 0, dp(MarsTheme.SPACE_MD_DP), 0)
    })

    // Второй подзаголовок: «КОНТЕКСТ ДИАЛОГА» — про сжатие, а не про показ хода.
    card.addView(buildExtraCardCaption(this, SettingsExtraPolicy.AUTO_COMPRESSION_SECTION))
    val compression = PrefsAutoCompressionStorage(
        getSharedPreferences("mars-auto-compression", Context.MODE_PRIVATE),
    ).load()
    card.addView(buildToggleRow(
        label = "Сжимать контекст автоматически",
        hint = SettingsExtraPolicy.autoCompressionHint(compression.enabled, compression.thresholdPercent),
        checked = compression.enabled,
    ) { enabled ->
        compressionStorage().save(compression.copy(enabled = enabled))
        rebuildChatSection()
    })
    card.addView(buildThresholdSlider(compression.thresholdPercent))
    return card
}

/** Ползунок порога: только когда автосжатие включено — иначе это неработающий контрол. */
private fun SettingsActivity.buildThresholdSlider(current: Int): LinearLayout {
    val dp = { v: Int -> MarsTheme.dp(this, v) }
    val compression = compressionStorage().load()
    val row = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(MarsTheme.SPACE_MD_DP), 0, dp(MarsTheme.SPACE_MD_DP), dp(MarsTheme.SPACE_MD_DP))
        visibility = if (compression.enabled) LinearLayout.VISIBLE else LinearLayout.GONE
    }
    val caption = TextView(this).apply {
        text = "Порог · ${compression.thresholdPercent}%"
        textSize = MarsTheme.TEXT_LABEL_SP
        setTextColor(MarsTheme.TEXT_MUTED)
    }
    row.addView(caption)
    val seek = SeekBar(this).apply {
        max = 95 - 50
        progress = (compression.thresholdPercent - 50).coerceIn(0, 45)
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar?, value: Int, fromUser: Boolean) {
                if (!fromUser) return
                val threshold = SettingsExtraPolicy.snapThreshold(50 + value)
                caption.text = "Порог · $threshold%"
                compressionStorage().save(compression.copy(thresholdPercent = threshold))
            }

            override fun onStartTrackingTouch(bar: SeekBar?) {}
            override fun onStopTrackingTouch(bar: SeekBar?) {}
        })
    }
    row.addView(seek, LinearLayout.LayoutParams(-1, -2))
    return row
}

/** Хранилище автосжатия — единственный владелец prefs-файла в этом файле. */
internal fun SettingsActivity.compressionStorage(): PrefsAutoCompressionStorage =
    PrefsAutoCompressionStorage(
        getSharedPreferences("mars-auto-compression", Context.MODE_PRIVATE),
    )

/**
 * Секция «Голос»: темп речи. Перебивание и wake word уже размечает основной экран —
 * сюда добавляется только то, чего не было.
 */
internal fun SettingsActivity.buildVoiceRateSection(): LinearLayout {
    val card = buildCard()
    val prosody = VoiceProsodyPrefs(this).load()
    val current = SettingsExtraPolicy.nearestRate(prosody.speed)
    card.addView(buildExtraCardCaption(this, SettingsExtraPolicy.VOICE_RATE_SECTION))
    card.addView(buildChoiceRow(
        context = this,
        label = "Темп речи",
        hint = if (current == 1.0f) "Обычный темп" else SettingsExtraPolicy.rateLabel(current),
        options = SettingsExtraPolicy.VOICE_RATES.map { rate ->
            SettingsExtraPolicy.rateLabel(rate) to (rate == current)
        },
        onPick = { index ->
            val rate = SettingsExtraPolicy.VOICE_RATES[index]
            pausedProsody().withSpeed(rate).let { VoiceProsodyPrefs(this).save(it) }
            rebuildVoiceRateSection()
        },
    ))
    return card
}

/**
 * Сохранение темпа без потери выбранного голоса: [VoiceProsody.withSpeed] копирует
 * остальные поля, а прямая сборка нового объекта стёрла бы голос.
 */
private fun SettingsActivity.pausedProsody(): VoiceProsody = VoiceProsodyPrefs(this).load()

/** Перерисовка секции на месте: подсветка ступени меняется вместе с подсказкой. */
private fun SettingsActivity.rebuildChatSection() {
    val container = chatSectionSlot() ?: return
    container.removeAllViews()
    container.addView(buildChatSection(), LinearLayout.LayoutParams(-1, -2))
}

private fun SettingsActivity.rebuildVoiceRateSection() {
    val container = voiceRateSlot() ?: return
    container.removeAllViews()
    container.addView(buildVoiceRateSection(), LinearLayout.LayoutParams(-1, -2))
}

/**
 * Заголовок секции в стиле экрана. Дублирован из Activity, потому что
 * `buildSectionHeader` объявлен private там, а секции живут в этом файле.
 */
internal fun buildExtraSectionHeader(context: Context, title: String): TextView =
    TextView(context).apply {
        text = title
        textSize = MarsTheme.TEXT_CAPTION_SP
        setTextColor(MarsTheme.TEXT_MUTED)
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        letterSpacing = 0.08f
        setPadding(
            MarsTheme.dp(context, MarsTheme.SPACE_XS_DP),
            MarsTheme.dp(context, MarsTheme.SPACE_LG_DP),
            MarsTheme.dp(context, MarsTheme.SPACE_XS_DP),
            MarsTheme.dp(context, MarsTheme.SPACE_SM_DP),
        )
    }

/**
 * Подзаголовок ВНУТРИ карточки: мельче и без верхнего отступа, чтобы он читался
 * как часть группы, а не как ещё одна секция экрана.
 */
internal fun buildExtraCardCaption(context: Context, title: String): TextView =
    TextView(context).apply {
        text = title
        textSize = MarsTheme.TEXT_CAPTION_SP
        setTextColor(MarsTheme.TEXT_MUTED)
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        letterSpacing = 0.08f
        setPadding(
            MarsTheme.dp(context, MarsTheme.SPACE_MD_DP),
            MarsTheme.dp(context, MarsTheme.SPACE_MD_DP),
            MarsTheme.dp(context, MarsTheme.SPACE_MD_DP),
            0,
        )
    }
