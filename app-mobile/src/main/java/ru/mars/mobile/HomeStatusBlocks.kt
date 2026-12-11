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
