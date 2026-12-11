package ru.mars.mobile

import android.app.Activity
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import ru.mars.network.model.MusicTrack

/**
 * Блоки главной, которые показывают живое состояние: карточка-оболочка всех
 * блоков [cardShell] и карточка «Музыка» [buildMusicBlock].
 *
 * Блоки «Сервер» и «Бэкапы» с главной удалены (мусор по решению владельца);
 * склонение «диалогов» переехало в чистую [HomeChatPolicy], количество
 * проектов считает [HomeProjectsPolicy], хост — [HomeBlocksPolicy].
 */
object HomeStatusBlocks {

    /**
     * Карточка «Музыка»: трек, исполнитель, крупная кнопка play/pause прямо на главной.
     *
     * Тап по телу карточки открывает раздел «Музыка»; кнопка в карточке управляет
     * локальным плеером — не уводит со экрана, потому что это частое действие.
     */
    fun Activity.buildMusicBlock(track: MusicTrack?, isPlaying: Boolean, remoteLabel: String?): View {
        val card = cardShell()
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        // Обложка или акцентная плашка с нотой, если обложки нет.
        val art = FrameLayout(this)
        val placeholder = GradientDrawable().apply {
            setColor(MarsTheme.ACCENT_BG)
            cornerRadius = dp(MarsTheme.RADIUS_CHIP_DP).toFloat()
        }
        art.background = placeholder
        art.addView(ImageView(this).apply {
            setImageDrawable(ContextCompat.getDrawable(this@buildMusicBlock, R.drawable.ic_nav_music))
            imageTintList = android.content.res.ColorStateList.valueOf(MarsTheme.ACCENT)
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }, FrameLayout.LayoutParams(-1, -1))
        row.addView(art, LinearLayout.LayoutParams(dp(44), dp(44)))

        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(label(
            track?.title?.takeIf { it.isNotBlank() } ?: "Ничего не играет",
            MarsTheme.TEXT_BODY_SP, MarsTheme.TEXT_STRONG, bold = true,
        ), LinearLayout.LayoutParams(-1, -2))
        val sub = track?.artist?.takeIf { it.isNotBlank() }
            ?: remoteLabel?.takeIf { it.isNotBlank() }
            ?: "Откройте раздел, чтобы выбрать"
        texts.addView(label(sub, MarsTheme.TEXT_LABEL_SP, MarsTheme.TEXT_MUTED),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2) })
        row.addView(texts, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(MarsTheme.SPACE_MD_DP) })

        // Кнопка play/pause: только когда есть что играть/паузить.
        if (track != null) {
            val control = MarsTheme.circleIconButton(
                this,
                if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play,
                if (isPlaying) "Пауза" else "Играть",
                bg = MarsTheme.NAV_ACTIVE_BG,
                iconTint = MarsTheme.ACCENT,
                sizeDp = 40,
                strokeColor = MarsTheme.ACCENT_BORDER,
            ).apply {
                setOnClickListener { MarsMusicPlayer.togglePlay() }
            }
            row.addView(control, LinearLayout.LayoutParams(dp(40), dp(40)))
        }
        card.addView(row)
        return card
    }

    // --- мелкие помощники разметки ------------------------------------------------------------

    private fun Activity.dp(v: Int) = MarsTheme.dp(this, v)

    private fun Activity.label(
        text: String,
        sizeSp: Float,
        color: Int,
        bold: Boolean = false,
    ): TextView = TextView(this).apply {
        this.text = text
        textSize = sizeSp
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.END
    }

    /**
     * Единая карточка-оболочка блока главной: фон SURFACE, hairline-обводка,
     * радиус панели, поля 16/12, внешний отступ снизу 8dp.
     *
     * Общая для всех блоков, чтобы блоки не разъезжались по геометрии.
     */
    fun Activity.cardShell(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = MarsTheme.card(
            this@cardShell,
            MarsTheme.SURFACE,
            radiusDp = MarsTheme.RADIUS_PANEL_DP,
            strokeColor = MarsTheme.BORDER_SUBTLE,
        )
        val padH = dp(MarsTheme.SPACE_LG_DP)
        val padV = dp(MarsTheme.SPACE_MD_DP)
        setPadding(padH, padV, padH, padV)
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply {
            bottomMargin = dp(MarsTheme.SPACE_SM_DP)
        }
    }
}
