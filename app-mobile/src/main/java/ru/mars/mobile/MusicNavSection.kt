package ru.mars.mobile

import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Нижняя навигация «Музыка»: три экрана с иконкой и подписью —
 * Главная / Поиск / Медиатека. Активный экран подсвечен акцентом, подпись
 * озвучивается через [MusicA11yPolicy] (как прежние пилюли вкладок).
 */
internal fun MusicActivity.buildBottomNav(): View {
    val bar = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        background = MarsTheme.card(this@buildBottomNav, MarsTheme.SURFACE_CARD, radiusDp = MarsTheme.RADIUS_PANEL_DP, strokeColor = MarsTheme.BORDER)
        setPadding(dp(6), dp(6), dp(6), dp(6))
    }
    homeNavButton = navButton(R.drawable.ic_nav_music, "Главная") { selectScreen(MusicScreen.HOME) }
    searchNavButton = navButton(R.drawable.ic_ui_search, "Поиск") { selectScreen(MusicScreen.SEARCH) }
    libraryNavButton = navButton(R.drawable.ic_playlist_add, "Медиатека") { selectScreen(MusicScreen.LIBRARY) }
    listOf(homeNavButton, searchNavButton, libraryNavButton).forEach { btn ->
        bar.addView(btn, LinearLayout.LayoutParams(0, -2, 1f))
    }
    return bar
}

private fun MusicActivity.navButton(iconRes: Int, label: String, onClick: () -> Unit): LinearLayout {
    val btn = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        setPadding(dp(4), dp(6), dp(4), dp(6))
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
    }
    val icon = ImageView(this).apply {
        setImageResource(iconRes)
        imageTintList = android.content.res.ColorStateList.valueOf(MarsTheme.TEXT_MUTED)
    }
    btn.addView(icon, LinearLayout.LayoutParams(dp(22), dp(22)))
    val text = TextView(this).apply {
        text = label
        textSize = MarsTheme.TEXT_CAPTION_SP
        setTextColor(MarsTheme.TEXT_MUTED)
        gravity = Gravity.CENTER
        isSingleLine = true
        setPadding(0, dp(2), 0, 0)
    }
    btn.addView(text, LinearLayout.LayoutParams(-2, -2))
    btn.tag = Pair(icon, text)
    return btn
}

/** Перекраска нижней навигации под активный экран (цвет иконки, текста, описание для TalkBack). */
internal fun MusicActivity.updateNavStyles() {
    fun style(button: LinearLayout, label: String, active: Boolean) {
        val pair = button.tag as Pair<ImageView, TextView>
        val icon: ImageView = pair.first
        val text: TextView = pair.second
        val color = if (active) MarsTheme.ACCENT else MarsTheme.TEXT_MUTED
        icon.imageTintList = android.content.res.ColorStateList.valueOf(color)
        text.setTextColor(color)
        text.typeface = if (active) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        button.contentDescription = MusicA11yPolicy.tabDescription(label, active)
    }
    style(homeNavButton, "Главная", currentScreen == MusicScreen.HOME)
    style(searchNavButton, "Поиск", currentScreen == MusicScreen.SEARCH)
    style(libraryNavButton, "Медиатека", currentScreen == MusicScreen.LIBRARY)
}
