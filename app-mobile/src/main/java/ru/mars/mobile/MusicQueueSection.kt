package ru.mars.mobile

import android.graphics.Typeface
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * «Очередь»: живой список очереди воспроизведения.
 *
 * Вынесено из [MusicActivity] (шаг 7 раскладки) как internal-расширения:
 * состояние остаётся в полях экрана, здесь только рендер. Строки перерисовываются
 * из `onStateChanged`, поэтому активная позиция читается напрямую у [MarsMusicPlayer].
 */

/**
 * Renders the live playback queue from [MarsMusicPlayer]: header with a clear action,
 * then one row per queued track. The active track gets an accent border and accent
 * title; tapping a row jumps to it, the trash button removes it from the queue.
 */
internal fun MusicActivity.renderQueue() {
    tracks = emptyList() // stale chart cards must not stay clickable under the queue
    resetList()

    val queue = MarsMusicPlayer.tracks
    if (queue.isEmpty()) {
        results.addView(TextView(this).apply {
            text = "Очередь воспроизведения пуста"
            setTextColor(MarsTheme.TEXT_MUTED)
            gravity = Gravity.CENTER
            setPadding(0, dp(32), 0, dp(32)) // визуальный ритм пустого состояния, не сетка
        })
        return
    }

    // Header: queue size + clear action
    val headerRow = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(MarsTheme.SPACE_XS_DP), 0, dp(MarsTheme.SPACE_XS_DP), dp(MarsTheme.SPACE_MD_DP))
    }
    headerRow.addView(TextView(this).apply {
        text = "В очереди: ${queue.size}"
        textSize = MarsTheme.TEXT_LABEL_SP
        setTextColor(MarsTheme.TEXT_MUTED)
    }, LinearLayout.LayoutParams(0, -2, 1f))
    val clearQueueBtn = TextView(this).apply {
        text = "Очистить очередь"
        textSize = MarsTheme.TEXT_LABEL_SP
        setTextColor(MarsTheme.ACCENT_TEXT)
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        setPadding(dp(MarsTheme.SPACE_LG_DP), dp(MarsTheme.SPACE_SM_DP), dp(MarsTheme.SPACE_LG_DP), dp(MarsTheme.SPACE_SM_DP))
        background = MarsTheme.button(this@renderQueue, MarsTheme.ACCENT_BG, 10, MarsTheme.ACCENT)
        isClickable = true
        isFocusable = true
        setOnClickListener {
            MarsMusicPlayer.clearQueue()
            renderQueue()
        }
    }
    headerRow.addView(clearQueueBtn, LinearLayout.LayoutParams(-2, -2))
    results.addView(headerRow, LinearLayout.LayoutParams(-1, -2))

    val activeIndex = MarsMusicPlayer.index
    queue.forEachIndexed { i, t ->
        val active = i == activeIndex
        val row = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(MarsTheme.SPACE_MD_DP), dp(MarsTheme.SPACE_SM_DP), dp(MarsTheme.SPACE_SM_DP), dp(MarsTheme.SPACE_SM_DP))
            background = MarsTheme.card(
                this@renderQueue,
                if (active) MarsTheme.ACCENT_BG else MarsTheme.SURFACE,
                radiusDp = MarsTheme.RADIUS_CARD_DP,
                strokeColor = if (active) MarsTheme.ACCENT else MarsTheme.BORDER
            )
            setOnClickListener { MarsMusicPlayer.playQueueAt(i) }
        }

        val image = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = MarsTheme.card(this@renderQueue, MarsTheme.SURFACE_SUBTLE, radiusDp = MarsTheme.RADIUS_CHIP_DP)
            clipToOutline = true
        }
        val thumb = t.thumbnail
        if (!thumb.isNullOrBlank()) ImageLoader.load(thumb, image)
        row.addView(image, LinearLayout.LayoutParams(dp(44), dp(44)))

        val trackInfo = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(MarsTheme.SPACE_MD_DP), 0, dp(MarsTheme.SPACE_SM_DP), 0)
        }
        trackInfo.addView(TextView(this).apply {
            text = t.title
            textSize = MarsTheme.TEXT_BODY_SP
            setTextColor(if (active) MarsTheme.ACCENT_TEXT else MarsTheme.TEXT_STRONG)
            typeface = if (active) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            isSingleLine = true
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        trackInfo.addView(TextView(this).apply {
            text = if (active && MarsMusicPlayer.isPlaying) "Сейчас играет · ${t.artist}" else "${t.artist} · ${t.duration}"
            textSize = MarsTheme.TEXT_LABEL_SP
            setTextColor(MarsTheme.TEXT_MUTED)
            isSingleLine = true
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        row.addView(trackInfo, LinearLayout.LayoutParams(0, -2, 1f))

        // Quick jump to this queue position
        val jumpBtn = MarsTheme.circleIconButton(
            this,
            R.drawable.ic_play,
            "Перейти к треку",
            bg = if (active) MarsTheme.ACCENT else MarsTheme.SURFACE_SUBTLE,
            iconTint = if (active) MarsTheme.TEXT_STRONG else MarsTheme.ACCENT,
            sizeDp = 34
        ).apply {
            setOnClickListener { MarsMusicPlayer.playQueueAt(i) }
        }
        row.addView(jumpBtn, LinearLayout.LayoutParams(dp(34), dp(34)))

        // Remove this track from the queue
        val removeBtn = MarsTheme.circleIconButton(
            this,
            R.drawable.ic_trash,
            "Убрать из очереди",
            bg = MarsTheme.SURFACE_SUBTLE,
            iconTint = MarsTheme.TEXT_MUTED,
            sizeDp = 34
        ).apply {
            setOnClickListener {
                val removed = MarsMusicPlayer.removeFromQueue(i)
                if (removed != null) showStatus("Удалено из очереди: ${removed.title}")
                renderQueue()
            }
        }
        row.addView(removeBtn, LinearLayout.LayoutParams(dp(34), dp(34)).apply { marginStart = dp(6) }) // оптическая компенсация: плотный ряд иконок очереди

        results.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) }) // оптическая компенсация: плотные строки очереди
    }
}
