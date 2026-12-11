package ru.mars.mobile

import android.app.Activity
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import ru.mars.network.model.MusicTrack

/**
 * Карточки главной, которые показывают ЖИВОЕ СОСТОЯНИЕ связи с сервером и музыку.
 *
 * Отличие от [HomeHubPolicy] «Сейчас»: там одна карточка по приоритету (что важнее
 * показать прямо сейчас), здесь — постоянные блоки состояния, которые есть на экране
 * всегда и отвечают на «всё ли в порядке» и «что играет».
 *
 * Почему состояние связи считается по факту загрузки, а не по `/api/status`:
 * маршрут статуса требует авторизации и отдаёт 401 без неё, а экран уже знает
 * результат своей загрузки. Показывать «онлайн» по наличию токена — выдумка;
 * единственный достоверный признак — успешный ответ списка диалогов.
 */
object HomeStatusBlocks {

    /**
     * Состояние связи с сервером Марса.
     *
     * [lastSyncMillis] — время последнего успешного ответа; null — ещё не было.
     * [sessionCount] — сколько диалогов пришло (0 — сервер ответил, но пусто).
     */
    data class ServerLink(
        val reachable: Boolean?,
        val lastSyncMillis: Long?,
        val sessionCount: Int,
    ) {
        /** Человеческая подпись состояния. */
        val label: String
            get() = when {
                reachable == null -> "Проверяю связь…"
                reachable == false -> "Нет связи с сервером"
                sessionCount == 0 -> "Связь есть · диалогов нет"
                else -> "Связь есть"
            }

        /** Подпись количества диалогов с правильным склонением. */
        val sessionsLabel: String
            get() = when {
                reachable != true -> ""
                sessionCount == 0 -> ""
                else -> "$sessionCount ${pluralSessions(sessionCount)}"
            }
    }

    /** Русское склонение «диалог/диалога/диалогов». */
    fun pluralSessions(n: Int): String {
        val mod10 = Math.abs(n) % 10
        val mod100 = Math.abs(n) % 100
        return when {
            mod10 == 1 && mod100 != 11 -> "диалог"
            mod10 in 2..4 && mod100 !in 12..14 -> "диалога"
            else -> "диалогов"
        }
    }

    /**
     * Снимок связи из результата загрузки: [succeeded] — запрос завершился,
     * [count] — сколько строк пришло.
     */
    fun linkFrom(succeeded: Boolean, count: Int, nowMillis: Long): ServerLink =
        ServerLink(reachable = succeeded, lastSyncMillis = if (succeeded) nowMillis else null, sessionCount = count)

    /**
     * Карточка «Сервер»: точка состояния + подпись + число диалогов + время синхронизации.
     */
    fun Activity.buildServerBlock(link: ServerLink): View {
        val card = cardShell()
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val dotColor = when (link.reachable) {
            true -> MarsTheme.STATUS_ONLINE
            false -> MarsTheme.STATUS_ERROR
            null -> MarsTheme.TEXT_MUTED
        }
        head.addView(MarsTheme.statusDot(this, dotColor).apply {
            layoutParams = LinearLayout.LayoutParams(dp(8), dp(8))
        })
        head.addView(label("Сервер", MarsTheme.TEXT_CAPTION_SP, MarsTheme.TEXT_MUTED, bold = true), 
            LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(MarsTheme.SPACE_SM_DP) })
        card.addView(head)

        card.addView(label(link.label, MarsTheme.TEXT_BODY_SP, MarsTheme.TEXT_STRONG, bold = true),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(MarsTheme.SPACE_SM_DP) })

        if (link.sessionsLabel.isNotEmpty()) {
            card.addView(label(link.sessionsLabel, MarsTheme.TEXT_LABEL_SP, MarsTheme.TEXT_MUTED),
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2) })
        }
        return card
    }

    /**
     * Карточка «Музыка»: обложка трека, название, артист, транспорт (prev/play/next),
     * слайдер громкости и тап по карточке → экран «Музыка».
     *
     * Весь рендер и чистая логика вынесены в [MusicHomeBlockView] /
     * [MusicHomeBlockPolicy]; здесь — тонкая совместимая обёртка, чтобы вызов
     * из [HomeActivity] не менял сигнатуру.
     */
    fun Activity.buildMusicBlock(track: MusicTrack?, isPlaying: Boolean, remoteSession: RemoteSessionView): View =
        MusicHomeBlockView.run { buildMusicCard(track, isPlaying, remoteSession, MusicSession.localVolume) }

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

    /** Цвет по порогу нагрузки — используется блоками хоста (общий словарь тонов). */
    fun toneColorFor(tone: Int): Int = when (tone) {
        2 -> MarsTheme.STATUS_ERROR
        1 -> MarsTheme.STATUS_WARNING
        else -> MarsTheme.STATUS_ONLINE
    }

    /**
     * Единая карточка-оболочка блока главной: фон SURFACE, hairline-обводка,
     * радиус панели, поля 14/12, поле внутри контента 22dp, внешний отступ снизу 8dp.
     *
     * Общая для всех блоков, чтобы блоки не разъезжались по геометрии: раньше
     * каждый экран собирал карточку сам, и отступы расходились на 2–4 dp.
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
