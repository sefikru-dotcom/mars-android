package ru.mars.mobile

import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/** Shared shell for section screens: safe-area, header, back and refresh. */
object SectionScaffold {
    data class Parts(
        val root: FrameLayout,
        val content: LinearLayout,
        /** Индикатор загрузки шапки: спиннер (STANDARD) или точка (COMPACT). */
        val progress: View,
        val statusLine: TextView,
    )

    /**
     * Стиль шапки раздела.
     * - [STANDARD] — общий для всех разделов: круглые кнопки на SURFACE,
     *   заголовок 22sp, спиннер 28dp.
     * - [COMPACT] — особая шапка экрана мониторинга: кнопки без фона/обводки
     *   40dp, заголовок 17sp, акцентная точка 8dp вместо спиннера (в покое
     *   INVISIBLE — заголовок не прыгает). Особая шапка остаётся частью общего
     *   shell: safe-area, статус-строка (live-region) и контент-слот единые.
     */
    enum class HeaderStyle { STANDARD, COMPACT }

    fun create(
        activity: ComponentActivity,
        title: String,
        onRefresh: () -> Unit,
        headerStyle: HeaderStyle = HeaderStyle.STANDARD,
        /**
         * Нижний бар быстрого доступа (волна 38). Оболочка кладёт его ПОД
         * контентом и сама забирает нижний safe-area: если отступ снизу
         * выдавали бы и корень, и бар, полоса уходила под системную панель.
         * null — экран без бара (вход, голосовой режим).
         */
        bottomBar: ((ViewGroup) -> Unit)? = null,
    ): Parts {
        val dp = { value: Int -> MarsTheme.dp(activity, value) }
        val compact = headerStyle == HeaderStyle.COMPACT
        // Корень БЕЗ боковых полей (волна 39): бар внизу обязан идти во всю ширину
        // экрана. Когда бар лежал внутри корня с полями GUTTER, он был на 32dp уже
        // контента — на одних экранах во всю ширину, на других «обрезанный».
        // Поля контента живут на колонке ниже, бар добавляется в корень.
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(MarsTheme.SCREEN_VEIL)
        }
        val column = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            // Поля ставим СРАЗУ, а не только в insets-листенере: если листенер
            // не сработает (а он не срабатывал — контент начинался с x=0 при
            // ширине 411 dp), экран остаётся вовсе без полей.
            setPadding(dp(MarsTheme.GUTTER_DP), dp(10), dp(MarsTheme.GUTTER_DP), dp(12))
        }
        ViewCompat.setOnApplyWindowInsetsListener(column) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            // Нижний safe-area забирает бар (bottomBar), когда он есть: иначе
            // отступ считался бы дважды и полоса уходила под системную панель.
            val bottom = if (bottomBar != null) 0 else bars.bottom
            view.setPadding(
                dp(MarsTheme.GUTTER_DP),
                bars.top + dp(10),
                dp(MarsTheme.GUTTER_DP),
                bottom + dp(12),
            )
            insets
        }
        ViewCompat.requestApplyInsets(column)
        root.addView(column, LinearLayout.LayoutParams(-1, 0, 1f))

        val header = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(if (compact) 8 else 12))
        }
        val buttonSize = if (compact) 40 else 48
        // Тап-цель кнопок шапки — не меньше 48dp. В компактной шапке
        // circleIconButton рисует только иконку (bg = 0, без обводки), поэтому бокс
        // можно расширить до 48dp без видимого изменения круга; прежний marginEnd
        // уменьшен на ту же разницу, чтобы заголовок не съехал.
        val touchSize = 48
        header.addView(
            MarsTheme.circleIconButton(
                activity,
                R.drawable.ic_arrow_back,
                "Назад",
                bg = if (compact) 0 else MarsTheme.SURFACE,
                iconTint = MarsTheme.TEXT,
                sizeDp = buttonSize,
                strokeColor = if (compact) 0 else MarsTheme.BORDER,
            ).apply { setOnClickListener { activity.finish() } },
            LinearLayout.LayoutParams(dp(touchSize), dp(touchSize)).apply {
                marginEnd = dp(8)
            },
        )
        header.addView(TextView(activity).apply {
            text = title
            setTextColor(MarsTheme.TEXT_STRONG)
            if (compact) {
                // Особая шапка монитора: компактный заголовок без эллипсиса.
                textSize = MarsTheme.TEXT_TITLE_SP
                setTypeface(typeface, Typeface.BOLD)
            } else {
                textSize = MarsTheme.TEXT_HEADLINE_SP
                typeface = Typeface.DEFAULT_BOLD
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
            isAccessibilityHeading = true
        }, LinearLayout.LayoutParams(0, -2, 1f))
        val progress: View = if (compact) {
            MarsTheme.statusDot(activity, MarsTheme.ACCENT).apply { visibility = View.INVISIBLE }
        } else {
            ProgressBar(activity).apply {
                isIndeterminate = true
                visibility = View.GONE
                contentDescription = "Загрузка"
            }
        }
        header.addView(
            progress,
            LinearLayout.LayoutParams(dp(if (compact) 8 else 28), dp(if (compact) 8 else 28)).apply {
                marginEnd = dp(if (compact) 12 else 8)
            },
        )
        header.addView(
            MarsTheme.circleIconButton(
                activity,
                R.drawable.ic_refresh,
                "Обновить",
                bg = if (compact) 0 else MarsTheme.SURFACE,
                iconTint = MarsTheme.TEXT,
                sizeDp = buttonSize,
                strokeColor = if (compact) 0 else MarsTheme.BORDER,
            ).apply { setOnClickListener { onRefresh() } },
            LinearLayout.LayoutParams(dp(touchSize), dp(touchSize)),
        )
        column.addView(header)

        val statusLine = TextView(activity).apply {
            visibility = View.GONE
            textSize = MarsTheme.TEXT_LABEL_SP
            setTextColor(MarsTheme.TEXT_MUTED)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        column.addView(statusLine, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })

        val content = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        column.addView(content, LinearLayout.LayoutParams(-1, 0, 1f))
        // Бар — в КОРЕНЬ (во всю ширину экрана), а не в колонку с полями.
        if (bottomBar != null) bottomBar(root)
        return Parts(MarsSpaceBackgroundView.wrap(activity, root), content, progress, statusLine)
    }
}
