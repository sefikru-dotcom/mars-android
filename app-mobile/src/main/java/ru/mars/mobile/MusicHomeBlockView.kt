package ru.mars.mobile

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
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
     * @param remoteSession снимок remote-сессии (для подписи и режима громкости)
     * @param localVolume локальная громкость 0..1 для слайдера
     */
    fun Activity.buildMusicCard(
        track: MusicTrack?,
        isPlaying: Boolean,
        remoteSession: RemoteSessionView,
        localVolume: Float,
    ): View {
        val state = MusicHomeBlockPolicy.resolve(
            MusicHomeBlockPolicy.Input(
                track = track,
                isPlaying = isPlaying,
                remoteSession = remoteSession,
                localVolume = localVolume,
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
        }
        card.addView(row)

        if (state.hasVolumeControl) {
            card.addView(volumeRow(state.volumePercent),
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

    /** Строка слайдера громкости: иконка + SeekBar 0..100. */
    private fun Activity.volumeRow(volumePercent: Int): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        row.addView(ImageView(this).apply {
            setImageDrawable(ContextCompat.getDrawable(this@volumeRow, R.drawable.ic_volume))
            imageTintList = ColorStateList.valueOf(MarsTheme.TEXT_MUTED)
        }, LinearLayout.LayoutParams(dp(16), dp(16)))
        val seek = SeekBar(this).apply {
            max = 100
            progress = volumePercent
            contentDescription = "Громкость"
            progressTintList = ColorStateList.valueOf(MarsTheme.ACCENT)
            thumbTintList = ColorStateList.valueOf(MarsTheme.ACCENT)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, value: Int, fromUser: Boolean) {
                    // Программные обновления не командуют плееру — только жест пользователя.
                    if (fromUser) MusicSession.setVolume(MusicVolumePolicy.toFraction(value), onLocal = true)
                }
                override fun onStartTrackingTouch(bar: SeekBar?) = Unit
                override fun onStopTrackingTouch(bar: SeekBar?) = Unit
            })
        }
        row.addView(seek, LinearLayout.LayoutParams(0, dp(26), 1f).apply { marginStart = dp(MarsTheme.SPACE_SM_DP) })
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
