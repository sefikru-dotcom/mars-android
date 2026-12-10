package ru.mars.mobile

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import ru.mars.network.model.MusicTrack

/**
 * Переиспользуемая полоса мини-плеера для ЭКРАНОВ СПИСКА (список диалогов, хаб-уровень).
 *
 * Зачем отдельный компонент: до этой правки полоса жила только в экране диалога
 * ([ChatScreenScaffold]). Открыв список диалогов — первый экран после запуска — Стеф
 * не видел ни следа того, что на ноутбуке играет музыка. Волна 31 показала состояние
 * только в одном месте, и это читалось как «ничего не работает».
 *
 * Решения о текстах и видимости принимает ТА ЖЕ чистая логика — [MiniPlayerPresenter],
 * поэтому полоса в списке и полоса в диалоге показывают одно и то же состояние и не
 * расходятся молча. Здесь только раскладка.
 *
 * Действия вызывающей стороны:
 * - [onOpenMusic] — тап по полосе (не по кнопкам);
 * - [onTogglePlay], [onNext], [onPrevious] — локально или пультом (решает вызывающий);
 * - [onVolume] — 0..100;
 * - [onListenHere] — «Слушать здесь».
 */
internal class MusicMiniBarView(
    context: Context,
    private val onOpenMusic: () -> Unit,
    private val onTogglePlay: () -> Unit,
    private val onNext: () -> Unit,
    private val onPrevious: () -> Unit,
    private val onVolume: (Int) -> Unit,
    private val onListenHere: () -> Unit,
) {
    val root: LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(context, 12), dp(context, 8), dp(context, 10), dp(context, 8))
        background = MarsTheme.card(context, MarsTheme.SURFACE_CARD, radiusDp = MarsTheme.RADIUS_CARD_DP, strokeColor = MarsTheme.BORDER)
        visibility = View.GONE
        isClickable = true
        setOnClickListener { onOpenMusic() }
    }

    private val trackLine: TextView
    private val remoteLine: TextView
    private val playBtn: ImageButton
    private val listenBtn: TextView
    private val volumeSeek: SeekBar

    /** Последнее применённое состояние: сравнение по видимости, не по View.visibility. */
    var isShown: Boolean = false
        private set

    init {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        row.addView(
            ImageView(context).apply {
                setImageDrawable(ContextCompat.getDrawable(context, R.drawable.ic_nav_music))
                imageTintList = ColorStateList.valueOf(MarsTheme.ACCENT)
            },
            LinearLayout.LayoutParams(dp(context, 18), dp(context, 18)).apply { marginEnd = dp(context, 8) },
        )

        val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        trackLine = TextView(context).apply {
            textSize = MarsTheme.TEXT_LABEL_SP
            setTextColor(MarsTheme.TEXT_STRONG)
            typeface = Typeface.DEFAULT_BOLD
            isSingleLine = true
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        column.addView(trackLine)
        remoteLine = TextView(context).apply {
            textSize = MarsTheme.TEXT_CAPTION_SP
            setTextColor(MarsTheme.ACCENT_TEXT)
            isSingleLine = true
            ellipsize = android.text.TextUtils.TruncateAt.END
            visibility = View.GONE
        }
        column.addView(remoteLine)
        row.addView(column, LinearLayout.LayoutParams(0, -2, 1f))

        val prev = MarsTheme.circleIconButton(
            context, R.drawable.ic_skip_prev, "Предыдущий трек",
            bg = MarsTheme.SURFACE_SUBTLE, iconTint = MarsTheme.TEXT_MUTED, sizeDp = 32,
        ).apply { setOnClickListener { onPrevious() } }
        row.addView(prev, LinearLayout.LayoutParams(dp(context, 32), dp(context, 32)))

        playBtn = MarsTheme.circleIconButton(
            context, R.drawable.ic_play, MusicA11yPolicy.ACTION_PLAY,
            bg = MarsTheme.ACCENT, iconTint = MarsTheme.TEXT_STRONG, sizeDp = 34,
        ).apply { setOnClickListener { onTogglePlay() } }
        row.addView(playBtn, LinearLayout.LayoutParams(dp(context, 34), dp(context, 34)).apply { marginStart = dp(context, 6) })

        val next = MarsTheme.circleIconButton(
            context, R.drawable.ic_skip_next, "Следующий трек",
            bg = MarsTheme.SURFACE_SUBTLE, iconTint = MarsTheme.TEXT_MUTED, sizeDp = 32,
        ).apply { setOnClickListener { onNext() } }
        row.addView(next, LinearLayout.LayoutParams(dp(context, 32), dp(context, 32)).apply { marginStart = dp(context, 6) })

        root.addView(row, LinearLayout.LayoutParams(-1, -2))

        // Вторая строка: «Слушать здесь» (только при чужой сессии) + громкость.
        val lower = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        listenBtn = TextView(context).apply {
            text = "Слушать здесь"
            textSize = MarsTheme.TEXT_CAPTION_SP
            setTextColor(MarsTheme.TEXT_STRONG)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(context, 10), dp(context, 4), dp(context, 10), dp(context, 4))
            background = MarsTheme.button(context, MarsTheme.ACCENT, 8, MarsTheme.ACCENT)
            isClickable = true
            isFocusable = true
            contentDescription = "Слушать здесь: перенести воспроизведение на это устройство"
            visibility = View.GONE
            setOnClickListener { onListenHere() }
        }
        lower.addView(listenBtn, LinearLayout.LayoutParams(-2, -2))

        lower.addView(
            ImageView(context).apply {
                setImageDrawable(ContextCompat.getDrawable(context, R.drawable.ic_volume))
                imageTintList = ColorStateList.valueOf(MarsTheme.TEXT_MUTED)
            },
            LinearLayout.LayoutParams(dp(context, 16), dp(context, 16)).apply { marginStart = dp(context, 10) },
        )
        volumeSeek = SeekBar(context).apply {
            max = 100
            progress = 100
            contentDescription = "Громкость"
            progressTintList = ColorStateList.valueOf(MarsTheme.ACCENT)
            thumbTintList = ColorStateList.valueOf(MarsTheme.ACCENT)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, value: Int, fromUser: Boolean) {
                    // Программное обновление из сессии не командует никому: иначе слайдер
                    // и сервер зациклят друг друга.
                    if (fromUser) onVolume(value)
                }
                override fun onStartTrackingTouch(bar: SeekBar?) = Unit
                override fun onStopTrackingTouch(bar: SeekBar?) = Unit
            })
        }
        lower.addView(volumeSeek, LinearLayout.LayoutParams(0, dp(context, 26), 1f).apply { marginStart = dp(context, 6) })
        root.addView(lower, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(context, 2) })
    }

    /**
     * Применяет посчитанное состояние [MiniPlayerPresenter.resolveFor]. Полоса только
     * раскладывает то, что решила чистая логика, — никаких собственных правил видимости.
     */
    fun render(state: MiniPlayerUiState, isPlaying: Boolean) {
        isShown = state.visible
        if (!state.visible) {
            root.visibility = View.GONE
            return
        }
        root.visibility = View.VISIBLE
        trackLine.text = state.titleText
        // Remote-подпись («Играет на X») и кнопка переноса живут только при чужой сессии.
        remoteLine.text = state.remoteLabel
        remoteLine.visibility = if (state.remoteLabel.isNotBlank()) View.VISIBLE else View.GONE
        listenBtn.visibility = if (state.showListenHere) View.VISIBLE else View.GONE
        playBtn.setImageDrawable(ContextCompat.getDrawable(root.context, if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play))
        playBtn.contentDescription = MusicA11yPolicy.playPauseAction(isPlaying)
        if (volumeSeek.progress != state.volumePercent) volumeSeek.progress = state.volumePercent
    }

    private fun dp(context: Context, value: Int): Int = MarsTheme.dp(context, value)
}

/**
 * Снимок полосы для конкретного трека/сессии — единая точка, чтобы экран списка не
 * повторял расчёт презентера.
 */
internal fun MusicMiniBarView.renderFor(
    view: RemoteSessionView,
    localTrack: MusicTrack?,
    localIsPlaying: Boolean,
    localVolume: Float,
) {
    val state = MiniPlayerPresenter.resolveFor(
        view = view,
        localTrack = localTrack,
        localIsPlaying = localIsPlaying,
        localVolumePercent = MiniPlayerPresenter.percentOf(localVolume.toDouble()),
    )
    render(state, localIsPlaying)
}
