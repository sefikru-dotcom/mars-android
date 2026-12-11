package ru.mars.mobile

import android.app.Activity
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Построение блока «Хост» главной (RAM, диск, нагрузка — каждая полоской
 * с процентом). Это единственный оставшийся блок метрик: «Сервер» и
 * «Бэкапы» с главной убраны как мусор, «Хост» спущен в самый низ.
 *
 * Разбор метрик — чистая [HomeBlocksPolicy.parseHostVitals]; здесь только
 * разметка в языке [MarsTheme]. Полоски — View, не глифы: ширина заливки
 * задаётся через weight (weightSum=100).
 */
object HomeBlocksView {

    private const val BAR_HEIGHT_DP = 4

    /** Карточка «Хост»: RAM, диск, нагрузка — каждая полоской с процентом. */
    fun Activity.buildVitalsBlock(v: HomeBlocksPolicy.HostVitals): View {
        val card = HomeStatusBlocks.run { cardShell() }
        card.addView(titleText("Хост"))
        card.addView(View(this).apply {
            layoutParams = LinearLayout.LayoutParams(1, MarsTheme.dp(this@buildVitalsBlock, MarsTheme.SPACE_SM_DP))
        })
        card.addView(metricRow("RAM", v.memPct, v.memText).apply {
            setPadding(0, 0, 0, MarsTheme.dp(this@buildVitalsBlock, MarsTheme.SPACE_SM_DP))
        })
        card.addView(metricRow("Диск", v.diskPct, v.diskText).apply {
            setPadding(0, 0, 0, MarsTheme.dp(this@buildVitalsBlock, MarsTheme.SPACE_SM_DP))
        })
        card.addView(bodyText("Нагрузка: ${v.loadText}", MarsTheme.TEXT))
        return card
    }

    // --- Карточка и тексты ---------------------------------------------------------------

    private fun Activity.titleText(text: String): TextView =
        TextView(this).apply {
            this.text = text
            setTextColor(MarsTheme.TEXT)
            textSize = MarsTheme.TEXT_TITLE_SP
            typeface = Typeface.DEFAULT_BOLD
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
        }

    private fun Activity.bodyText(text: String, color: Int = MarsTheme.TEXT_MUTED): TextView =
        TextView(this).apply {
            this.text = text
            setTextColor(color)
            textSize = MarsTheme.TEXT_BODY_SP
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
        }

    // --- Полоска-индикатор ---------------------------------------------------------------

    private fun Activity.toneColor(tone: Int): Int = when (tone) {
        2 -> MarsTheme.STATUS_ERROR
        1 -> MarsTheme.STATUS_WARNING
        else -> MarsTheme.STATUS_ONLINE
    }

    /**
     * Горизонтальная полоска: фон SURFACE_SUBTLE, закрашенная часть — цветом по
     * [HomeBlocksPolicy.vitalsTone], ширина через weight (weightSum=100f).
     * Высота 4dp, скругление — половина высоты.
     */
    private fun Activity.metricBar(pct: Int): View {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            weightSum = 100f
            val h = MarsTheme.dp(this@metricBar, BAR_HEIGHT_DP)
            background = GradientDrawable().apply {
                setColor(MarsTheme.SURFACE_SUBTLE)
                cornerRadius = h / 2f
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                h,
            )
        }
        val fill = View(this).apply {
            background = GradientDrawable().apply {
                setColor(toneColor(HomeBlocksPolicy.vitalsTone(pct)))
                cornerRadius = MarsTheme.dp(this@metricBar, BAR_HEIGHT_DP) / 2f
            }
        }
        val rest = View(this)
        val clamped = pct.coerceIn(0, 100)
        bar.addView(fill, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, clamped.toFloat()))
        bar.addView(rest, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, (100 - clamped).toFloat()))
        return bar
    }

    /** Одна строка-метрика: подпись слева, процент справа, полоска ниже. */
    private fun Activity.metricRow(label: String, pct: Int, valueText: String): LinearLayout {
        val row = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        head.addView(TextView(this).apply {
            text = label
            setTextColor(MarsTheme.TEXT_MUTED)
            textSize = MarsTheme.TEXT_LABEL_SP
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        head.addView(TextView(this).apply {
            text = "$pct%"
            setTextColor(MarsTheme.TEXT)
            textSize = MarsTheme.TEXT_LABEL_SP
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.END
        })
        row.addView(head)
        if (valueText.isNotBlank()) {
            row.addView(bodyText(valueText).apply {
                setPadding(0, MarsTheme.dp(this@metricRow, 2), 0, MarsTheme.dp(this@metricRow, 4))
            })
        } else {
            row.addView(View(this).apply {
                layoutParams = LinearLayout.LayoutParams(1, MarsTheme.dp(this@metricRow, 4))
            })
        }
        row.addView(metricBar(pct))
        return row
    }
}
