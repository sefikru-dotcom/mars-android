package ru.mars.mobile

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import ru.mars.network.model.MusicTrack

/**
 * ЕДИНСТВЕННАЯ полоса мини-плеера Марса — общая для ЭКРАНА ДИАЛОГА и СПИСКА ДИАЛОГОВ.
 * До волны 41 мини-полоса была нарисована дважды (этот файл и своя сборка в
 * [ChatScreenScaffold]) и успела разойтись: сердечко стояло между play и «следующий»,
 * порядок кнопок был другой, а место ползунка трека занимала громкость.
 * Один компонент — один порядок и одно поведение.
 *
 * Экран музыки использует не мини-полосу, а полноценную панель ([MusicPlayerBarSection])
 * со своей строкой времени и громкостью: там место есть, здесь его нет.
 *
 * Порядок кнопок (слева направо, как на экране музыки): обложка, название,
 * пред, play/pause, след, сердечко. Сердечко — ПОСЛЕ «следующий», а не между
 * play и next: так оно не разрывает транспорт и не читается как часть перехода.
 *
 * Нижняя строка — «Слушать здесь» (только при чужой сессии) и ПОЛЗУНОК ТРЕКА,
 * а не громкость: громкость живёт в раскрытом плеере музыки, где ей есть место.
 *
 * Решения о текстах и видимости принимает [MiniPlayerPresenter] — тот же для всех
 * поверхностей, поэтому полосы не расходятся молча.
 *
 * Действия вызывающей стороны:
 * - [onOpenMusic] — тап по полосе (не по кнопкам);
 * - [onTogglePlay], [onNext], [onPrevious] — локально или пультом (решает вызывающий);
 * - [onSeek] — перемотка 0..100 (только если известна длительность);
 * - [onListenHere] — «Слушать здесь».
 */
internal class MusicMiniBarView(
    context: Context,
    private val onOpenMusic: () -> Unit,
    private val onTogglePlay: () -> Unit,
    private val onNext: () -> Unit,
    private val onPrevious: () -> Unit,
    /** Перемотка трека: значение 0..100 от ползунка прогресса. */
    private val onSeek: (Int) -> Unit,
    private val onListenHere: () -> Unit,
    /** Лайк/анлайк трека полосы: реализует хост, полоса только зовёт. */
    private val onToggleFavorite: (MusicTrack) -> Unit = {},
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
    private lateinit var progressSeek: SeekBar
    private val cover: ImageView
    private val coverPlaceholder: ImageView
    private val heartBtn: ImageButton

    /** Трек, который сейчас в полосе: по нему идёт лайк. */
    private var currentTrack: MusicTrack? = null

    /** Последнее применённое состояние: сравнение по видимости, не по View.visibility. */
    var isShown: Boolean = false
        private set

    /**
     * Тикер прогресса полосы. До волны 41 позицию двигал только [MusicActivity] своим
     * таймером (500 мс), поэтому в чате и списке диалогов ползунок замирал на первом
     * кадре. Держим тикер в САМОМ компоненте: он один на все три поверхности и не
     * требует, чтобы каждая Activity завела свой. Пока полоса скрыта — не тикает.
     */
    private val progressTicker = object : Runnable {
        override fun run() {
            if (root.visibility != View.VISIBLE) return
            val duration = MarsMusicPlayer.duration
            if (duration > 0 && !progressSeek.isPressed) {
                val percent = MiniPlayerPresenter.percentOfMs(MarsMusicPlayer.currentPosition, duration)
                if (progressSeek.progress != percent) progressSeek.progress = percent
            }
            root.postDelayed(this, TICK_MS)
        }
    }

    init {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        // Обложка 40dp со скруглением: главный визуальный якорь полосы. Пока картинка
        // не загружена (или её нет у трека), на её месте — та же иконка ноты, что была
        // раньше: полоса не «прыгает» при появлении кадра обложки.
        val coverWrap = FrameLayout(context).apply {
            clipToOutline = true
            background = MarsTheme.card(context, MarsTheme.SURFACE_SUBTLE, radiusDp = MarsTheme.RADIUS_CHIP_DP, strokeColor = MarsTheme.BORDER_SUBTLE)
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
        }
        coverPlaceholder = ImageView(context).apply {
            setImageDrawable(ContextCompat.getDrawable(context, R.drawable.ic_music))
            imageTintList = ColorStateList.valueOf(MarsTheme.ACCENT)
            scaleType = ImageView.ScaleType.CENTER
        }
        coverWrap.addView(coverPlaceholder, FrameLayout.LayoutParams(-1, -1))
        cover = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            visibility = View.GONE
        }
        coverWrap.addView(cover, FrameLayout.LayoutParams(-1, -1))
        row.addView(coverWrap, LinearLayout.LayoutParams(dp(context, 40), dp(context, 40)).apply { marginEnd = dp(context, 8) })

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

        // Порядок транспорта: пред, play, след — и ТОЛЬКО ПОСЛЕ «следующий» сердечко.
        // Раньше лайк стоял между play и next и читался как часть перехода (жалоба волны 40).
        val next = MarsTheme.circleIconButton(
            context, R.drawable.ic_skip_next, "Следующий трек",
            bg = MarsTheme.SURFACE_SUBTLE, iconTint = MarsTheme.TEXT_MUTED, sizeDp = 32,
        ).apply { setOnClickListener { onNext() } }
        row.addView(next, LinearLayout.LayoutParams(dp(context, 32), dp(context, 32)).apply { marginStart = dp(context, 6) })

        // Сердечко: лайк прямо из полосы. Та же иконка и тот же общий кэш избранного
        // (MusicSession), что у раскрытого плеера и списка треков.
        heartBtn = MarsTheme.circleIconButton(
            context, R.drawable.ic_favorite_border, MusicA11yPolicy.heartAction(false),
            bg = Color.TRANSPARENT, iconTint = MarsTheme.TEXT_MUTED, sizeDp = 32, strokeColor = 0,
        ).apply {
            setOnClickListener {
                currentTrack?.let { track -> onToggleFavorite(track) }
            }
        }
        row.addView(heartBtn, LinearLayout.LayoutParams(dp(context, 32), dp(context, 32)).apply { marginStart = dp(context, 6) })

        root.addView(row, LinearLayout.LayoutParams(-1, -2))

        // Вторая строка: «Слушать здесь» (только при чужой сессии) + ПОЛЗУНОК ТРЕКА.
        // Громкость в мини-полосе убрана сознательно: она занимала единственное место
        // прогресса, а менять громкость каждый раз при взгляде на полосу никто не хочет.
        // Громкость остаётся в раскрытом плеере, где для неё есть отдельная строка.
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

        // Ползунок трека: позиция 0..100. Тот же SeekBar, что был у громкости, но теперь
        // показывает прогресс и перематывает. При неизвестной длительности неактивен —
        // «перематывать некуда» честнее, чем ручка, которая ничего не делает.
        progressSeek = SeekBar(context).apply {
            max = 100
            progress = 0
            contentDescription = "Позиция трека"
            progressTintList = ColorStateList.valueOf(MarsTheme.ACCENT)
            thumbTintList = ColorStateList.valueOf(MarsTheme.ACCENT)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, value: Int, fromUser: Boolean) {
                    // Программное обновление из сессии не командует никому: иначе слайдер
                    // и плеер зациклят друг друга на каждом кадре прогресса.
                    if (fromUser) onSeek(value)
                }
                override fun onStartTrackingTouch(bar: SeekBar?) = Unit
                override fun onStopTrackingTouch(bar: SeekBar?) = Unit
            })
        }
        lower.addView(progressSeek, LinearLayout.LayoutParams(0, dp(context, 26), 1f).apply { marginStart = dp(context, 10) })
        root.addView(lower, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(context, 2) })

        // Тикер прогресса живёт, пока полоса прикреплена к окну: в detached состоянии
        // postDelayed держал бы View в памяти после закрытия экрана.
        root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) { v.post(progressTicker) }
            override fun onViewDetachedFromWindow(v: View) { v.removeCallbacks(progressTicker) }
        })
    }

    private companion object {
        /** Период обновления ползунка прогресса: тот же, что у тикера экрана музыки. */
        const val TICK_MS = 500L
    }

    /**
     * Применяет посчитанное состояние [MiniPlayerPresenter.resolveFor]. Полоса только
     * раскладывает то, что решила чистая логика, — никаких собственных правил видимости.
     */
    fun render(state: MiniPlayerUiState, isPlaying: Boolean) {
        isShown = state.visible
        currentTrack = state.trackId?.let { id ->
            // Трек для лайка: сначала локальный текущий, иначе трек remote-сессии —
            // ровно тот, что показывает state.titleText.
            MarsMusicPlayer.currentTrack?.takeIf { it.id == id } ?: MusicSession.currentView().track?.takeIf { it.id == id }
        }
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
        // Ползунок трека: программная установка во время перетаскивания не должна
        // вырывать ручку из-под пальца. Неизвестная длительность — ползунок неактивен.
        progressSeek.isEnabled = state.seekable
        if (!progressSeek.isPressed && progressSeek.progress != state.positionPercent) {
            progressSeek.progress = state.positionPercent
        }
        // Обложка: грузим только при РЕАЛЬНОЙ смене URL (иначе каждый кадр прогресса
        // дёргал бы загрузчик). Нет обложки — видна иконка-заглушка.
        val url = state.artworkUrl
        if (cover.tag != url) {
            cover.tag = url
            if (url == null) {
                cover.visibility = View.GONE
                cover.setImageDrawable(null)
            } else {
                cover.visibility = View.VISIBLE
                ImageLoader.load(url, cover)
            }
        }
        coverPlaceholder.visibility = if (state.artworkUrl == null) View.VISIBLE else View.GONE
        // Сердечко: состояние из общего кэша избранного, подпись — общая политика.
        heartBtn.setImageResource(if (state.isFavorite) R.drawable.ic_favorite else R.drawable.ic_favorite_border)
        heartBtn.imageTintList = ColorStateList.valueOf(if (state.isFavorite) MarsTheme.ACCENT else MarsTheme.TEXT_MUTED)
        heartBtn.contentDescription = MusicA11yPolicy.heartAction(state.isFavorite)
        heartBtn.visibility = if (state.trackId == null) View.GONE else View.VISIBLE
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
    localPositionMs: Int = MarsMusicPlayer.currentPosition,
    localDurationMs: Int = MarsMusicPlayer.duration,
) {
    val state = MiniPlayerPresenter.resolveFor(
        view = view,
        localTrack = localTrack,
        localIsPlaying = localIsPlaying,
        localVolumePercent = MiniPlayerPresenter.percentOf(localVolume.toDouble()),
        localPositionMs = localPositionMs,
        localDurationMs = localDurationMs,
    )
    render(state, localIsPlaying)
}
