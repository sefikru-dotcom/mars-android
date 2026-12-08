package ru.mars.mobile

import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Вкладка «Медиатека» (wave 24): единый вертикальный стек вместо отдельных пилюль —
 * «Избранное», «Плейлисты», «История», «Очередь» идут секциями друг за другом,
 * как в Яндекс Музыке. Поиск остаётся поверх всего через строку ввода.
 *
 * Секции рендерятся существующими загрузчиками ([loadFavorites], [loadPlaylists],
 * [loadHistory], [renderQueue]) — здесь только каркас: заголовки секций и
 * последовательная подгрузка данных.
 */

/** Рендер медиатеки: секции библиотеки одна за другой в одном скролле. */
internal fun MusicActivity.loadLibrary() {
    libraryJob?.cancel()
    job?.cancel()
    openPlaylist = null
    tracks = emptyList()
    resetList()
    showStatus(null)

    results.addView(libraryPlaceholder("Загружаем медиатеку…"))

    libraryJob = lifecycleScope.launch {
        val favs = withContext(Dispatchers.IO) {
            runCatching { repository.getFavorites() }.getOrNull() ?: emptyList()
        }
        val playlistsList = withContext(Dispatchers.IO) {
            runCatching { repository.getPlaylists() }.getOrNull() ?: emptyList()
        }
        val historyList = withContext(Dispatchers.IO) {
            runCatching { repository.getHistory() }.getOrNull() ?: emptyList()
        }
        playlists = playlistsList
        historyEntries = historyList
        favoriteIds.clear()
        favoriteIds += favs.map { it.id }

        renderLibraryContent(favs, playlistsList, historyList)
    }
}

private fun MusicActivity.renderLibraryContent(
    favs: List<ru.mars.network.model.MusicTrack>,
    playlistsList: List<ru.mars.network.model.Playlist>,
    historyList: List<ru.mars.network.model.HistoryEntry>,
) {
    tracks = emptyList()
    resetList()

    // — Избранное —
    results.addView(librarySectionTitle("Избранное", favs.size))
    if (favs.isEmpty()) {
        results.addView(libraryEmpty("В избранном пусто — нажмите сердечко на треке"))
    } else {
        favs.forEachIndexed { i, t ->
            results.addView(trackRow(t, i), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
        }
    }
    tracks = favs // tap по строке играет избранное с этой позиции
    results.addView(librarySpacer())

    // — Плейлисты —
    results.addView(librarySectionTitle("Плейлисты", playlistsList.size, action = "Создать") { promptCreatePlaylist() })
    if (playlistsList.isEmpty()) {
        results.addView(libraryEmpty("Плейлистов пока нет"))
    } else {
        playlistsList.forEach { pl -> results.addView(playlistCard(pl), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) }) }
    }
    results.addView(librarySpacer())

    // — История —
    results.addView(librarySectionTitle("История", historyList.size))
    if (historyList.isEmpty()) {
        results.addView(libraryEmpty("Вы ещё ничего не слушали"))
    } else {
        val now = System.currentTimeMillis()
        historyList.forEach { entry -> results.addView(historyCard(entry, now), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) }) }
    }
    results.addView(librarySpacer())

    // — Очередь —
    val queue = MarsMusicPlayer.tracks
    results.addView(librarySectionTitle("Очередь", queue.size, action = if (queue.isNotEmpty()) "Очистить" else null) {
        if (queue.isNotEmpty()) { MarsMusicPlayer.clearQueue(); loadLibrary() }
    })
    if (queue.isEmpty()) {
        results.addView(libraryEmpty("Очередь воспроизведения пуста"))
    } else {
        val activeIndex = MarsMusicPlayer.index
        queue.forEachIndexed { i, t -> results.addView(queueRow(t, i, i == activeIndex), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) }) }
    }
}

/** Заголовок секции медиатеки: жирный слева, опциональное действие справа. */
private fun MusicActivity.librarySectionTitle(
    title: String,
    count: Int,
    action: String? = null,
    onAction: (() -> Unit)? = null,
): View {
    val row = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(4), dp(10), dp(4), dp(6))
    }
    row.addView(TextView(this).apply {
        text = if (count > 0) "$title · $count" else title
        textSize = 17f
        setTextColor(MarsTheme.TEXT_STRONG)
        typeface = Typeface.DEFAULT_BOLD
        isSingleLine = true
    }, LinearLayout.LayoutParams(0, -2, 1f))
    if (action != null && onAction != null) {
        row.addView(TextView(this).apply {
            text = action
            textSize = 13f
            setTextColor(MarsTheme.ACCENT_TEXT)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = MarsTheme.button(this@librarySectionTitle, MarsTheme.ACCENT_BG, 10, MarsTheme.ACCENT)
            isClickable = true
            isFocusable = true
            setOnClickListener { onAction() }
        })
    }
    return row
}

private fun MusicActivity.libraryEmpty(text: String): TextView = TextView(this).apply {
    this.text = text
    textSize = 13f
    setTextColor(MarsTheme.TEXT_MUTED)
    setPadding(dp(4), dp(2), dp(4), dp(10))
}

private fun MusicActivity.librarySpacer(): View = View(this).also {
    it.layoutParams = LinearLayout.LayoutParams(-1, dp(6))
}

/** Строка очереди внутри медиатеки (активная подсвечена). */
private fun MusicActivity.queueRow(t: ru.mars.network.model.MusicTrack, index: Int, active: Boolean): View {
    val row = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(12), dp(8), dp(8), dp(8))
        background = MarsTheme.card(
            this@queueRow,
            if (active) MarsTheme.ACCENT_BG else MarsTheme.SURFACE,
            radiusDp = 12,
            strokeColor = if (active) MarsTheme.ACCENT else MarsTheme.BORDER,
        )
        isClickable = true
        isFocusable = true
        setOnClickListener { MarsMusicPlayer.playQueueAt(index) }
    }
    val image = android.widget.ImageView(this).apply {
        scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
        background = MarsTheme.card(this@queueRow, MarsTheme.SURFACE_SUBTLE, radiusDp = 6)
        clipToOutline = true
    }
    t.thumbnail?.takeIf { it.isNotBlank() }?.let { ImageLoader.load(it, image) }
    row.addView(image, LinearLayout.LayoutParams(dp(44), dp(44)))
    val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, dp(8), 0) }
    info.addView(TextView(this).apply {
        text = t.title
        textSize = 15f
        setTextColor(if (active) MarsTheme.ACCENT_TEXT else MarsTheme.TEXT_STRONG)
        typeface = if (active) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        isSingleLine = true
        ellipsize = android.text.TextUtils.TruncateAt.END
    })
    info.addView(TextView(this).apply {
        text = if (active && MarsMusicPlayer.isPlaying) "Сейчас играет · ${t.artist}" else "${t.artist} · ${t.duration}"
        textSize = 12f
        setTextColor(MarsTheme.TEXT_MUTED)
        isSingleLine = true
        ellipsize = android.text.TextUtils.TruncateAt.END
    })
    row.addView(info, LinearLayout.LayoutParams(0, -2, 1f))
    val playBtn = MarsTheme.circleIconButton(
        this, R.drawable.ic_play, "Играть: ${t.title}",
        bg = if (active) MarsTheme.ACCENT else MarsTheme.SURFACE_SUBTLE,
        iconTint = if (active) MarsTheme.TEXT_STRONG else MarsTheme.ACCENT,
        sizeDp = 34,
    ).apply { setOnClickListener { MarsMusicPlayer.playQueueAt(index) } }
    row.addView(playBtn, LinearLayout.LayoutParams(dp(34), dp(34)))
    return row
}
