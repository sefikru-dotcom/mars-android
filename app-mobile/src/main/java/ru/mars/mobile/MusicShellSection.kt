package ru.mars.mobile

import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * Каркас экрана «Музыка»: корень с insets, шапка, ряд вкладок, статусная строка и
 * сборка порядка вставки (список под оверлеем истории, плеер снизу).
 *
 * Вынесено из [MusicActivity] (W1, шаг 16) как extension-функции на Activity. Порядок
 * вставки и z-order не менялись: оверлей истории лежит в [FrameLayout] над списком,
 * панель плеера добавляется последней. [showStatus] переехал сюда же (цикл C4 плана):
 * он владеет статусной строкой, поэтому список треков и библиотека зовут его из Shell,
 * а не друг у друга.
 */

internal fun MusicActivity.buildView(): View {
    // Корень без боковых полей (волна 39): общий бар Марса внизу идёт во всю
    // ширину экрана, как на остальных разделах. Поля контента живут на колонке.
    val root = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(MarsTheme.SCREEN_VEIL)
    }
    val column = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(MarsTheme.SPACE_LG_DP), dp(MarsTheme.SPACE_LG_DP), dp(MarsTheme.SPACE_LG_DP), dp(MarsTheme.SPACE_MD_DP))
    }

    ViewCompat.setOnApplyWindowInsetsListener(column) { view, insets ->
        val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
        // Нижний safe-area забирает бар Марса (NavBarNavigation): второй отступ
        // снизу давал бы двойную полосу под мини-плеером.
        view.setPadding(dp(MarsTheme.SPACE_LG_DP), systemBars.top + dp(10), dp(MarsTheme.SPACE_LG_DP), dp(10)) // 10dp — оптическая компенсация поверх системных баров
        insets
    }
    ViewCompat.requestApplyInsets(column)
    root.addView(column, LinearLayout.LayoutParams(-1, 0, 1f))

    // Header
    column.addView(buildHeader())

    // Поиск переехал наверх и привязан к экрану «Поиск»: на главной и в
    // медиатеке строка скрыта, на экране поиска видна.
    column.addView(buildSearchBar(), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) }) // оптическая компенсация: чуть плотнее к шапке

    // Transient status line (favorites/queue feedback), hidden by default.
    // POLITE live region (MUS-M2): TalkBack announces the feedback on its own,
    // without moving focus to the line — parity with SectionStateViews and the
    // TV section status views.
    statusText = TextView(this).apply {
        textSize = MarsTheme.TEXT_LABEL_SP
        setTextColor(MarsTheme.TEXT_MUTED)
        setPadding(dp(MarsTheme.SPACE_XS_DP), 0, dp(MarsTheme.SPACE_XS_DP), dp(MarsTheme.SPACE_SM_DP))
        isSingleLine = true
        ellipsize = android.text.TextUtils.TruncateAt.END
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        visibility = View.GONE
    }
    column.addView(statusText, LinearLayout.LayoutParams(-1, -2))

    // Track list; the search-history overlay floats above it (FrameLayout),
    // so showing history never displaces the tab content or the player.
    results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    val listScroll = ScrollView(this).apply {
        addView(results, ViewGroup.LayoutParams(-1, -2))
        isFillViewport = true
    }
    historyPanel = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = MarsTheme.card(this@buildView, MarsTheme.SURFACE_CARD, radiusDp = MarsTheme.RADIUS_CARD_DP, strokeColor = MarsTheme.BORDER)
        setPadding(dp(6), dp(10), dp(6), dp(10)) // оптическая компенсация: компактная панель истории поверх списка
    }
    historyOverlay = ScrollView(this).apply {
        addView(historyPanel, ViewGroup.LayoutParams(-1, -2))
        visibility = View.GONE
        // Swallow taps so they don't fall through to the list underneath.
        isClickable = true
        isFocusable = true
    }
    val listArea = FrameLayout(this).apply {
        addView(listScroll, FrameLayout.LayoutParams(-1, -1))
        addView(historyOverlay, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
    }
    column.addView(listArea, LinearLayout.LayoutParams(-1, 0, 1f))

    // Нижняя полоса экрана — ТОЛЬКО мини-плеер (волна 39). Свой бар вкладок
    // (Главная/Поиск/Медиатека) убран: он второй полосой наезжал на мини-плеер,
    // а быстрый доступ уже несёт общий бар Марса. Переключение экранов музыки —
    // в шапке (медиатека) и на главной (поиск).
    column.addView(buildPlayerBar(), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) }) // оптическая компенсация: зазор к списку

    // Общий бар Марса — последним, во всю ширину (волна 39). Раньше его здесь не
    // было вовсе: экран держал свой бар вкладок, который ложился НА мини-плеер.
    // Теперь порядок один для всех разделов: контент → мини-плеер → общий бар.
    NavBarNavigation.attach(this, root, AppDestination.MUSIC)

    return MarsSpaceBackgroundView.wrap(this, root)
}

/**
 * Шапка экрана (волна 39): заголовок, одна шестерёнка настроек и вход в медиатеку.
 *
 * Требование владельца: сверху были две кнопки — «динамик» (звук) и шестерёнка
 * (качество потока); они сведены в ОДНУ шестерёнку, открывающую общие настройки
 * музыки (обработка звука + профиль потока одним диалогом). Кнопка «назад»
 * убрана — навигацию даёт общий нижний бар Марса. Место, где раньше стоял
 * динамик, заняла кнопка медиатеки.
 */
internal fun MusicActivity.buildHeader(): View {
    val header = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, 0, 0, dp(14)) // оптическая компенсация: отступ шапки к контенту
    }

    val titleHeader = TextView(this).apply {
        text = "Музыка Марса"
        textSize = MarsTheme.TEXT_HEADLINE_SP
        setTextColor(MarsTheme.TEXT_STRONG)
        typeface = Typeface.DEFAULT_BOLD
        letterSpacing = 0.05f
        isSingleLine = true
        ellipsize = android.text.TextUtils.TruncateAt.END
    }
    header.addView(titleHeader, LinearLayout.LayoutParams(0, -2, 1f))

    // Медиатека — на месте, где раньше стоял динамик: прямой вход в избранное,
    // плейлисты, историю, волну, очередь и чарт.
    libraryBtn = MarsTheme.circleIconButton(
        this,
        R.drawable.ic_nav_library,
        "Медиатека",
        bg = MarsTheme.SURFACE,
        iconTint = MarsTheme.TEXT_MUTED,
        sizeDp = 34
    ).apply {
        setOnClickListener { openLibraryScreen() }
    }
    header.addView(libraryBtn, LinearLayout.LayoutParams(dp(40), dp(40)))

    // Одна шестерёнка вместо «динамик + шестерёнка»: настройки звука и качества
    // потока живут в одном диалоге.
    settingsBtn = MarsTheme.circleIconButton(
        this,
        R.drawable.ic_settings,
        "Настройки музыки",
        bg = MarsTheme.SURFACE,
        iconTint = MarsTheme.TEXT_MUTED,
        sizeDp = 34
    ).apply {
        setOnClickListener { onMusicSettingsClicked() }
    }
    header.addView(settingsBtn, LinearLayout.LayoutParams(dp(40), dp(40)).apply {
        marginStart = dp(MarsTheme.SPACE_SM_DP)
    })

    return header
}

internal fun MusicActivity.tabButton(label: String, onClick: () -> Unit): TextView = TextView(this).apply {
    text = label
    textSize = MarsTheme.TEXT_LABEL_SP
    setTextColor(MarsTheme.TEXT_MUTED)
    typeface = Typeface.DEFAULT_BOLD
    gravity = Gravity.CENTER
    isSingleLine = true
    setPadding(dp(14), dp(9), dp(14), dp(9)) // оптическая компенсация: пилюля вкладки
    isClickable = true
    isFocusable = true
    setOnClickListener { onClick() }
}

/**
 * Ряд подразделов медиатеки (Избранное / Плейлисты / История / Волна / Очередь / Чарт)
 * — горизонтально листаемые пилюли, как прежний ряд вкладок, но внутри экрана
 * «Медиатека» нижней навигации.
 */
internal fun MusicActivity.buildLibrarySectionRow(): View {
    val row = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    librarySectionButtons.clear()
    fun add(label: String, section: MusicLibrarySection) {
        val btn = tabButton(label) { loadLibrarySection(section) }
        librarySectionButtons[section] = btn
        row.addView(btn, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(MarsTheme.SPACE_SM_DP) })
    }
    add("Избранное", MusicLibrarySection.FAVORITES)
    add("Плейлисты", MusicLibrarySection.PLAYLISTS)
    add("История", MusicLibrarySection.HISTORY)
    add("Волна", MusicLibrarySection.FLOW)
    add("Очередь", MusicLibrarySection.QUEUE)
    add("Чарт", MusicLibrarySection.CHART)
    val scroll = android.widget.HorizontalScrollView(this).apply {
        isHorizontalScrollBarEnabled = false
        addView(row, ViewGroup.LayoutParams(-2, -2))
    }
    updateLibrarySectionStyles()
    return scroll
}

internal fun MusicActivity.updateLibrarySectionStyles() {
    librarySectionButtons.forEach { (section, button) ->
        val active = librarySection == section
        button.setTextColor(if (active) MarsTheme.ACCENT_TEXT else MarsTheme.TEXT_MUTED)
        button.background = if (active) {
            MarsTheme.pill(this, MarsTheme.ACCENT_BG, MarsTheme.ACCENT)
        } else {
            MarsTheme.pill(this, MarsTheme.SURFACE)
        }
        button.contentDescription = MusicA11yPolicy.tabDescription(button.text.toString(), active)
    }
}

/** Статусная строка экрана (live region POLITE, см. [buildView]). */
internal fun MusicActivity.showStatus(message: String?) {
    if (!isStatusTextReady()) return
    statusText.text = message.orEmpty()
    statusText.visibility = if (message.isNullOrBlank()) View.GONE else View.VISIBLE
}
