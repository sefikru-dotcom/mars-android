package ru.mars.mobile

import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Нижняя навигация «Музыка» (волна 39): три экрана — Главная / Поиск / Медиатека.
 *
 * Волна 39 убрала эту полосу с экрана музыки: две нижние полосы (мини-плеер +
 * этот бар) наезжали друг на друга, а третий раз «быстрый доступ» уже несёт
 * общий бар Марса. Экран остаётся с мини-плеером снизу, а переключение экранов
 * музыки ушло в шапку: шестерёнка (настройки звука и качества) и медиатека.
 *
 * Функция сохранена как единственный способ переключить экран музыки — её
 * зовёт кнопка медиатеки в шапке ([buildHeader]); своего бара у экрана нет.
 */
internal fun MusicActivity.openLibraryScreen() {
    selectScreen(MusicScreen.LIBRARY)
}

/**
 * Перекраска навигации музыки. После волны 39 отдельных вкладок внизу нет:
 * активный подраздел медиатеки подсвечивает её ряд внутри экрана, поэтому
 * здесь остаётся только обновление стилей подразделов.
 */
internal fun MusicActivity.updateNavStyles() {
    updateLibrarySectionStyles()
}
