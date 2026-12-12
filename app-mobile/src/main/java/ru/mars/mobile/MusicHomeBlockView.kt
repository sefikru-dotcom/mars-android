package ru.mars.mobile

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import androidx.core.content.ContextCompat
import ru.mars.mobile.HomeStatusBlocks.cardShell
import ru.mars.network.model.MusicTrack

/**
 * Рендер карточки «Музыка» на главной: обложка трека, название, артист, транспорт
 * (prev / play-pause / next), слайдер громкости и тап по карточке → экран «Музыка».
 *
 * Весь ВЫБОР (что показывать, какие тексты, какая иконка) принимает чистая
 * [MusicHomeBlockPolicy] — здесь только раскладка. Поэтому VISIBILITY-кнопок
 * покрыта JVM-тестами политики, а не UI-тестами.
 *
 * Геометрия: обложка 56dp со скруглением RADIUS_CHIP_DP, транспорт 40dp-кнопками
 * (зона нажатия расширена до 48dp через [MarsTheme.expandTouchTarget] внутри
 * [MarsTheme.circleIconButton]), слайдер в отдельной строке под транспортом.
 */
object MusicHomeBlockView {

    private const val ART_SIZE_DP = 56
    private const val TRANSPORT_SIZE_DP = 40

    /**
     * @param track локальный трек плеера (null — ничего не играет локально)
     * @param isPlaying играет ли локальный плеер
     * @param remoteSession снимок remote-сессии (для подписи «Играет на X»)
     * @param durationMs длительность трека в миллисекундах (0 — неизвестна)
     * @param positionMs позиция воспроизведения в миллисекундах
     * @param isFavorite лайкнут ли трек (общий кэш избранного)
     */
    fun Activity.buildMusicCard(
        track: MusicTrack?,
        isPlaying: Boolean,
        remoteSession: RemoteSessionView,
        durationMs: Int = MarsMusicPlayer.duration,
        positionMs: Int = MarsMusicPlayer.currentPosition,
        isFavorite: Boolean = MusicSession.isFavorite(track?.id),
    ): View {
        val state = MusicHomeBlockPolicy.resolve(
            MusicHomeBlockPolicy.Input(
                track = track,
                isPlaying = isPlaying,
                remoteSession = remoteSession,
                durationMs = durationMs,
                positionMs = positionMs,
                isFavorite = isFavorite,
            )
        )
        val card = cardShellLocal()
        card.isClickable = true
        card.isFocusable = true
        card.contentDescription = "${state.title}. ${state.subtitle}. Открыть плеер"
        // Тап по карточке — вход в полноценный экран плеера (волна 38: раньше
        // тапа не было вообще, отсюда жалоба «почему не открывается плеер»).
        card.setOnClickListener {
            startActivity(AppNavIntents.sectionIntent(this, AppDestination.MUSIC))
        }

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        // Обложка трека через ImageLoader либо акцентная заглушка с нотой.
        val art = FrameLayout(this)
        art.background = GradientDrawable().apply {
            setColor(MarsTheme.ACCENT_BG)
            cornerRadius = dp(MarsTheme.RADIUS_CHIP_DP).toFloat()
        }
        val artImage = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        art.addView(artImage, FrameLayout.LayoutParams(-1, -1))
        if (state.hasArtwork) {
            ImageLoader.load(track!!.thumbnail!!, artImage)
        } else {
            artImage.setImageDrawable(ContextCompat.getDrawable(this, R.drawable.ic_nav_music))
            artImage.imageTintList = ColorStateList.valueOf(MarsTheme.ACCENT)
            artImage.scaleType = ImageView.ScaleType.CENTER_INSIDE
            artImage.setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        row.addView(art, LinearLayout.LayoutParams(dp(ART_SIZE_DP), dp(ART_SIZE_DP)))

        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(label(state.title, MarsTheme.TEXT_BODY_SP, MarsTheme.TEXT_STRONG, bold = true),
            LinearLayout.LayoutParams(-1, -2))
        texts.addView(label(state.subtitle, MarsTheme.TEXT_LABEL_SP, MarsTheme.TEXT_MUTED),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2) })
        row.addView(texts, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(MarsTheme.SPACE_MD_DP) })

        if (state.hasTransport) {
            row.addView(transportButton(R.drawable.ic_skip_prev, "Предыдущий трек") { MarsMusicPlayer.previous() },
                LinearLayout.LayoutParams(dp(TRANSPORT_SIZE_DP), dp(TRANSPORT_SIZE_DP)))
            row.addView(
                transportButton(
                    MusicHomeBlockPolicy.playPauseIconRes(state.isPlaying),
                    MusicHomeBlockPolicy.playPauseDescription(state.isPlaying),
                    accent = true,
                ) { MarsMusicPlayer.togglePlay() },
                LinearLayout.LayoutParams(dp(TRANSPORT_SIZE_DP), dp(TRANSPORT_SIZE_DP))
                    .apply { marginStart = dp(MarsTheme.SPACE_XS_DP) }
            )
            row.addView(transportButton(R.drawable.ic_skip_next, "Следующий трек") { MarsMusicPlayer.next() },
                LinearLayout.LayoutParams(dp(TRANSPORT_SIZE_DP), dp(TRANSPORT_SIZE_DP))
                    .apply { marginStart = dp(MarsTheme.SPACE_XS_DP) })
            // Сердечко — ПОСЛЕ «следующий», тот же порядок и тот же общий кэш избранного,
            // что в мини-полосе и раскрытом плеере (волна 41: одна норма на все поверхности).
            // Иконку обновляем точечно по результату лайка: renderBlocks() защищён
            // отпечатком блоков и от смены избранного не перерисуется.
            var heart: ImageButton? = null
            heart = MarsTheme.circleIconButton(
                this,
                if (state.isFavorite) R.drawable.ic_favorite else R.drawable.ic_favorite_border,
                MusicA11yPolicy.heartAction(state.isFavorite),
                bg = Color.TRANSPARENT,
                iconTint = if (state.isFavorite) MarsTheme.ACCENT else MarsTheme.TEXT_MUTED,
                sizeDp = TRANSPORT_SIZE_DP,
                strokeColor = 0,
            ).apply {
                setOnClickListener {
                    val target = track ?: return@setOnClickListener
                    MusicSession.toggleFavorite(target) { nowFavorite ->
                        val liked = nowFavorite ?: MusicSession.isFavorite(target.id)
                        val button = heart ?: return@toggleFavorite
                        button.setImageResource(
                            if (liked) R.drawable.ic_favorite else R.drawable.ic_favorite_border,
                        )
                        button.imageTintList = ColorStateList.valueOf(
                            if (liked) MarsTheme.ACCENT else MarsTheme.TEXT_MUTED,
                        )
                        button.contentDescription = MusicA11yPolicy.heartAction(liked)
                    }
                }
            }
            row.addView(heart,
                LinearLayout.LayoutParams(dp(TRANSPORT_SIZE_DP), dp(TRANSPORT_SIZE_DP))
                    .apply { marginStart = dp(MarsTheme.SPACE_XS_DP) }
            )
        }
        card.addView(row)

        // Ползунок трека вместо шкалы громкости: громкость живёт в раскрытом плеере,
        // а здесь единственное место прогресса (жалоба волны 40).
        if (state.hasProgress) {
            card.addView(progressRow(state.positionPercent),
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(MarsTheme.SPACE_SM_DP) })
        }
        return card
    }

    /** Кнопка транспорта 40dp; зона нажатия доводится до 48dp внутри circleIconButton. */
    private fun Activity.transportButton(
        iconRes: Int,
        description: String,
        accent: Boolean = false,
        onClick: () -> Unit,
    ) = MarsTheme.circleIconButton(
        this,
        iconRes,
        description,
        bg = if (accent) MarsTheme.NAV_ACTIVE_BG else MarsTheme.SURFACE_SUBTLE,
        iconTint = if (accent) MarsTheme.ACCENT else MarsTheme.TEXT,
        sizeDp = TRANSPORT_SIZE_DP,
        strokeColor = if (accent) MarsTheme.ACCENT_BORDER else MarsTheme.BORDER_SUBTLE,
    ).apply { setOnClickListener { onClick() } }

    /** Строка ползунка трека: позиция 0..100, перемотка локального плеера. */
    private fun Activity.progressRow(positionPercent: Int): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val seek = SeekBar(this).apply {
            max = 100
            progress = positionPercent
            contentDescription = "Позиция трека"
            progressTintList = ColorStateList.valueOf(MarsTheme.ACCENT)
            thumbTintList = ColorStateList.valueOf(MarsTheme.ACCENT)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, value: Int, fromUser: Boolean) {
                    // Программные обновления не командуют плееру — только жест пользователя.
                    if (!fromUser) return
                    val duration = MarsMusicPlayer.duration
                    if (duration <= 0) return
                    MarsMusicPlayer.seekTo((duration * (value.coerceIn(0, 100) / 100.0)).toInt())
                }
                override fun onStartTrackingTouch(bar: SeekBar?) = Unit
                override fun onStopTrackingTouch(bar: SeekBar?) = Unit
            })
        }
        row.addView(seek, LinearLayout.LayoutParams(0, dp(26), 1f))
        return row
    }

    private fun Activity.dp(v: Int) = MarsTheme.dp(this, v)

    private fun Activity.label(
        text: String,
        sizeSp: Float,
        color: Int,
        bold: Boolean = false,
    ) = android.widget.TextView(this).apply {
        this.text = text
        textSize = sizeSp
        setTextColor(color)
        if (bold) typeface = android.graphics.Typeface.DEFAULT_BOLD
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.END
    }

    /** Оболочка карточки — та же, что у остальных блоков главной. */
    private fun Activity.cardShellLocal(): LinearLayout = cardShell()
}
