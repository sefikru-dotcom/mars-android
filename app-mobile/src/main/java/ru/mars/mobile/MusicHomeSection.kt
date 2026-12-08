package ru.mars.mobile

import android.content.res.ColorStateList
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.mars.network.model.MusicFolder
import ru.mars.network.model.MusicHome
import ru.mars.network.model.MusicShelf
import ru.mars.network.model.MusicTrack

/**
 * Вкладка «Главная» (wave 24): главный экран в духе Яндекс Музыки —
 * hero-баннер с текущим/рекомендованным треком, горизонтальные карусели
 * (миксы-папки, топ исполнителей, недавно слушали) и вертикальные полки
 * персональной ленты.
 *
 * Все пропорции и решения вынесены в чистую [MusicHomePolicy] — здесь только
 * отрисовка того, что вернул сервер через [ru.mars.network.repository.MusicRepository.getHomePage].
 */

/** Загрузка и рендер главного экрана. */
internal fun MusicActivity.loadHome() = loadHomePage()

/** Реальный рендер главной страницы: вызывается из [loadHomePage]. */
internal fun MusicActivity.loadHomePage() {
    job?.cancel()
    showLoading()
    job = lifecycleScope.launch {
        val fetched = withContext(Dispatchers.IO) { runCatching { repository.getHomePage() } }
        fetched.onSuccess { page -> renderHomePage(page) }.onFailure {
            showHomeError()
        }
    }
}

/**
 * Рендер главной: hero (если есть) → карусель миксов → карусель исполнителей →
 * «Недавно слушали» → персональные полки. Пустые блоки пропускаются политикой.
 */
internal fun MusicActivity.renderHomePage(page: MusicHome) {
    tracks = emptyList()
    resetList()
    showStatus(null)

    // Hero-баннер
    page.hero?.let { results.addView(heroCard(it), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) }) }

    // Карусель папок-миксов
    val folders = MusicHomePolicy.visibleFolders(page.folders)
    if (folders.isNotEmpty()) {
        results.addView(sectionTitle(MusicHomePolicy.FOLDERS_TITLE))
        results.addView(folderCarousel(folders), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) })
    }

    // Карусель топ-исполнителей
    val artists = MusicHomePolicy.visibleArtists(page.artists)
    if (artists.isNotEmpty()) {
        results.addView(sectionTitle(MusicHomePolicy.ARTISTS_TITLE))
        results.addView(artistCarousel(artists), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) })
    }

    // Недавно слушали — горизонтальная лента карточек-треков
    val recent = MusicHomePolicy.visibleRecent(page.recent)
    if (recent.isNotEmpty()) {
        results.addView(sectionTitle(MusicHomePolicy.RECENT_TITLE))
        results.addView(trackCarousel(recent) { t -> playHomeTrack(recent, t) }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) })
    }

    // Персональные полки вертикальными списками
    val shelves = MusicHomePolicy.visibleShelves(page.shelves)
    shelves.forEach { shelf ->
        results.addView(sectionTitle(shelf.title), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(4) })
        shelf.items.forEachIndexed { i, t ->
            val globalIndex = homeQueueIndex(page, shelf, i)
            results.addView(trackRow(t, globalIndex), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
        }
        results.addView(View(this), LinearLayout.LayoutParams(-1, dp(8)))
    }

    // Очередь главной = все треки всех видимых блоков в порядке рендера
    tracks = MusicHomePolicy.homePlaybackQueue(page)
    if (shelves.isEmpty() && page.hero == null && folders.isEmpty() && artists.isEmpty() && recent.isEmpty()) {
        results.addView(libraryPlaceholder("Пока пусто — включите пару треков, и лента наполнится"))
    }
}

/** Глобальный индекс трека в очереди главной (для tap-to-play с правильной позиции). */
private fun MusicActivity.homeQueueIndex(page: MusicHome, shelf: MusicShelf, indexInShelf: Int): Int {
    val queue = MusicHomePolicy.homePlaybackQueue(page)
    val track = shelf.items.getOrNull(indexInShelf) ?: return 0
    return queue.indexOfFirst { it.id == track.id }.takeIf { it >= 0 } ?: 0
}

/** Тап по карточке в карусели «Недавно слушали»: играем ленту с этого трека. */
private fun MusicActivity.playHomeTrack(recent: List<MusicTrack>, track: MusicTrack) {
    val queue = MusicHomePolicy.homePlaybackQueue(MusicHome(recent = recent))
    val index = queue.indexOfFirst { it.id == track.id }.takeIf { it >= 0 } ?: 0
    MarsMusicPlayer.playTrack(index, queue)
}

/** Заголовок секции главной страницы. */
private fun MusicActivity.sectionTitle(title: String): TextView = TextView(this).apply {
    text = title
    textSize = 17f
    setTextColor(MarsTheme.TEXT_STRONG)
    typeface = Typeface.DEFAULT_BOLD
    setPadding(dp(4), dp(8), dp(4), dp(6))
}

/**
 * Hero-баннер: большая обложка слева, название/артист и акцентная кнопка play справа,
 * на стеклянной карточке с радиусом 20dp.
 */
private fun MusicActivity.heroCard(track: MusicTrack): View {
    val card = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = MarsTheme.card(this@heroCard, MarsTheme.SURFACE_CARD, radiusDp = 20, strokeColor = MarsTheme.BORDER)
        setPadding(dp(14), dp(14), dp(14), dp(14))
        isClickable = true
        isFocusable = true
        setOnClickListener {
            val queue = tracks.ifEmpty { listOf(track) }
            val index = queue.indexOfFirst { it.id == track.id }.takeIf { it >= 0 } ?: 0
            MarsMusicPlayer.playTrack(index, queue)
        }
    }
    val cover = ImageView(this).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        background = MarsTheme.card(this@heroCard, MarsTheme.SURFACE_SUBTLE, radiusDp = 14)
        clipToOutline = true
    }
    track.thumbnail?.takeIf { it.isNotBlank() }?.let { ImageLoader.load(it, cover) }
    card.addView(cover, LinearLayout.LayoutParams(dp(84), dp(84)))

    val info = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(14), 0, dp(8), 0)
    }
    info.addView(TextView(this).apply {
        text = "Сейчас у всех на слуху"
        textSize = 11f
        setTextColor(MarsTheme.ACCENT_TEXT)
        typeface = Typeface.DEFAULT_BOLD
        isSingleLine = true
    })
    info.addView(TextView(this).apply {
        text = track.title
        textSize = 17f
        setTextColor(MarsTheme.TEXT_STRONG)
        typeface = Typeface.DEFAULT_BOLD
        isSingleLine = true
        ellipsize = android.text.TextUtils.TruncateAt.END
        setPadding(0, dp(2), 0, 0)
    })
    info.addView(TextView(this).apply {
        text = "${track.artist} · ${track.duration}"
        textSize = 13f
        setTextColor(MarsTheme.TEXT_MUTED)
        isSingleLine = true
        ellipsize = android.text.TextUtils.TruncateAt.END
        setPadding(0, dp(2), 0, 0)
    })
    card.addView(info, LinearLayout.LayoutParams(0, -2, 1f))

    val playBtn = MarsTheme.circleIconButton(
        this, R.drawable.ic_play, "Слушать: ${track.title}",
        bg = MarsTheme.ACCENT, iconTint = MarsTheme.TEXT_STRONG, sizeDp = 44, strokeColor = 0,
    )
    card.addView(playBtn, LinearLayout.LayoutParams(dp(44), dp(44)))
    return card
}

/** Горизонтальная карусель папок-миксов: квадратная обложка + тег + название. */
private fun MusicActivity.folderCarousel(folders: List<MusicFolder>): View {
    val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    val scroll = HorizontalScrollView(this).apply {
        isHorizontalScrollBarEnabled = false
        addView(row, ViewGroup.LayoutParams(-2, -2))
    }
    folders.forEach { folder ->
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = MarsTheme.card(this@folderCarousel, MarsTheme.SURFACE, radiusDp = 16, strokeColor = MarsTheme.BORDER)
            setPadding(dp(10), dp(10), dp(10), dp(10))
            isClickable = true
            isFocusable = true
            contentDescription = "Микс: ${folder.title}"
            setOnClickListener { openFolder(folder) }
        }
        val cover = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = MarsTheme.card(this@folderCarousel, MarsTheme.SURFACE_SUBTLE, radiusDp = 12)
            clipToOutline = true
        }
        folder.cover?.takeIf { it.isNotBlank() }?.let { ImageLoader.load(it, cover) }
        card.addView(cover, LinearLayout.LayoutParams(dp(120), dp(120)))
        folder.tag?.let { tag ->
            card.addView(TextView(this).apply {
                text = tag
                textSize = 10f
                setTextColor(MarsTheme.ACCENT_TEXT)
                typeface = Typeface.DEFAULT_BOLD
                isSingleLine = true
                setPadding(0, dp(6), 0, 0)
            })
        }
        card.addView(TextView(this).apply {
            text = folder.title
            textSize = 13f
            setTextColor(MarsTheme.TEXT_STRONG)
            typeface = Typeface.DEFAULT_BOLD
            isSingleLine = true
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, dp(2), 0, 0)
        })
        card.addView(TextView(this).apply {
            text = if (folder.count > 0) "${folder.count} треков" else (folder.desc ?: "")
            textSize = 11f
            setTextColor(MarsTheme.TEXT_MUTED)
            isSingleLine = true
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        row.addView(card, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(10) })
    }
    return scroll
}

/** Горизонтальная карусель исполнителей: круглый аватар + имя. */
private fun MusicActivity.artistCarousel(artists: List<ru.mars.network.model.MusicArtistChip>): View {
    val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    val scroll = HorizontalScrollView(this).apply {
        isHorizontalScrollBarEnabled = false
        addView(row, ViewGroup.LayoutParams(-2, -2))
    }
    artists.forEach { artist ->
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            isClickable = true
            isFocusable = true
            contentDescription = "Исполнитель: ${artist.name}"
            setOnClickListener { onArtistClicked(artist.name) }
        }
        val avatar = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = MarsTheme.card(this@artistCarousel, MarsTheme.SURFACE_SUBTLE, radiusDp = 999)
            clipToOutline = true
        }
        artist.thumbnail?.takeIf { it.isNotBlank() }?.let { ImageLoader.load(it, avatar) }
        col.addView(avatar, LinearLayout.LayoutParams(dp(72), dp(72)))
        col.addView(TextView(this).apply {
            text = artist.name
            textSize = 12f
            setTextColor(MarsTheme.TEXT)
            isSingleLine = true
            ellipsize = android.text.TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
            setPadding(0, dp(6), 0, 0)
            maxWidth = dp(88)
        })
        row.addView(col, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(14) })
    }
    return scroll
}

/** Горизонтальная карусель треков: квадратная обложка 132dp + название + артист. */
private fun MusicActivity.trackCarousel(
    items: List<MusicTrack>,
    onPlay: (MusicTrack) -> Unit,
): View {
    val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    val scroll = HorizontalScrollView(this).apply {
        isHorizontalScrollBarEnabled = false
        addView(row, ViewGroup.LayoutParams(-2, -2))
    }
    items.forEach { t ->
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true
            isFocusable = true
            contentDescription = "${t.title} — ${t.artist}"
            setOnClickListener { onPlay(t) }
        }
        val cover = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = MarsTheme.card(this@trackCarousel, MarsTheme.SURFACE, radiusDp = 14, strokeColor = MarsTheme.BORDER)
            clipToOutline = true
        }
        t.thumbnail?.takeIf { it.isNotBlank() }?.let { ImageLoader.load(it, cover) }
        card.addView(cover, LinearLayout.LayoutParams(dp(132), dp(132)))
        card.addView(TextView(this).apply {
            text = t.title
            textSize = 13f
            setTextColor(MarsTheme.TEXT_STRONG)
            isSingleLine = true
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, dp(6), 0, 0)
            maxWidth = dp(132)
        })
        card.addView(TextView(this).apply {
            text = t.artist
            textSize = 11f
            setTextColor(MarsTheme.TEXT_MUTED)
            isSingleLine = true
            ellipsize = android.text.TextUtils.TruncateAt.END
            maxWidth = dp(132)
        })
        row.addView(card, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(10) })
    }
    return scroll
}

/** Открытие папки-микса: грузим её треки поиском по id и показываем списком. */
internal fun MusicActivity.openFolder(folder: MusicFolder) {
    showStatus(null)
    showLoading()
    job?.cancel()
    job = lifecycleScope.launch {
        val fetched = withContext(Dispatchers.IO) { runCatching { repository.search(folder.title) } }
        fetched.onSuccess { found -> showTracks(found, header = folderHeader(folder)) }
            .onFailure { showListError("Микс недоступен — проверьте сеть", "Повторить") { openFolder(folder) } }
    }
}

private fun MusicActivity.folderHeader(folder: MusicFolder): View {
    val card = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = MarsTheme.card(this@folderHeader, MarsTheme.SURFACE, radiusDp = 16, strokeColor = MarsTheme.BORDER)
        setPadding(dp(14), dp(12), dp(14), dp(12))
    }
    card.addView(TextView(this).apply {
        text = folder.title
        textSize = 18f
        setTextColor(MarsTheme.TEXT_STRONG)
        typeface = Typeface.DEFAULT_BOLD
    })
    val subtitle = listOfNotNull(folder.tag, folder.desc, if (folder.count > 0) "${folder.count} треков" else null)
        .joinToString(" · ")
    if (subtitle.isNotEmpty()) {
        card.addView(TextView(this).apply {
            text = subtitle
            textSize = 12f
            setTextColor(MarsTheme.TEXT_MUTED)
            setPadding(0, dp(2), 0, 0)
        })
    }
    return card
}

/** Заглушка главной при полном сбое сети. */
private fun MusicActivity.showHomeError() = showListError(
    message = "Главная недоступна — проверьте сеть",
    retryDescription = "Повторить загрузку",
    onRetry = { loadHomePage() },
)
