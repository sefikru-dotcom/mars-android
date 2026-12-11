package ru.mars.mobile

import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat

/**
 * Строка диалога выбора режима чата — чистые данные для JVM-тестов.
 *
 * @param mode режим, который включает строка;
 * @param label короткое имя («Всё», «Окно», «Тишина»);
 * @param description одна строка: что человек увидит, выбрав режим;
 * @param selected текущий режим (на строке — галочка и акцентный цвет).
 */
data class ChatModeRow(
    val mode: ActivityDisplayMode,
    val label: String,
    val description: String,
    val selected: Boolean,
)

/**
 * Диалог «Режим чата» (волна 40-C).
 *
 * Зачем свой диалог, а не три пилюли из `pillStack`: три режима — это выбор
 * СПОСОБА ЧТЕНИЯ, и человек должен видеть не только имя, но и что именно он
 * получит на экране. Поэтому каждая строка — имя + описание в одну строку +
 * галочка у текущего режима: выбор делается чтением, а не угадыванием.
 *
 * Стилистика — [MarsDialog] и [MarsTheme]: никаких нативных AlertDialog, ни
 * одного нового цвета. Логика выбора (что считать выбранным) — чистая
 * [rows] и покрыта JVM-тестами; Activity только рисует и применяет результат.
 */
object ChatModeDialog {

    /** Заголовок диалога. */
    const val TITLE = "Режим чата"

    /** Подзаголовок: одной фразой объясняет, что вообще переключается. */
    const val SUBTITLE = "Насколько подробно показывать работу Марса"

    /** Подпись кнопки закрытия. */
    const val CLOSE_LABEL = "Закрыть"

    /**
     * Строки диалога в фиксированном порядке цикла (Всё → Окно → Тишина).
     * Порядок задаёт [ActivityDisplayMode.values], а не порядок объявления в
     * этом файле: новый режим появится в диалоге сам.
     */
    fun rows(current: ActivityDisplayMode): List<ChatModeRow> =
        ActivityDisplayMode.values().map { mode ->
            ChatModeRow(
                mode = mode,
                label = mode.label,
                description = mode.description,
                selected = mode == current,
            )
        }

    /**
     * Капсула текущего режима для шапки чата — видимый вход в этот диалог.
     *
     * Зачем фабрика здесь, а не готовая кнопка в каркасе: шапку собирает
     * [ChatScreenScaffold], и правка чужого файла ради одной капсулы порождает
     * конфликт с параллельными волнами. Каркасу достаточно вставить готовую
     * view (см. патч в отчёте волны 40-C) и обновлять её текст тем же
     * `activityModeSelection.buttonLabel()`, что и скрытая legacy-кнопка.
     *
     * Стиль — общий стеклянный чип темы: те же токены, что у соседних пилюль
     * (никакого хардкода цвета, дизайн-гейт CI спокоен). Одна строка с
     * ellipsize — обязательное условие для плашек в шапке.
     */
    fun chip(context: Context, label: String, onClick: () -> Unit): TextView =
        TextView(context).apply {
            text = label
            textSize = MarsTheme.TEXT_CAPTION_SP
            typeface = Typeface.DEFAULT_BOLD
            isAllCaps = false
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(MarsTheme.TEXT_MUTED)
            background = MarsTheme.pill(context, MarsTheme.GLASS_CHIP, strokeColor = MarsTheme.BORDER_SUBTLE)
            val pad = MarsTheme.dp(context, MarsTheme.SPACE_SM_DP)
            setPadding(pad, MarsTheme.dp(context, 4), pad, MarsTheme.dp(context, 4))
            gravity = Gravity.CENTER
            contentDescription = "Режим чата: $label. Нажмите, чтобы выбрать другой."
            setOnClickListener { onClick() }
        }
}

/**
 * Показывает диалог выбора режима и применяет выбор.
 * Применение — то же, что у прежнего пикера (и это важно не сломать): пик
 * сохраняется в [ActivityModeSelection], состояние получает режим, эпоха хрома
 * растёт (иначе снимки карточек решат «ничего не изменилось» и транскрипт не
 * перерисуется), затем перерисовка и статус.
 */
internal fun ChatActivity.showChatModeDialog() {
    if (isFinishing || isDestroyed) return
    var dialog: Dialog? = null
    dialog = MarsDialog.show(this) { root ->
        root.addView(MarsDialog.header(this, ChatModeDialog.TITLE, null))
        root.addView(
            MarsDialog.paragraph(this, ChatModeDialog.SUBTITLE),
            LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = MarsTheme.dp(this@showChatModeDialog, 10) },
        )
        ChatModeDialog.rows(activityModeSelection.current).forEach { row ->
            root.addView(
                modeRow(row) {
                    val picked = activityModeSelection.select(row.mode)
                    dialog?.dismiss()
                    uiState.setActivityMode(picked)
                    updateActivityModeButton()
                    // Режим меняет видимость мыслей/инструментов/статуса во ВСЕХ карточках:
                    // эпоха хрома → FullRebuild вместо «снимки равны, ничего не делать».
                    transcriptChromeEpoch++
                    renderMessages()
                    setStatus()
                },
                LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = MarsTheme.dp(this@showChatModeDialog, 6) },
            )
        }
        root.addView(
            MarsDialog.buttonRow(
                this,
                MarsDialog.quietButton(this, ChatModeDialog.CLOSE_LABEL) { dialog?.dismiss() },
            ),
        )
        emptyList<View>()
    }
}

/**
 * Одна строка режима: имя, описание, галочка у текущего. Ряд — кликабельная
 * плашка с фоном темы; выбранная получает акцентную обводку и цвет имени.
 * Цвета — только токены [MarsTheme] (дизайн-гейт CI не терпит хардкода).
 */
private fun ChatActivity.modeRow(row: ChatModeRow, onClick: () -> Unit): View {
    val context = this
    fun dp(value: Int) = MarsTheme.dp(context, value)
    val box = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        isClickable = true
        isFocusable = true
        background = if (row.selected) {
            MarsTheme.card(context, MarsTheme.ACCENT_BG, radiusDp = MarsTheme.RADIUS_CARD_DP, strokeColor = MarsTheme.ACCENT_BORDER)
        } else {
            MarsTheme.card(context, MarsTheme.SURFACE_SUBTLE, radiusDp = MarsTheme.RADIUS_CARD_DP, strokeColor = MarsTheme.BORDER_SUBTLE)
        }
        setPadding(dp(MarsTheme.SPACE_MD_DP), dp(MarsTheme.SPACE_SM_DP), dp(MarsTheme.SPACE_MD_DP), dp(MarsTheme.SPACE_SM_DP))
        setOnClickListener { onClick() }
        contentDescription = if (row.selected) {
            "${row.label}, выбрано. ${row.description}"
        } else {
            "${row.label}. ${row.description}"
        }
    }

    val textCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    textCol.addView(TextView(context).apply {
        text = row.label
        textSize = MarsTheme.TEXT_LABEL_SP
        setTypeface(null, Typeface.BOLD)
        setTextColor(if (row.selected) MarsTheme.ACCENT_TEXT else MarsTheme.TEXT_STRONG)
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.END
    })
    textCol.addView(TextView(context).apply {
        text = row.description
        textSize = MarsTheme.TEXT_CAPTION_SP
        setTextColor(MarsTheme.TEXT_MUTED)
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.END
        setPadding(0, dp(2), 0, 0)
    })
    box.addView(textCol, LinearLayout.LayoutParams(0, -2, 1f))

    if (row.selected) {
        box.addView(ImageView(context).apply {
            setImageDrawable(ContextCompat.getDrawable(context, R.drawable.ic_check))
            imageTintList = ColorStateList.valueOf(MarsTheme.ACCENT_TEXT)
            contentDescription = null
        }, LinearLayout.LayoutParams(dp(16), dp(16)).apply { marginStart = dp(MarsTheme.SPACE_SM_DP) })
    }
    return box
}
