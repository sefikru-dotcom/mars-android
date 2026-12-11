package ru.mars.mobile

import android.app.Activity
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Блок «Проекты» на главной: компактный список реальных проектов дашборда
 * с быстрым переходом в карточку проекта.
 *
 * Порядок, лимит строк и подписи считает чистая [HomeProjectsPolicy];
 * здесь только разметка. Тап по строке открывает проект через колбэк —
 * экран мапит его в [ProjectsDetailActivity].
 *
 * Как и «Чат», список живёт строками внутри одной карточки (дивайдеры, а не
 * рамки на каждой строке): плотно и без «тетрадки».
 */
object HomeProjectsSection {

    fun Activity.buildProjectsBlock(
        block: HomeProjectsPolicy.Block,
        projectByKey: Map<String, DashboardProject>,
        onOpenProject: (DashboardProject) -> Unit,
    ): View {
        val dp = { v: Int -> MarsTheme.dp(this, v) }
        val card = HomeStatusBlocks.run { cardShell() }

        // Шапка: заголовок + внимание + счётчик.
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(TextView(this).apply {
            text = block.title
            textSize = MarsTheme.TEXT_TITLE_SP
            setTextColor(MarsTheme.TEXT)
            typeface = Typeface.DEFAULT_BOLD
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        })
        if (block.attention > 0) {
            head.addView(TextView(this).apply {
                text = "Внимание: ${block.attention}"
                textSize = MarsTheme.TEXT_CAPTION_SP
                setTextColor(MarsTheme.STATUS_WARNING)
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.END
            })
        }
        if (block.countLabel.isNotEmpty()) {
            head.addView(TextView(this).apply {
                text = block.countLabel
                textSize = MarsTheme.TEXT_LABEL_SP
                setTextColor(MarsTheme.TEXT_MUTED)
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.END
                setPadding(dp(MarsTheme.SPACE_SM_DP), 0, 0, 0)
            })
        }
        card.addView(head)

        block.rows.forEachIndexed { index, row ->
            if (index > 0) card.addView(divider())
            card.addView(buildRow(row, projectByKey[row.key], onOpenProject))
        }
        return card
    }

    /** Hairline между строками: DIVIDER, 1dp. */
    private fun Activity.divider(): View {
        val dp = { v: Int -> MarsTheme.dp(this, v) }
        return View(this).apply {
            setBackgroundColor(MarsTheme.DIVIDER)
            layoutParams = LinearLayout.LayoutParams(-1, dp(1)).apply {
                topMargin = dp(MarsTheme.SPACE_XS_DP)
            }
        }
    }

    private fun Activity.buildRow(
        row: HomeProjectsPolicy.Row,
        project: DashboardProject?,
        onOpenProject: (DashboardProject) -> Unit,
    ): View {
        val dp = { v: Int -> MarsTheme.dp(this, v) }
        val item = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = MarsTheme.button(this@buildRow, android.graphics.Color.TRANSPARENT,
                radiusDp = MarsTheme.RADIUS_CARD_DP)
            setPadding(0, dp(MarsTheme.SPACE_SM_DP), 0, dp(MarsTheme.SPACE_SM_DP))
            isClickable = true
            isFocusable = true
            contentDescription = "${row.title}, ${row.statusLabel}"
            setOnClickListener { project?.let(onOpenProject) }
            minimumHeight = dp(MarsTheme.TOUCH_TARGET_DP)
        }
        item.addView(MarsTheme.statusDot(
            this, if (row.healthy) MarsTheme.STATUS_ONLINE else MarsTheme.STATUS_ERROR,
        ).apply {
            layoutParams = LinearLayout.LayoutParams(dp(8), dp(8)).apply { marginEnd = dp(MarsTheme.SPACE_SM_DP) }
        })
        item.addView(TextView(this).apply {
            text = row.title
            textSize = MarsTheme.TEXT_BODY_SP
            setTextColor(MarsTheme.TEXT_STRONG)
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        })
        item.addView(TextView(this).apply {
            text = row.statusLabel
            textSize = MarsTheme.TEXT_CAPTION_SP
            setTextColor(if (row.healthy) MarsTheme.TEXT_MUTED else MarsTheme.STATUS_ERROR)
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.END
            setPadding(dp(MarsTheme.SPACE_SM_DP), 0, 0, 0)
        })
        return item
    }
}
