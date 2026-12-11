package ru.mars.mobile

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat

/**
 * Новый пикер модели: аккуратный список с поиском и группировкой по провайдеру
 * вместо плоского pillStack («как лист тетрадки»). Оболочка — стандартная
 * модальная [MarsDialog.show]; внутри — строка поиска, заголовки групп и
 * кликабельные ряды 52dp с галочкой у выбранной.
 */
object ModelPickerDialog {

    private const val ROW_HEIGHT_DP = 52
    private const val ROW_GAP_DP = 6
    private const val MAX_LIST_HEIGHT_SCREEN_RATIO = 0.6f

    data class ModelPickerSpec(
        val groups: List<ModelProviderGroup>,
        val selectedId: String?,
        val title: String = "Модель Марса",
    )

    fun show(activity: Activity, spec: ModelPickerSpec, onPick: (String) -> Unit) {
        val dp = { v: Int -> MarsTheme.dp(activity, v) }
        val totalCount = spec.groups.sumOf { it.rows.size }
        val badge = if (totalCount > 0) totalCount.toString() else null
        var dialog: android.app.Dialog? = null
        // Тап по модели закрывает окно и только потом применяет выбор: dismiss внутри
        // колбэка, иначе пикер остаётся на экране (регресс против старого pillStack).
        val pick: (String) -> Unit = { id ->
            dialog?.dismiss()
            onPick(id)
        }

        // Все строки плоским списком для поиска; при поиске показываем
        // найденные ряды одной группой без заголовков провайдеров.
        val allRows: List<Pair<ModelRow, (() -> Unit)>> =
            spec.groups.flatMap { group ->
                group.rows.map { row -> row to { pick(row.id) } }
            }

        val listContainer = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }

        fun renderList(query: String) {
            listContainer.removeAllViews()
            if (query.isBlank()) {
                spec.groups.forEachIndexed { gIndex, group ->
                    if (group.rows.isEmpty()) return@forEachIndexed
                    listContainer.addView(groupHeader(activity, group.providerLabel, gIndex > 0))
                    group.rows.forEachIndexed { rIndex, row ->
                        listContainer.addView(modelRow(activity, row, dp) { pick(row.id) })
                        if (rIndex < group.rows.lastIndex) {
                            listContainer.addView(spacer(activity, dp))
                        }
                    }
                }
            } else {
                val found = ModelPickerPolicy.search(allRows, query,
                    labelOf = { it.first.label }, providerOf = { it.first.provider })
                found.forEachIndexed { index, pair ->
                    listContainer.addView(modelRow(activity, pair.first, dp) { pick(pair.first.id) })
                    if (index < found.lastIndex) {
                        listContainer.addView(spacer(activity, dp))
                    }
                }
                if (found.isEmpty()) {
                    listContainer.addView(TextView(activity).apply {
                        text = "Ничего не найдено"
                        textSize = MarsTheme.TEXT_BODY_SP
                        setTextColor(MarsTheme.TEXT_MUTED)
                        gravity = Gravity.CENTER
                        setPadding(0, dp(MarsTheme.SPACE_LG_DP), 0, dp(MarsTheme.SPACE_LG_DP))
                    })
                }
            }
        }

        val searchField = EditText(activity).apply {
            hint = "Найти модель"
            setHintTextColor(MarsTheme.TEXT_MUTED)
            setTextColor(MarsTheme.TEXT_STRONG)
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, MarsTheme.TEXT_BODY_SP)
            isSingleLine = true
            background = MarsTheme.card(
                activity,
                MarsTheme.SURFACE_SUBTLE,
                radiusDp = MarsTheme.RADIUS_CARD_DP,
            )
            val pad = dp(MarsTheme.SPACE_MD_DP)
            setPadding(dp(38), pad, pad, pad) // место под иконку поиска слева
            val icon = ContextCompat.getDrawable(activity, R.drawable.ic_search)?.mutate()?.apply {
                setTint(MarsTheme.TEXT_MUTED)
                setBounds(0, 0, dp(18), dp(18))
            }
            setCompoundDrawablesRelative(icon, null, null, null)
            compoundDrawablePadding = dp(MarsTheme.SPACE_SM_DP)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    renderList(s?.toString().orEmpty())
                }
            })
        }

        renderList("")

        // Список ограничен ~60% высоты экрана, чтобы диалог не растягивался на весь экран.
        val maxListHeight = (activity.resources.displayMetrics.heightPixels * MAX_LIST_HEIGHT_SCREEN_RATIO).toInt()
        val listScroll = object : ScrollView(activity) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                super.onMeasure(
                    widthMeasureSpec,
                    MeasureSpec.makeMeasureSpec(maxListHeight, MeasureSpec.AT_MOST)
                )
            }
        }.apply {
            isVerticalScrollBarEnabled = false
            addView(listContainer, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val listWrap = FrameLayout(activity).apply {
            addView(listScroll, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        }

        dialog = MarsDialog.show(activity) { root ->
            root.addView(MarsDialog.header(activity, spec.title, badge))
            root.addView(searchField, LinearLayout.LayoutParams(-1, -2))
            root.addView(
                listWrap,
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(MarsTheme.SPACE_MD_DP) },
            )
            root.addView(
                MarsDialog.buttonRow(
                    activity,
                    MarsDialog.quietButton(activity, "Отмена") { dialog?.dismiss() },
                ),
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(MarsTheme.SPACE_SM_DP) },
            )
            emptyList()
        }
    }

    private fun groupHeader(activity: Activity, label: String, addTopMargin: Boolean): TextView =
        TextView(activity).apply {
            text = label.uppercase()
            textSize = MarsTheme.TEXT_CAPTION_SP
            setTextColor(MarsTheme.TEXT_MUTED)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            letterSpacing = 0.06f
            includeFontPadding = false
            setPadding(0, 0, 0, dp(activity, MarsTheme.SPACE_SM_DP))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply {
                if (addTopMargin) topMargin = dp(activity, MarsTheme.SPACE_LG_DP)
            }
        }

    private fun spacer(activity: Activity, dp: (Int) -> Int): View =
        View(activity).apply {
            layoutParams = LinearLayout.LayoutParams(-1, dp(ROW_GAP_DP))
        }

    private fun modelRow(
        activity: Activity,
        row: ModelRow,
        dp: (Int) -> Int,
        onClick: () -> Unit,
    ): LinearLayout {
        val bg = if (row.selected) MarsTheme.ACCENT_BG else MarsTheme.SURFACE_SUBTLE
        val stroke = if (row.selected) MarsTheme.ACCENT_BORDER else MarsTheme.BORDER_SUBTLE
        return LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(ROW_HEIGHT_DP)
            setPadding(dp(14), 0, dp(14), 0)
            background = MarsTheme.clickableCard(
                activity, bg, radiusDp = MarsTheme.RADIUS_CARD_DP, strokeColor = stroke
            )
            isClickable = true
            isFocusable = true
            contentDescription = ModelPickerPolicy.titleFor(row) +
                if (row.selected) ", выбрано" else ""
            setOnClickListener { onClick() }

            addView(TextView(activity).apply {
                text = ModelPickerPolicy.titleFor(row)
                textSize = MarsTheme.TEXT_BODY_SP
                setTextColor(MarsTheme.TEXT_STRONG)
                isSingleLine = true
                ellipsize = android.text.TextUtils.TruncateAt.END
                includeFontPadding = false
            }, LinearLayout.LayoutParams(0, -2, 1f))

            if (row.selected) {
                addView(ImageView(activity).apply {
                    setImageDrawable(ContextCompat.getDrawable(activity, R.drawable.ic_check))
                    imageTintList = ColorStateList.valueOf(MarsTheme.ACCENT)
                }, LinearLayout.LayoutParams(dp(18), dp(18)).apply {
                    marginStart = dp(MarsTheme.SPACE_SM_DP)
                })
            }
        }
    }

    private fun dp(activity: Activity, value: Int): Int = MarsTheme.dp(activity, value)
}
