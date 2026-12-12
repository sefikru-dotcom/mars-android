package ru.mars.mobile

import android.app.Activity
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat

/**
 * Блок «Чат» на главной: крупная карточка со списком последних диалогов.
 *
 * Вся бизнес-логика (порядок, лимит строк, подписи, счётчик, живой ход) —
 * в чистой [HomeChatPolicy]; здесь только разметка в языке [MarsTheme].
 *
 * Плотность вместо «тетрадки»: строки НЕ обведены собственными рамками —
 * это одна стеклянная карточка [HomeStatusBlocks.cardShell] с дивайдерами
 * между строками. Вложенные боксы внутри одной карточки читаются как
 * таблица в клетку, а не как список.
 *
 * Тап по строке открывает диалог, тап по шапке карточки — весь список.
 */
object HomeChatSection {

    fun Activity.buildChatBlock(
        block: HomeChatPolicy.Block,
        onOpenSession: (String) -> Unit,
        onOpenList: () -> Unit,
    ): View {
        val dp = { v: Int -> MarsTheme.dp(this, v) }
        val card = HomeStatusBlocks.run { cardShell() }

        // Шапка: заголовок + живой ход + счётчик диалогов; тап — весь список.
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = MarsTheme.button(this@buildChatBlock, android.graphics.Color.TRANSPARENT,
                radiusDp = MarsTheme.RADIUS_CARD_DP)
            isClickable = true
            isFocusable = true
            contentDescription = "Все диалоги: ${block.countLabel.ifBlank { "пусто" }}"
            setOnClickListener { onOpenList() }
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
        if (block.hasLive) {
            head.addView(TextView(this).apply {
                text = HomeChatPolicy.liveBadgeLabel()
                textSize = MarsTheme.TEXT_CAPTION_SP
                setTextColor(MarsTheme.ACCENT)
                background = MarsTheme.pill(this@buildChatBlock, MarsTheme.ACCENT_BG, MarsTheme.ACCENT_BORDER)
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
                val padH = dp(MarsTheme.SPACE_SM_DP)
                val padV = dp(MarsTheme.SPACE_XS_DP)
                setPadding(padH, padV, padH, padV)
                gravity = Gravity.CENTER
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

        if (block.rows.isEmpty()) {
            card.addView(TextView(this).apply {
                // Волна 42: текст пустоты приходит из политики и называет ПРИЧИНУ
                // (загрузка / нет связи / реально пусто). Раньше здесь всегда стояло
                // «Диалогов пока нет», и в офлайне это было ложью.
                text = block.emptyText.ifEmpty { HomeChatPolicy.EMPTY_NO_SESSIONS }
                textSize = MarsTheme.TEXT_LABEL_SP
                setTextColor(MarsTheme.TEXT_MUTED)
                // Длинный текст причины на узком экране переносится, а не обрезается
                // многоточием: причину надо прочитать целиком.
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dp(MarsTheme.SPACE_SM_DP), 0, 0)
            })
            return card
        }

        block.rows.forEachIndexed { index, row ->
            if (index > 0) card.addView(divider())
            card.addView(buildRow(row, onOpenSession))
        }
        return card
    }

    /** Hairline между строками: DIVIDER, 1dp, отступ сверху/снизу для воздуха. */
    private fun Activity.divider(): View {
        val dp = { v: Int -> MarsTheme.dp(this, v) }
        return View(this).apply {
            setBackgroundColor(MarsTheme.DIVIDER)
            layoutParams = LinearLayout.LayoutParams(-1, dp(1)).apply {
                topMargin = dp(MarsTheme.SPACE_XS_DP)
            }
        }
    }

    private fun Activity.buildRow(row: HomeChatPolicy.Row, onOpenSession: (String) -> Unit): View {
        val dp = { v: Int -> MarsTheme.dp(this, v) }
        val item = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            // Плоская строка внутри карточки: только ripple, без собственной рамки.
            background = MarsTheme.button(this@buildRow, android.graphics.Color.TRANSPARENT,
                radiusDp = MarsTheme.RADIUS_CARD_DP)
            setPadding(0, dp(MarsTheme.SPACE_SM_DP), 0, dp(MarsTheme.SPACE_SM_DP))
            isClickable = true
            isFocusable = true
            contentDescription = buildString {
                append(row.title)
                if (row.timeLabel.isNotEmpty()) append(", ").append(row.timeLabel)
                if (row.live) append(", идёт ход")
            }
            setOnClickListener { onOpenSession(row.sessionId) }
            minimumHeight = dp(MarsTheme.TOUCH_TARGET_DP)
        }
        // Живой ход — акцентная точка; обычный диалог — приглушённая.
        item.addView(MarsTheme.statusDot(this, if (row.live) MarsTheme.ACCENT else MarsTheme.BORDER_SUBTLE).apply {
            layoutParams = LinearLayout.LayoutParams(dp(8), dp(8)).apply { marginEnd = dp(MarsTheme.SPACE_SM_DP) }
        })
        item.addView(ImageView(this).apply {
            setImageDrawable(ContextCompat.getDrawable(this@buildRow, R.drawable.ic_nav_chat))
            imageTintList = android.content.res.ColorStateList.valueOf(
                if (row.live) MarsTheme.ACCENT else MarsTheme.TEXT_EM
            )
        }, LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(MarsTheme.SPACE_SM_DP) })
        item.addView(TextView(this).apply {
            text = row.title
            textSize = MarsTheme.TEXT_BODY_SP
            setTextColor(MarsTheme.TEXT_STRONG)
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        })
        if (row.timeLabel.isNotEmpty()) {
            item.addView(TextView(this).apply {
                text = row.timeLabel
                textSize = MarsTheme.TEXT_CAPTION_SP
                setTextColor(MarsTheme.TEXT_MUTED)
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.END
                setPadding(dp(MarsTheme.SPACE_SM_DP), 0, 0, 0)
            })
        }
        return item
    }
}
