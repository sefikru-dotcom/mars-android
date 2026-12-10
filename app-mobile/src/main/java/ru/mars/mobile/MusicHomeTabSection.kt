package ru.mars.mobile

import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.mars.network.model.MusicArtistChip
import ru.mars.network.model.MusicFolder
import ru.mars.network.model.MusicHomePage
import ru.mars.network.model.MusicShelf
import ru.mars.network.model.MusicTrack
/**
 * Новая главная вкладки «Музыка»: карусель подборок (крупная активная карточка,
 * свайп листает, края соседних видны), блок «Слушать снова», затем персональные
 * полки. Вся загрузка — через [repository.getHomePage] в [libraryJob], решения
 * о видимости и очереди — в чистой [MusicHomeTabPolicy].
 *
 * Пустой экран невозможен по построению: при полном пустом ответе показываем
 * заглушку, при сбое — ошибку с повтором (как в остальных вкладках).
 */
internal fun MusicActivity.loadHomeTab() {
    libraryJob?.cancel()
    openPlaylist = null
    renderLibrary(LibraryUiState.Loading, { loadHomeTab() }) {}
    libraryJob = lifecycleScope.launch {
        val fetched = withContext(Dispatchers.IO) { runCatching { repository.getHomePage() } }
        fetched.onSuccess { page ->
            if (MusicHomeTabPolicy.isHomeEmpty(page)) {
                tracks = emptyList()
                resetList()
                results.addView(libraryPlaceholder("Пока здесь пусто — включите пару треков в поиске"))
                return@onSuccess
            }
            renderHomeTab(page)
        }.onFailure {
            renderLibrary(
                LibraryUiState.Error("Главная недоступна — проверьте сеть"),
                { loadHomeTab() },
            ) {}
        }
    }
}

/** Рендер главной: hero → карусель → артисты → «Слушать снова» → полки. Очередь — сквозная [MusicHomeTabPolicy.homePlaybackQueue]. */
private fun MusicActivity.renderHomeTab(page: MusicHomePage) {
    val folders = MusicHomeTabPolicy.carouselFolders(page)
    val recent = MusicHomeTabPolicy.recentTracks(page)
    val shelves = MusicHomeTabPolicy.visibleShelves(page)
    tracks = MusicHomeTabPolicy.homePlaybackQueue(page)
    resetList()

    val hero = page.hero
    if (hero != null) {
        results.addView(heroCard(hero), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(MarsTheme.SPACE_LG_DP) })
    }
    if (folders.isNotEmpty()) {
        results.addView(folderCarousel(folders), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(MarsTheme.SPACE_LG_DP) })
    }
    if (page.artists.isNotEmpty()) {
        results.addView(artistChipsRow(page.artists), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(MarsTheme.SPACE_LG_DP) })
    }
    if (recent.isNotEmpty()) {
        results.addView(homeSectionCard("Слушать снова") { section ->
            var index = folders.sumOf { it.items.size }
            recent.forEach { t ->
                section.addView(
                    trackRow(t, index++),
                    LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(MarsTheme.SPACE_XS_DP) },
                )
            }
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(MarsTheme.SPACE_LG_DP) })
    }
    shelves.forEach { shelf ->
        results.addView(homeSectionCard(shelf.title) { section ->
            shelf.items.forEach { t ->
                val rowIndex = indexOfTrackInQueue(tracks, t, startIndex = 0)
                section.addView(
                    trackRow(t, rowIndex),
                    LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(MarsTheme.SPACE_XS_DP) },
                )
            }
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(MarsTheme.SPACE_LG_DP) })
    }
}

/**
 * Секция главной как визуальный блок: карточка SURFACE с радиусом 16dp,
 * заголовок внутри сверху, треки — строками с разделением. [body] наполняет
 * внутренний контейнер строками треков.
 */
private fun MusicActivity.homeSectionCard(
    title: String,
    body: (LinearLayout) -> Unit,
): View {
    val card = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = MarsTheme.card(this@homeSectionCard, MarsTheme.SURFACE, radiusDp = MarsTheme.RADIUS_PANEL_DP, strokeColor = MarsTheme.BORDER)
        setPadding(dp(MarsTheme.SPACE_MD_DP), dp(MarsTheme.SPACE_MD_DP), dp(MarsTheme.SPACE_MD_DP), dp(MarsTheme.SPACE_MD_DP))
    }
    card.addView(TextView(this).apply {
        text = title
        textSize = MarsTheme.TEXT_TITLE_SP
        setTextColor(MarsTheme.TEXT_STRONG)
        typeface = Typeface.DEFAULT_BOLD
        setPadding(dp(MarsTheme.SPACE_XS_DP), dp(2), dp(MarsTheme.SPACE_XS_DP), dp(MarsTheme.SPACE_SM_DP))
    })
    val rows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    body(rows)
    card.addView(rows)
    return card
}

/** Индекс трека в сквозной очереди главной (первое вхождение). */
private fun indexOfTrackInQueue(queue: List<MusicTrack>, track: MusicTrack, startIndex: Int): Int {
    val i = queue.indexOfFirst { it.id == track.id }
    return if (i >= 0) i else startIndex
}

/** Заголовок секции вне карточки (используется вне блоков главной). */
private fun MusicActivity.sectionTitle(title: String): View = TextView(this).apply {
    text = title
    textSize = MarsTheme.TEXT_TITLE_SP
    setTextColor(MarsTheme.TEXT_STRONG)
    typeface = Typeface.DEFAULT_BOLD
    setPadding(dp(MarsTheme.SPACE_XS_DP), dp(MarsTheme.SPACE_XS_DP), dp(MarsTheme.SPACE_XS_DP), dp(MarsTheme.SPACE_SM_DP))
}

/**
 * Карусель подборок: горизонтальный ряд карточек фиксированной ширины,
 * активная карточка по центру. Свайп (fling) в [MusicFolderCarousel] листает
 * индекс — выбор карточки, но НЕ запускает воспроизведение; за запуск отвечает
 * явная кнопка «Играть» на карточке.
 */
private fun MusicActivity.folderCarousel(folders: List<MusicFolder>): View {
    carouselFolders = folders
    carouselIndex = MusicHomeTabPolicy.clampCarouselIndex(carouselIndex, folders.size)
    val scroller = HorizontalScrollView(this).apply {
        isHorizontalScrollBarEnabled = false
        isFillViewport = false
    }
    val row = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(MarsTheme.SPACE_SM_DP), dp(MarsTheme.SPACE_XS_DP), dp(MarsTheme.SPACE_SM_DP), dp(MarsTheme.SPACE_XS_DP))
    }
    folders.forEachIndexed { i, folder ->
        row.addView(folderCard(folder, i), LinearLayout.LayoutParams(dp(CARD_WIDTH_DP), dp(CARD_HEIGHT_DP)).apply {
            marginEnd = dp(MarsTheme.SPACE_MD_DP)
            marginStart = if (i == 0) dp(120) else 0 // 120dp — визуальный отступ первой карточки карусели, не ритм
        })
    }
    scroller.addView(row, ViewGroup.LayoutParams(-2, -2))
    val wrap = MusicFolderCarousel(this).apply {
        addView(scroller, LinearLayout.LayoutParams(-1, -2))
        onIndexChanged = { newIndex ->
            carouselIndex = newIndex
            highlightActiveCard(row, folders.size)
        }
    }
    wrap.post {
        val target = carouselIndex
        scroller.smoothScrollTo(cardX(row, target), 0)
        wrap.settleIndex(target, folders.size)
        highlightActiveCard(row, folders.size)
    }
    return wrap
}

private fun cardX(row: LinearLayout, index: Int): Int {
    if (row.getChildAt(index) == null) return 0
    val cardW = MarsTheme.dp(row.context, CARD_WIDTH_DP)
    val gap = MarsTheme.dp(row.context, 12) // визуальный зазор карточек карусели, не ритм
    val offset = MarsTheme.dp(row.context, 120) // 120dp — визуальный отступ первой карточки, не ритм
    return (offset + index * (cardW + gap)) - (row.width - cardW) / 2 + (cardW - row.width) / 2
}

private fun MusicActivity.highlightActiveCard(row: LinearLayout, size: Int) {
    for (i in 0 until size) {
        val card = row.getChildAt(i) ?: continue
        val active = i == carouselIndex
        card.alpha = if (active) 1f else 0.45f
        card.scaleX = if (active) 1.0f else 0.92f
        card.scaleY = if (active) 1.0f else 0.92f
    }
}

/** Одна карточка карусели: обложка, тег, название, «N треков» и явные кнопки Играть/Открыть. */
private fun MusicActivity.folderCard(folder: MusicFolder, index: Int): View {
    val card = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = MarsTheme.card(this@folderCard, MarsTheme.SURFACE, radiusDp = MarsTheme.RADIUS_PANEL_DP, strokeColor = MarsTheme.BORDER)
        setPadding(dp(MarsTheme.SPACE_MD_DP), dp(MarsTheme.SPACE_MD_DP), dp(MarsTheme.SPACE_MD_DP), dp(MarsTheme.SPACE_MD_DP))
        isClickable = true
        isFocusable = true
        contentDescription = "Подборка: ${folder.title}. ${folder.items.size} треков"
        setOnClickListener {
            carouselIndex = index
            // Тап по карточке выбирает её в карусели; воспроизведение — только по кнопке.
        }
    }
    val cover = android.widget.ImageView(this).apply {
        scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
        background = MarsTheme.card(this@folderCard, MarsTheme.SURFACE_SUBTLE, radiusDp = MarsTheme.RADIUS_CARD_DP)
        clipToOutline = true
    }
    folder.cover?.takeIf { it.isNotBlank() }?.let { ImageLoader.load(it, cover) }
    card.addView(cover, LinearLayout.LayoutParams(-1, dp(110)))

    if (folder.tag.isNotBlank()) {
        card.addView(TextView(this).apply {
            text = folder.tag
            textSize = MarsTheme.TEXT_CAPTION_SP
            setTextColor(MarsTheme.ACCENT_TEXT)
            typeface = Typeface.DEFAULT_BOLD
            isSingleLine = true
            setPadding(0, dp(MarsTheme.SPACE_SM_DP), 0, 0)
        })
    }
    card.addView(TextView(this).apply {
        text = folder.title
        textSize = MarsTheme.TEXT_BODY_SP
        setTextColor(MarsTheme.TEXT_STRONG)
        typeface = Typeface.DEFAULT_BOLD
        isSingleLine = true
        ellipsize = android.text.TextUtils.TruncateAt.END
        setPadding(0, dp(2), 0, 0) // оптическая компенсация: half-step между строками подписи
    })
    card.addView(TextView(this).apply {
        text = if (folder.items.isNotEmpty()) "${folder.items.size} треков" else folder.desc
        textSize = MarsTheme.TEXT_CAPTION_SP
        setTextColor(MarsTheme.TEXT_MUTED)
        isSingleLine = true
        ellipsize = android.text.TextUtils.TruncateAt.END
    })

    val actions = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(MarsTheme.SPACE_SM_DP), 0, 0)
    }
    val playBtn = TextView(this).apply {
        text = "Играть"
        textSize = MarsTheme.TEXT_LABEL_SP
        setTextColor(MarsTheme.TEXT_STRONG)
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        setPadding(dp(MarsTheme.SPACE_MD_DP), dp(7), dp(MarsTheme.SPACE_MD_DP), dp(7)) // 7dp — оптическая компенсация: вертикаль кнопок карточки
        background = MarsTheme.button(this@folderCard, MarsTheme.ACCENT, 999, 0)
        isClickable = true
        isFocusable = true
        contentDescription = "Играть подборку: ${folder.title}"
        setOnClickListener { playFolder(folder) }
    }
    actions.addView(playBtn, LinearLayout.LayoutParams(-2, -2))
    val openBtn = TextView(this).apply {
        text = "Открыть"
        textSize = MarsTheme.TEXT_LABEL_SP
        setTextColor(MarsTheme.ACCENT_TEXT)
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        setPadding(dp(MarsTheme.SPACE_MD_DP), dp(7), dp(MarsTheme.SPACE_MD_DP), dp(7)) // 7dp — оптическая компенсация: вертикаль кнопок карточки
        background = MarsTheme.button(this@folderCard, MarsTheme.ACCENT_BG, 999, MarsTheme.ACCENT)
        isClickable = true
        isFocusable = true
        contentDescription = "Открыть подборку: ${folder.title}"
        setOnClickListener { openFolder(folder) }
    }
    actions.addView(openBtn, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(MarsTheme.SPACE_SM_DP) })
    card.addView(actions)
    return card
}

/** «Играть» на карточке карусели: очередь = треки подборки, старт с первого. */
internal fun MusicActivity.playFolder(folder: MusicFolder) {
    val queue = MusicHomeTabPolicy.folderQueue(folder)
    if (queue.isEmpty()) {
        showStatus("В подборке пока нет треков")
        return
    }
    MarsMusicPlayer.playTrack(0, queue)
    showStatus("Играет подборка: ${folder.title}")
}

/** «Открыть»: показывает состав подборки списком (как прежние drill-down). */
internal fun MusicActivity.openFolder(folder: MusicFolder) {
    val queue = MusicHomeTabPolicy.folderQueue(folder)
    if (queue.isEmpty()) {
        showStatus("В подборке пока нет треков")
        return
    }
    showTracks(queue, header = folderHeader(folder))
}

private fun MusicActivity.folderHeader(folder: MusicFolder): View = headerCard(
    title = folder.title,
    action = "Играть",
    onAction = { playFolder(folder) },
) ?: TextView(this).apply { text = folder.title }

/**
 * Hero-блок «Продолжить»: большая карточка с hero-треком и кнопкой «Играть».
 * Тап по карточке или кнопке запускает hero как очередь из одного трека через
 * сквозной индекс [MusicHomeTabPolicy.homePlaybackQueue] (hero — первый элемент
 * очереди, если сервер включил его в recent; иначе играем его отдельно).
 */
private fun MusicActivity.heroCard(hero: MusicTrack): View {
    val queueIndex = tracks.indexOfFirst { it.id == hero.id }.takeIf { it >= 0 } ?: 0
    val card = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = MarsTheme.card(this@heroCard, MarsTheme.ACCENT_BG, radiusDp = MarsTheme.RADIUS_PANEL_DP, strokeColor = MarsTheme.ACCENT)
        setPadding(dp(MarsTheme.SPACE_MD_DP), dp(MarsTheme.SPACE_MD_DP), dp(MarsTheme.SPACE_MD_DP), dp(MarsTheme.SPACE_MD_DP))
        isClickable = true
        isFocusable = true
        contentDescription = "Продолжить: ${hero.title}, ${hero.artist}"
        setOnClickListener { MarsMusicPlayer.playTrack(queueIndex, tracks) }
    }
    val cover = android.widget.ImageView(this).apply {
        scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
        background = MarsTheme.card(this@heroCard, MarsTheme.SURFACE_SUBTLE, radiusDp = MarsTheme.RADIUS_CARD_DP)
        clipToOutline = true
    }
    hero.thumbnail?.takeIf { it.isNotBlank() }?.let { ImageLoader.load(it, cover) }
    card.addView(cover, LinearLayout.LayoutParams(dp(56), dp(56)))
    val info = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(MarsTheme.SPACE_MD_DP), 0, dp(MarsTheme.SPACE_SM_DP), 0)
    }
    info.addView(TextView(this).apply {
        text = "Продолжить"
        textSize = MarsTheme.TEXT_CAPTION_SP
        setTextColor(MarsTheme.ACCENT_TEXT)
        typeface = Typeface.DEFAULT_BOLD
        isSingleLine = true
    })
    info.addView(TextView(this).apply {
        text = hero.title
        textSize = MarsTheme.TEXT_BODY_SP
        setTextColor(MarsTheme.TEXT_STRONG)
        typeface = Typeface.DEFAULT_BOLD
        isSingleLine = true
        ellipsize = android.text.TextUtils.TruncateAt.END
    })
    info.addView(TextView(this).apply {
        text = hero.artist
        textSize = MarsTheme.TEXT_LABEL_SP
        setTextColor(MarsTheme.TEXT_MUTED)
        isSingleLine = true
        ellipsize = android.text.TextUtils.TruncateAt.END
    })
    card.addView(info, LinearLayout.LayoutParams(0, -2, 1f))
    card.addView(TextView(this).apply {
        text = "Играть"
        textSize = MarsTheme.TEXT_LABEL_SP
        setTextColor(MarsTheme.TEXT_STRONG)
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        setPadding(dp(MarsTheme.SPACE_MD_DP), dp(7), dp(MarsTheme.SPACE_MD_DP), dp(7)) // 7dp — оптическая компенсация: вертикаль кнопок карточки
        background = MarsTheme.button(this@heroCard, MarsTheme.ACCENT, 999, 0)
        isClickable = true
        isFocusable = true
        contentDescription = "Играть: ${hero.title}"
        setOnClickListener { MarsMusicPlayer.playTrack(queueIndex, tracks) }
    })
    return card
}

/** Горизонтальный ряд чипов артистов под каруселью; тап по чипу открывает артиста. */
private fun MusicActivity.artistChipsRow(artists: List<MusicArtistChip>): View {
    val scroller = HorizontalScrollView(this).apply {
        isHorizontalScrollBarEnabled = false
        isFillViewport = false
    }
    val row = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(MarsTheme.SPACE_XS_DP), 0, dp(MarsTheme.SPACE_XS_DP), 0)
    }
    artists.forEachIndexed { i, chip ->
        row.addView(TextView(this).apply {
            text = chip.name
            textSize = MarsTheme.TEXT_LABEL_SP
            setTextColor(MarsTheme.TEXT_STRONG)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(MarsTheme.SPACE_LG_DP), dp(7), dp(MarsTheme.SPACE_LG_DP), dp(7)) // 7dp — оптическая компенсация: вертикаль чипов артистов
            background = MarsTheme.card(this@artistChipsRow, MarsTheme.SURFACE, radiusDp = MarsTheme.RADIUS_PILL_DP, strokeColor = MarsTheme.BORDER)
            isClickable = true
            isFocusable = true
            contentDescription = "Артист: ${chip.name}"
            setOnClickListener { onArtistClicked(chip.name) }
        }, LinearLayout.LayoutParams(-2, -2).apply {
            marginEnd = dp(MarsTheme.SPACE_SM_DP)
            marginStart = if (i == 0) dp(MarsTheme.SPACE_SM_DP) else 0
        })
    }
    scroller.addView(row, ViewGroup.LayoutParams(-2, -2))
    return scroller
}

private const val CARD_WIDTH_DP = 220
private const val CARD_HEIGHT_DP = 235
