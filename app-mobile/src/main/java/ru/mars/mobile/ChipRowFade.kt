package ru.mars.mobile

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView

/**
 * Общий helper волны 36-B: обрезанный горизонтальный ряд чипов получает
 * торцевой отступ и fade-маску справа, чтобы последний чип не упирался
 * в край вьюпорта и не заходил под соседние иконки действий.
 *
 * Цвет маски — [MarsTheme.SCREEN_VEIL] (вуаль экрана поверх планеты):
 * fade «в цвет фона» пиксельно невозможен, поэтому маска — полупрозрачный
 * намёк поверх чипов. Новых цветовых констант здесь нет.
 */
object ChipRowFade {

    /** Ширина fade-маски справа, dp. */
    const val FADE_DP = 24

    /**
     * Торцевой отступ внутреннего контейнера чипов: `paddingEnd = GUTTER_DP`,
     * чтобы последний чип не прилипал к правому краю прокручиваемой области.
     */
    fun applyEndInset(row: View) {
        val end = MarsTheme.dp(row.context, MarsTheme.GUTTER_DP)
        row.setPadding(row.paddingLeft, row.paddingTop, end, row.paddingBottom)
    }

    /**
     * Оборачивает [scroll] в [FrameLayout] и кладёт поверх справа fade-маску
     * (LinearGradient от прозрачного к [MarsTheme.SCREEN_VEIL]).
     * Маска не перехватывает тапы — ряд под ней остаётся кликабельным.
     */
    fun wrapWithFade(context: Context, scroll: HorizontalScrollView): FrameLayout {
        val width = MarsTheme.dp(context, FADE_DP)
        val fade = View(context).apply {
            background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Color.TRANSPARENT, MarsTheme.SCREEN_VEIL),
            )
        }
        return FrameLayout(context).apply {
            addView(scroll, FrameLayout.LayoutParams(-1, -1))
            addView(fade, FrameLayout.LayoutParams(width, -1, Gravity.END))
        }
    }
}
