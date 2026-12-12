package ru.mars.mobile

import android.app.Activity
import android.graphics.Typeface
import android.text.TextUtils
import android.widget.LinearLayout
import android.widget.TextView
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
     * Карточка «Музыка»: обложка трека, название, артист, транспорт
     * (prev/play-pause/next/сердечко), ползунок трека и тап по карточке → экран
     * «Музыка».
     *
     * Весь рендер и чистая логика вынесены в [MusicHomeBlockView] /
     * [MusicHomeBlockPolicy]; здесь — тонкая совместимая обёртка, чтобы вызов
     * из [HomeActivity] не менял сигнатуру. Параметр — снимок remote-сессии, а
     * не готовая подпись: решение «играет на другом устройстве» принимает
     * политика, иначе UI пришлось бы дублировать ту же ветку.
     *
     * Волна 41: шкалы громкости здесь больше нет — на её месте ползунок трека,
     * как в мини-полосе чата и списка диалогов. Громкость живёт в раскрытом плеере.
     */
    fun Activity.buildMusicBlock(
        track: MusicTrack?,
        isPlaying: Boolean,
        remoteSession: RemoteSessionView,
    ): android.view.View =
        MusicHomeBlockView.run { buildMusicCard(track, isPlaying, remoteSession) }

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
