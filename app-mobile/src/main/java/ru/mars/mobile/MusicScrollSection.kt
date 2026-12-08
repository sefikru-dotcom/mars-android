package ru.mars.mobile

import android.view.View
import android.widget.ScrollView

/**
 * Эргономичная шапка экрана «Музыка» (wave 24, виток 3): шапка схлопывается при
 * скролле ленты — как в Яндекс Музыке.
 *
 * Механика без библиотек: заголовок живёт в отдельном контейнере над скроллом;
 * [attachHeaderCollapse] слушает скролл и двигает translationY шапки + включает
 * полупрозрачную подложку под компактным заголовком. При скролле вниз шапка
 * уезжает вверх (освобождая место ленте), наверх — возвращается.
 */

/** Состояние схлопнутой шапки: чистая математика для JVM-тестов. */
data class HeaderCollapse(
    /** Сдвиг шапки вверх в px (0 = раскрыта, range = полностью схлопнута). */
    val translationYPx: Float,
    /** Прозрачность подложки шапки 0..1 (нарастает при схлопывании). */
    val scrimAlpha: Float,
)

object MusicScrollPolicy {
    /** Диапазон скролла, за который шапка полностью схлопывается (dp). */
    const val COLLAPSE_RANGE_DP = 56

    /**
     * Решение для кадра скролла: [scrollYPx] px при данной [density].
     * До COLLAPSE_RANGE_DP шапка стоит, дальше едет вверх линейно.
     */
    fun collapseFor(scrollYPx: Int, density: Float): HeaderCollapse {
        val range = COLLAPSE_RANGE_DP * density
        val clamped = scrollYPx.coerceIn(0, range.toInt())
        val t = if (range <= 0f) 1f else clamped / range
        return HeaderCollapse(
            translationYPx = -clamped.toFloat(),
            scrimAlpha = t,
        )
    }
}

internal var MusicActivity.musicHeader: View?
    get() = headerViewField
    set(value) { headerViewField = value }

internal var MusicActivity.headerScrim: View?
    get() = headerScrimField
    set(value) { headerScrimField = value }

/** Применяет кадр скролла к шапке: сдвиг вверх + прозрачность подложки. */
internal fun MusicActivity.applyHeaderCollapse(collapse: HeaderCollapse) {
    headerViewField?.translationY = collapse.translationYPx
    headerScrimField?.alpha = collapse.scrimAlpha
}

/** Слушатель скролла ленты → схлопывание шапки. */
internal fun MusicActivity.attachHeaderCollapse(listScroll: ScrollView, header: View, scrim: View?) {
    headerViewField = header
    headerScrimField = scrim
    val density = resources.displayMetrics.density
    listScroll.viewTreeObserver.addOnScrollChangedListener {
        applyHeaderCollapse(MusicScrollPolicy.collapseFor(listScroll.scrollY, density))
    }
}
