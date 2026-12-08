package ru.mars.mobile

import android.content.res.ColorStateList
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import ru.mars.network.model.MusicTrack

/**
 * Контекстное «быстрое меню» трека (wave 24, виток 3): долгий тап по строке вместо
 * диалога открывает нижний лист (bottom sheet) с действиями над треком —
 * «Играть сейчас», «В очередь», «Радио по треку», «Добавить в избранное», 
 * «Текст песни», «К исполнителю», «Добавить в плейлист».
 *
 * Решения (which actions видимы) — чистая [TrackActionsPolicy], лист — тонкий слой.
 */

/** Одно действие в нижнем листе. */
data class TrackActionItem(
    val iconRes: Int,
    val label: String,
    val onTap: () -> Unit,
)

/** Чистая политика: какие действия доступны для трека в текущем состоянии плеера. */
object TrackActionsPolicy {
    /**
     * Действия листа для [track]. Порядок сверху вниз — по частоте использования:
     * играть, очередь, радио, избранное, текст, исполнитель, плейлист.
     */
    fun actionsFor(
        track: MusicTrack,
        isFavorite: Boolean,
        isCurrent: Boolean,
        isPlaying: Boolean,
    ): List<TrackActionItem> = listOfNotNull(
        TrackActionItem(R.drawable.ic_play, if (isCurrent && isPlaying) "Пауза" else "Играть сейчас", {}),
        TrackActionItem(R.drawable.ic_playlist_add, "В очередь", {}),
        TrackActionItem(R.drawable.ic_radio, "Радио по треку", {}),
        TrackActionItem(
            if (isFavorite) R.drawable.ic_favorite else R.drawable.ic_favorite_border,
            if (isFavorite) "Убрать из избранного" else "В избранное",
            {},
        ),
        TrackActionItem(R.drawable.ic_lyrics, "Текст песни", {}),
        TrackActionItem(R.drawable.ic_music, "К исполнителю", {}),
        TrackActionItem(R.drawable.ic_add, "Добавить в плейлист", {}),
    )
}

/**
 * Открывает нижний лист действий над треком: шапка с обложкой + список действий.
 * [items] — уже привязанные к реальным обработчикам действия из [TrackActionsPolicy].
 */
internal fun MusicActivity.showTrackActions(
    track: MusicTrack,
    items: List<TrackActionItem>,
    isFav: Boolean,
    isCurrent: Boolean,
    isPlaying: Boolean,
) {
    val sheet = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = MarsTheme.card(this@showTrackActions, MarsTheme.SURFACE_CARD, radiusDp = 18, strokeColor = MarsTheme.BORDER)
        setPadding(dp(8), dp(10), dp(8), dp(12))
    }

    // Шапка листа: обложка + название + артист
    val head = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(8), dp(4), dp(8), dp(10))
    }
    val cover = ImageView(this).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        background = MarsTheme.card(this@showTrackActions, MarsTheme.SURFACE_SUBTLE, radiusDp = 8)
        clipToOutline = true
    }
    track.thumbnail?.takeIf { it.isNotBlank() }?.let { ImageLoader.load(it, cover) }
    head.addView(cover, LinearLayout.LayoutParams(dp(44), dp(44)))
    val headInfo = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(10), 0, 0, 0)
    }
    headInfo.addView(TextView(this).apply {
        text = track.title
        textSize = 14f
        setTextColor(MarsTheme.TEXT_STRONG)
        typeface = Typeface.DEFAULT_BOLD
        isSingleLine = true
        ellipsize = android.text.TextUtils.TruncateAt.END
    })
    headInfo.addView(TextView(this).apply {
        text = "${track.artist} · ${track.duration}"
        textSize = 12f
        setTextColor(MarsTheme.TEXT_MUTED)
        isSingleLine = true
        ellipsize = android.text.TextUtils.TruncateAt.END
    })
    head.addView(headInfo, LinearLayout.LayoutParams(0, -2, 1f))
    sheet.addView(head, LinearLayout.LayoutParams(-1, -2))

    // Действия
    items.forEach { item ->
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            isClickable = true
            isFocusable = true
            contentDescription = item.label
            setOnClickListener {
                dismissTrackActions()
                item.onTap()
            }
        }
        row.addView(ImageView(this).apply {
            setImageDrawable(ContextCompat.getDrawable(this@showTrackActions, item.iconRes))
            imageTintList = ColorStateList.valueOf(MarsTheme.TEXT)
        }, LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(14) })
        row.addView(TextView(this).apply {
            text = item.label
            textSize = 15f
            setTextColor(MarsTheme.TEXT)
            isSingleLine = true
        }, LinearLayout.LayoutParams(0, -2, 1f))
        sheet.addView(row, LinearLayout.LayoutParams(-1, -2))
    }

    // Лист — диалог снизу экрана (единый слой диалогов проекта: нижний лист на телефоне).
    trackActionsDialog = android.app.Dialog(this, android.R.style.Theme_Black_NoTitleBar).apply {
        setContentView(sheet)
        window?.setBackgroundDrawableResource(android.R.color.transparent)
        window?.setGravity(Gravity.BOTTOM)
        window?.setLayout(-1, -2)
        setOnCancelListener { dismissTrackActions() }
        show()
    }
}

/** Закрывает открытый лист действий трека. */
internal fun MusicActivity.dismissTrackActions() {
    trackActionsDialog?.dismiss()
    trackActionsDialog = null
}

/**
 * Нижний лист с реальными обработчиками: «Играть сейчас» стартует очередь с этого
 * трека, «В очередь» докидывает, «Радио» запускает радио, избранное/текст/исполнитель/
 * плейлист — соответствующие существующие действия экрана.
 */
internal fun MusicActivity.showTrackActionsWithDefaults(track: MusicTrack, index: Int) {
    val isFav = favoriteIds.contains(track.id)
    val isCurrent = MarsMusicPlayer.currentTrack?.id == track.id
    val isPlaying = MarsMusicPlayer.isPlaying
    val items = TrackActionsPolicy.actionsFor(track, isFav, isCurrent, isPlaying)

    // Привязываем реальные обработчики по порядку действий политики.
    val handlers = listOf<() -> Unit>(
        { onTrackRowClicked(index) },
        { onQueueAddClicked(track) },
        { onRadioClickedFor(track) },
        { heartButtons[track.id]?.firstOrNull()?.let { btn -> onHeartClicked(track, btn) } },
        { onLyricsClickedFor(track) },
        { onArtistClicked(track.artist) },
        { promptAddToPlaylist(track) },
    )
    val bound = items.zip(handlers).map { (item, handler) -> item.copy(onTap = handler) }
    showTrackActionsSheet(track, bound)
}

/** «Радио по треку» из листа: если трек не текущий — сначала играем его, потом радио. */
internal fun MusicActivity.onRadioClickedFor(track: MusicTrack) {
    if (MarsMusicPlayer.currentTrack?.id != track.id) {
        MarsMusicPlayer.playTrack(tracks.indexOfFirst { it.id == track.id }.takeIf { it >= 0 } ?: 0, tracks)
    }
    onRadioClicked()
}

/** «Текст песни» из листа для произвольного трека. */
internal fun MusicActivity.onLyricsClickedFor(track: MusicTrack) {
    if (MarsMusicPlayer.currentTrack?.id != track.id) return // текст — только для текущего, как и в баре
    onLyricsClicked()
}

/** Внутренний лист с уже привязанными действиями ( UI-слой над [TrackActionsPolicy] ). */
internal fun MusicActivity.showTrackActionsSheet(track: MusicTrack, items: List<TrackActionItem>) {
    val isFav = favoriteIds.contains(track.id)
    val isCurrent = MarsMusicPlayer.currentTrack?.id == track.id
    val isPlaying = MarsMusicPlayer.isPlaying
    showTrackActions(track, items, isFav, isCurrent, isPlaying)
}

/** Диалог нижнего листа (null, когда закрыт). */
internal var MusicActivity.trackActionsDialog: android.app.Dialog?
    get() = trackActionsDialogField
    set(value) { trackActionsDialogField = value }