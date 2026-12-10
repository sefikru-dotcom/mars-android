package ru.mars.mobile

import ru.mars.ui.MarsGradients
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Общие строители разметки хаба «Проекты».
 *
 * Один визуальный язык на всех вкладках: стеклянная карточка на живом 3D-фоне,
 * статус — цветом и точкой, главное действие — акцентом, вторичное — тихой
 * кнопкой. Вкладки хаба ([ProjectsOverviewSection], [ProjectsCatalogSection],
 * [ProjectsInfraSection], [ProjectsDetailActivity]) собирают экраны ТОЛЬКО из
 * этих примитивов, поэтому вид не расползается от секции к секции, а правка
 * отступов или радиуса делается в одном месте.
 *
 * Правила тач-целей: интерактив — не меньше 44dp по высоте, чипы и кнопки
 * собираются из настоящих View с `isClickable`, а не из текста со слушателем.
 */
object ProjectsUi {

    /** Базовая стеклянная карточка хаба. */
    fun card(context: Context, radiusDp: Int = 16): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(context, 16), dp(context, 14), dp(context, 16), dp(context, 14))
        background = MarsTheme.card(context, MarsTheme.SURFACE_CARD, radiusDp = radiusDp)
    }

    /** Карточка-акцент: заметно светлее обычной, для главного блока экрана. */
    fun heroCard(context: Context): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(context, 18), dp(context, 16), dp(context, 18), dp(context, 16))
        background = MarsTheme.card(context, MarsTheme.SURFACE, radiusDp = MarsTheme.RADIUS_PANEL_DP, strokeColor = MarsTheme.BORDER_MUTED)
    }

    /** Заголовок секции: название слева, необязательный бейдж справа. */
    fun sectionHeader(
        context: Context,
        title: String,
        badge: String? = null,
        badgeColor: Int = MarsTheme.TEXT_MUTED,
    ): View = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(
            TextView(context).apply {
                text = title
                textSize = MarsTheme.TEXT_TITLE_SP
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(MarsTheme.TEXT_STRONG)
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        if (!badge.isNullOrBlank()) addView(statusBadge(context, badge, badgeColor))
    }

    /** Статус: точка + подпись. Цвет несёт смысл, дублируется текстом статуса. */
    fun statusBadge(context: Context, label: String, color: Int): View = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(
            MarsTheme.statusDot(context, color),
            LinearLayout.LayoutParams(dp(context, 8), dp(context, 8)).apply { marginEnd = dp(context, 6) },
        )
        addView(
            TextView(context).apply {
                text = label
                textSize = MarsTheme.TEXT_LABEL_SP
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(color)
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            },
        )
    }

    /** Цвет статуса проекта. */
    fun toneFor(project: DashboardProject): Int = when {
        project.healthy -> MarsTheme.STATUS_ONLINE
        project.state.isBlank() -> MarsTheme.TEXT_MUTED
        else -> MarsTheme.STATUS_ERROR
    }

    /** Цвет для тона сводки «Обзора». */
    fun toneFor(summary: ProjectsHealthSummary): Int = when (summary.tone) {
        ProjectsHealthSummary.Tone.OK -> MarsTheme.STATUS_ONLINE
        ProjectsHealthSummary.Tone.WARNING -> MarsTheme.STATUS_WARNING
        ProjectsHealthSummary.Tone.EMPTY -> MarsTheme.TEXT_MUTED
    }

    /**
     * Чип фильтра: выбранный — акцентная рамка и подпись, остальные — приглушённые.
     * Высота 44dp, чтобы по полосе фильтров уверенно попадал палец.
     */
    fun chip(
        context: Context,
        label: String,
        selected: Boolean,
        onClick: () -> Unit,
    ): View = TextView(context).apply {
        text = label
        textSize = MarsTheme.TEXT_LABEL_SP
        typeface = if (selected) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        gravity = Gravity.CENTER
        setTextColor(if (selected) MarsTheme.ACCENT_TEXT else MarsTheme.TEXT)
        setPadding(dp(context, 14), 0, dp(context, 14), 0)
        minWidth = dp(context, 64)
        // 48 dp — минимальная зона нажатия; 44 dp промахивалась под палец.
        minimumHeight = dp(context, MarsTheme.TOUCH_TARGET_DP)
        gravity = Gravity.CENTER
        background = MarsTheme.button(
            context,
            if (selected) MarsTheme.ACCENT_BG else MarsTheme.SURFACE_SUBTLE,
            radiusDp = MarsTheme.RADIUS_PILL_DP,
            strokeColor = if (selected) MarsTheme.ACCENT_BORDER else MarsTheme.BORDER_SUBTLE,
        )
        isClickable = true
        isFocusable = true
        contentDescription = label
        setOnClickListener { onClick() }
    }

    /** Горизонтальная полоса чипов с локальной прокруткой (не тянет весь экран). */
    fun chipRow(context: Context, chips: List<View>): View = android.widget.HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        clipToPadding = false
        addView(
            LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                chips.forEachIndexed { index, chip ->
                    addView(
                        chip,
                        LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            dp(context, 44),
                        ).apply { if (index > 0) marginStart = dp(context, 8) },
                    )
                }
            },
        )
    }

    /** Поле поиска по каталогу: без автофокуса (клавиатура не закрывает список). */
    fun searchField(
        context: Context,
        hint: String,
        initial: String,
        onChanged: (String) -> Unit,
    ): EditText = EditText(context).apply {
        this.hint = hint
        setText(initial)
        setSelection(text.length)
        textSize = MarsTheme.TEXT_BODY_SP
        setTextColor(MarsTheme.TEXT_STRONG)
        setHintTextColor(MarsTheme.TEXT_MUTED)
        inputType = InputType.TYPE_CLASS_TEXT
        maxLines = 1
        isSingleLine = true
        minimumHeight = dp(context, MarsTheme.TOUCH_TARGET_DP)
        setPadding(dp(context, 14), 0, dp(context, 14), 0)
        background = MarsTheme.card(context, MarsTheme.SURFACE_SUBTLE, radiusDp = MarsTheme.RADIUS_CARD_DP, strokeColor = MarsTheme.BORDER_SUBTLE)
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) = onChanged(s?.toString().orEmpty())
        })
    }

    /**
     * Знак проекта: круг с первой буквой названия, тон по состоянию и группе.
     * Картинок сервер не отдаёт — буква честнее выдуманного логотипа и не
     * требует сети.
     */
    fun projectIcon(context: Context, title: String, project: DashboardProject, sizeDp: Int = 42): View {
        val letter = title.trim().firstOrNull()?.uppercase() ?: "П"
        val accent = if (!project.healthy) MarsTheme.STATUS_ERROR else {
            if (project.group == ProjectGroup.NFC) MarsTheme.ACCENT else MarsTheme.STATUS_ONLINE
        }
        return TextView(context).apply {
            text = letter
            textSize = if (sizeDp >= 42) 17f else 15f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(accent)
            background = MarsTheme.card(
                context,
                MarsGradients.withAlpha(accent, 0x1f),
                radiusDp = sizeDp / 2,
                strokeColor = MarsGradients.withAlpha(accent, 0x4d),
            )
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }.also {
            it.layoutParams = LinearLayout.LayoutParams(dp(context, sizeDp), dp(context, sizeDp))
        }
    }

    /** Кнопка действия. Главное действие — акцент, вторичное — тихая рамка. */
    fun actionButton(
        context: Context,
        label: String,
        primary: Boolean,
        onClick: () -> Unit,
    ): Button = Button(context).apply {
        text = label
        textSize = MarsTheme.TEXT_LABEL_SP
        isAllCaps = false
        setTextColor(if (primary) MarsTheme.ACCENT_TEXT else MarsTheme.TEXT_STRONG)
        background = MarsTheme.button(
            context,
            if (primary) MarsTheme.ACCENT_BG else MarsTheme.SURFACE_SUBTLE,
            radiusDp = MarsTheme.RADIUS_CARD_DP,
            strokeColor = if (primary) MarsTheme.ACCENT_BORDER else MarsTheme.BORDER,
        )
        minimumHeight = dp(context, MarsTheme.TOUCH_TARGET_DP)
        setOnClickListener { onClick() }
    }

    /** Строка «подпись → значение» для технических показателей. */
    fun metricRow(context: Context, label: String, value: String, valueColor: Int = MarsTheme.TEXT_STRONG): View =
        LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(context, 5), 0, dp(context, 5))
            addView(
                TextView(context).apply {
                    text = label
                    textSize = MarsTheme.TEXT_LABEL_SP
                    setTextColor(MarsTheme.TEXT_MUTED)
                },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            addView(
                TextView(context).apply {
                    text = value
                    textSize = MarsTheme.TEXT_LABEL_SP
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(valueColor)
                    gravity = Gravity.END
                    maxLines = 2
                },
            )
        }

    /** Тонкая линия-разделитель между строками карточки. */
    fun divider(context: Context): View = View(context).apply {
        setBackgroundColor(MarsTheme.BORDER_SUBTLE)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 1)).apply {
            topMargin = dp(context, 8)
            bottomMargin = dp(context, 8)
        }
    }

    /** Подпись-пояснение под заголовком (13sp, приглушённая). */
    fun caption(context: Context, value: String, maxLines: Int = 2): TextView = TextView(context).apply {
        text = value
        textSize = MarsTheme.TEXT_LABEL_SP
        setTextColor(MarsTheme.TEXT_MUTED)
        setLineSpacing(dp(context, 2).toFloat(), 1f)
        this.maxLines = maxLines
        ellipsize = android.text.TextUtils.TruncateAt.END
        setPadding(0, dp(context, 3), 0, 0)
    }

    /** Вертикальный отступ между блоками экрана. */
    fun gap(context: Context, dpValue: Int = 10): View = View(context).apply {
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(context, dpValue))
    }

    /** Параметры для карточки в списке: полная ширина, отступ снизу. */
    fun blockParams(context: Context, bottomDp: Int = 10): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { bottomMargin = dp(context, bottomDp) }

    /** Иконка-кнопка «⋯» для вторичных действий строки (44dp тач-цель). */
    fun overflowButton(context: Context, description: String, onClick: () -> Unit): View =
        ImageView(context).apply {
            setImageResource(R.drawable.ic_more_vert)
            imageTintList = ColorStateList.valueOf(MarsTheme.TEXT_MUTED)
            contentDescription = description
            background = MarsTheme.button(context, MarsTheme.SURFACE_SUBTLE, radiusDp = MarsTheme.RADIUS_CARD_DP, strokeColor = MarsTheme.BORDER_SUBTLE)
            setPadding(dp(context, 10), dp(context, 10), dp(context, 10), dp(context, 10))
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(dp(context, 44), dp(context, 44))
        }

    fun dp(context: Context, value: Int): Int = MarsTheme.dp(context, value)
}
