package ru.mars.mobile

import android.app.Activity
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Построение живых информативных блоков главной (Хост / Проекты / Бэкапы).
 * Функции-расширения на Activity строят View — интеграцию в разметку экрана
 * (куда addView) делает вызывающий экран.
 *
 * Все размеры и цвета — только из шкалы [MarsTheme]: кегли TEXT_*_SP,
 * отступы SPACE_*_DP, радиусы RADIUS_*_DP, статусы STATUS_*. Полоски и точки —
 * View, не глифы. Нативный ProgressBar не используется: ширина заливки задаётся
 * через weight (weightSum=100).
 */
object HomeBlocksView {

    private const val BAR_HEIGHT_DP = 4
    private const val DOT_SIZE_DP = 8

    // --- Карточка-обёртка ---------------------------------------------------------------

    private fun Activity.cardShell(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = MarsTheme.card(
                this@cardShell,
                MarsTheme.SURFACE,
                radiusDp = MarsTheme.RADIUS_PANEL_DP,
                strokeColor = MarsTheme.BORDER_SUBTLE,
            )
            setPadding(
                MarsTheme.dp(this@cardShell, 14),
                MarsTheme.dp(this@cardShell, 12),
                MarsTheme.dp(this@cardShell, 14),
                MarsTheme.dp(this@cardShell, 12),
            )
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                bottomMargin = MarsTheme.dp(this@cardShell, 8)
            }
        }
    }

    private fun Activity.titleText(text: String): TextView {
        return TextView(this).apply {
            this.text = text
            setTextColor(MarsTheme.TEXT)
            textSize = MarsTheme.TEXT_TITLE_SP
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
        }
    }

    private fun Activity.bodyText(text: String, color: Int = MarsTheme.TEXT_MUTED): TextView {
        return TextView(this).apply {
            this.text = text
            setTextColor(color)
            textSize = MarsTheme.TEXT_BODY_SP
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
        }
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

    // --- Блоки ---------------------------------------------------------------------------

    /** Карточка «Хост»: RAM, диск, нагрузка — каждая полоской с процентом. */
    fun Activity.buildVitalsBlock(v: HomeBlocksPolicy.HostVitals): View {
        val card = cardShell()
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

    /** Карточка «Проекты»: крупно «N из M работают», ниже упавшие с красной точкой. */
    fun Activity.buildProjectsBlock(v: HomeBlocksPolicy.ProjectsVitals): View {
        val card = cardShell()
        card.addView(titleText("Проекты"))
        card.addView(View(this).apply {
            layoutParams = LinearLayout.LayoutParams(1, MarsTheme.dp(this@buildProjectsBlock, MarsTheme.SPACE_SM_DP))
        })
        val headline = if (v.healthy == v.total) "Все ${v.total} работают" else "${v.healthy} из ${v.total} работают"
        card.addView(bodyText(headline, MarsTheme.TEXT))
        if (v.broken.isNotEmpty()) {
            card.addView(View(this).apply {
                layoutParams = LinearLayout.LayoutParams(1, MarsTheme.dp(this@buildProjectsBlock, MarsTheme.SPACE_SM_DP))
            })
            v.broken.forEach { name ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, MarsTheme.dp(this@buildProjectsBlock, 2), 0, MarsTheme.dp(this@buildProjectsBlock, 2))
                }
                val dot = MarsTheme.statusDot(this, MarsTheme.STATUS_ERROR)
                row.addView(dot, LinearLayout.LayoutParams(
                    MarsTheme.dp(this, DOT_SIZE_DP), MarsTheme.dp(this, DOT_SIZE_DP)))
                row.addView(TextView(this).apply {
                    text = name
                    setTextColor(MarsTheme.TEXT_EM)
                    textSize = MarsTheme.TEXT_LABEL_SP
                    isSingleLine = true
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(MarsTheme.dp(this@buildProjectsBlock, MarsTheme.SPACE_SM_DP), 0, 0, 0)
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                })
                card.addView(row)
            }
        }
        return card
    }

    /** Карточка «Бэкапы»: дата последнего, число служб, предупреждение если старше 2 дней. */
    fun Activity.buildBackupBlock(v: HomeBlocksPolicy.BackupVitals): View {
        val card = cardShell()
        card.addView(titleText("Бэкапы"))
        card.addView(View(this).apply {
            layoutParams = LinearLayout.LayoutParams(1, MarsTheme.dp(this@buildBackupBlock, MarsTheme.SPACE_SM_DP))
        })
        card.addView(bodyText("Последний: ${v.lastWhen} · ${v.services} служб", MarsTheme.TEXT))
        if (v.ageDays != null && v.ageDays > 2) {
            card.addView(View(this).apply {
                layoutParams = LinearLayout.LayoutParams(1, MarsTheme.dp(this@buildBackupBlock, 4))
            })
            card.addView(bodyText("Бэкап старше 2 дней (${v.ageDays} дн.)", MarsTheme.STATUS_WARNING))
        }
        return card
    }

    /** Заголовок секции: кегль TEXT_LABEL_SP, TEXT_MUTED, bold, letterSpacing. */
    fun Activity.buildSectionHeader(text: String): View {
        return TextView(this).apply {
            this.text = text
            setTextColor(MarsTheme.TEXT_MUTED)
            textSize = MarsTheme.TEXT_LABEL_SP
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            letterSpacing = 0.04f
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            setPadding(
                0,
                MarsTheme.dp(this@buildSectionHeader, MarsTheme.SPACE_LG_DP),
                0,
                MarsTheme.dp(this@buildSectionHeader, MarsTheme.SPACE_SM_DP),
            )
        }
    }
}
