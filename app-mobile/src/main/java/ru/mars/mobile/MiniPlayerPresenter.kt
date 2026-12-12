package ru.mars.mobile

import ru.mars.network.model.MusicTrack

/**
 * Pure motion parameters for the mini-player reveal/hide: a calm fade+slide
 * (alpha + translationY only — no scale, no bounce, no overshoot). The (thin) view
 * layer maps these numbers onto its animator; when [instant] is true it must apply
 * the final state directly and never start an animator at all.
 */
data class MiniPlayerMotion(
    /** Animator duration in ms; 0 when [instant]. */
    val durationMs: Int,
    val alphaFrom: Float,
    val alphaTo: Float,
    /** Vertical offset in dp (the view layer converts to px); the reveal settles at 0. */
    val translationFromDp: Float,
    val translationToDp: Float,
    /** True when motion is suppressed: from == to == the final state. */
    val instant: Boolean,
)

/** Presentation data for the ChatActivity mini-player strip, consumed by the (thin) Android layer. */
data class MiniPlayerUiState(
    /** False when there is no current track — the whole strip must be hidden. */
    val visible: Boolean,
    /** Header line: «title · artist» with graceful fallbacks for blank parts. */
    val titleText: String,
    /** True → show the pause icon (tap pauses); false → show the play icon. */
    val showPauseIcon: Boolean,
    /**
     * ACTION announced by the play button (playing → «Пауза», paused → «Воспроизвести»),
     * resolved by [MusicA11yPolicy] — the strip speaks with the same voice as the
     * music screen's main Play/Pause button (MUS-M1 parity).
     */
    val statusLabel: String,
    /**
     * Вторая строка полосы при ЧУЖОМ воспроизведении: «Играет на X»/«Пауза на X»
     * из [RemoteSessionPolicy.remoteChipLabel]. Пусто — полоса показывает локальный плеер.
     */
    val remoteLabel: String = "",
    /** Показывать ли кнопку «Слушать здесь» ([RemoteSessionView.canTransferHere]). */
    val showListenHere: Boolean = false,
    /** Громкость полосы 0..100 для слайдера (локальная или активного устройства). */
    val volumePercent: Int = 100,
    /**
     * Полоса управляет ЧУЖИМ устройством: play/pause и переходы идут пультом
     * ([MusicSession.sendRemoteCommand]), а слайдер меняет чужую громкость.
     */
    val isRemote: Boolean = false,
    /**
     * URL обложки текущего трека (null/пусто — обложки нет, полоса рисует иконку).
     * Один расчёт на все поверхности: и мини-плеер чата, и полоса списка диалогов.
     */
    val artworkUrl: String? = null,
    /** Лайкнут ли текущий трек — рисует сердечко в полосе. */
    val isFavorite: Boolean = false,
    /** Id трека полосы (null — показывать некого); по нему идёт лайк. */
    val trackId: String? = null,
    /**
     * Позиция воспроизведения 0..100 для полосы прогресса мини-плеера.
     * 0 при неизвестной длительности — ползунок стоит в начале, но не врёт числом.
     */
    val positionPercent: Int = 0,
    /**
     * Известна ли длительность трека: false — ползунок прогресса неактивен
     * (перематывать некуда), но остаётся видимым, чтобы полоса не «прыгала».
     */
    val seekable: Boolean = false,
    /**
     * Длительность трека полосы в миллисекундах (0 — неизвестна). Нужна хосту перемотки:
     * процент от ползунка переводится в позицию именно по ней, без второго обращения
     * к сессии и без расхождения с тем, что показывает полоса.
     */
    val durationMs: Int = 0,
) {
    companion object {
        /** State of the hidden strip (no current track). */
        val HIDDEN = MiniPlayerUiState(
            visible = false,
            titleText = "",
            showPauseIcon = false,
            statusLabel = MusicA11yPolicy.ACTION_PLAY,
        )
    }
}

/** Direction of the mini-player strip motion for an incoming state. */
enum class MiniPlayerAction { NONE, REVEAL, HIDE }

/**
 * Pure presentation logic for the ChatActivity mini-player: header formatting and
 * play/pause status. No Android imports — JVM unit-testable; [ChatActivity] only maps
 * the state onto views and forwards taps to [MarsMusicPlayer] (togglePlay/previous/next).
 */
object MiniPlayerPresenter {
    /** Separator between title and artist in the single-line header. */
    const val SEPARATOR = " · "
    /** Fallback header when both title and artist are blank. */
    const val UNKNOWN_TITLE = "Неизвестный трек"

    /** Slide distance of the reveal/hide fade+slide: small, so the strip never «jumps». */
    const val REVEAL_SLIDE_DP = 6f

    /** Hard cap for the strip motion — never heavier than base motion (200 ms). */
    const val MAX_REVEAL_MS = MarsMotion.baseMs

    /** CARD_EXPAND duration, capped at [MAX_REVEAL_MS]; 0 under reduced motion. */
    private fun revealDurationMs(reducedMotion: Boolean): Int =
        MotionPolicy.durationFor(MotionCue.CARD_EXPAND, reducedMotion).coerceIn(0, MAX_REVEAL_MS)

    /**
     * Motion to run for an incoming state, given the strip's INTENDED visibility.
     *
     * The view layer must pass the *intended* flag, never `View.visibility`: during a
     * hide the view is still VISIBLE until the end action lands GONE, so a track
     * arriving inside that window (track→null→track faster than the motion) would be
     * ignored and the hide would finish on a live track. Comparing intent makes the
     * reveal cancel the in-flight hide instead.
     */
    fun motionAction(intendedVisible: Boolean, nextVisible: Boolean): MiniPlayerAction = when {
        nextVisible && !intendedVisible -> MiniPlayerAction.REVEAL
        !nextVisible && intendedVisible -> MiniPlayerAction.HIDE
        else -> MiniPlayerAction.NONE
    }

    /**
     * Motion for the strip appearing: fade+slide in (alpha 0→1, translationY 6dp→0) over
     * [revealDurationMs]. Under reduced motion the result is [MiniPlayerMotion.instant]:
     * from == to == the final (fully visible) state, duration 0 — no animator at all.
     */
    fun showMotion(reducedMotion: Boolean): MiniPlayerMotion {
        val duration = revealDurationMs(reducedMotion)
        return if (duration <= 0) {
            MiniPlayerMotion(0, 1f, 1f, 0f, 0f, instant = true)
        } else {
            MiniPlayerMotion(duration, 0f, 1f, REVEAL_SLIDE_DP, 0f, instant = false)
        }
    }

    /**
     * Motion for the strip disappearing: the mirror of [showMotion] (alpha 1→0,
     * translationY 0→6dp). Under reduced motion: instantly the final hidden state.
     */
    fun hideMotion(reducedMotion: Boolean): MiniPlayerMotion {
        val duration = revealDurationMs(reducedMotion)
        return if (duration <= 0) {
            MiniPlayerMotion(0, 0f, 0f, REVEAL_SLIDE_DP, REVEAL_SLIDE_DP, instant = true)
        } else {
            MiniPlayerMotion(duration, 1f, 0f, 0f, REVEAL_SLIDE_DP, instant = false)
        }
    }

    /**
     * Resolves the strip state for the current player snapshot. A null [track] hides the
     * strip; otherwise the header joins the non-blank, trimmed title/artist parts with
     * [SEPARATOR] (single part when the other is blank, [UNKNOWN_TITLE] when both are).
     */
    fun resolve(
        track: MusicTrack?,
        isPlaying: Boolean,
        positionMs: Int = 0,
        durationMs: Int = 0,
    ): MiniPlayerUiState {
        if (track == null) return MiniPlayerUiState.HIDDEN
        return MiniPlayerUiState(
            visible = true,
            titleText = formatTitle(track.title, track.artist),
            showPauseIcon = isPlaying,
            statusLabel = MusicA11yPolicy.playPauseAction(isPlaying),
            artworkUrl = artworkOf(track),
            isFavorite = MusicSession.isFavorite(track.id),
            trackId = track.id,
            positionPercent = percentOfMs(positionMs, durationMs),
            seekable = durationMs > 0,
            durationMs = durationMs.coerceAtLeast(0),
        )
    }

    /** Позиция 0..100 для ползунка прогресса; неизвестная длительность даёт 0. */
    fun percentOfMs(positionMs: Int, durationMs: Int): Int {
        if (durationMs <= 0) return 0
        return ((positionMs.coerceAtLeast(0).toDouble() / durationMs) * 100)
            .toInt().coerceIn(0, 100)
    }

    /** Длительность трека в секундах → миллисекунды для [percentOfMs]. */
    fun durationMsOf(seconds: Double): Int = (seconds.coerceAtLeast(0.0) * 1000).toInt()

    /** URL обложки трека; null/пробелы — обложки нет (та же норма, что у раскрытого плеера). */
    fun artworkOf(track: MusicTrack?): String? =
        track?.thumbnail?.trim()?.takeIf { it.isNotEmpty() }

    /**
     * Полоса чата с учётом remote-сессии (wave31): раньше она жила только по локальному
     * [MarsMusicPlayer.currentTrack], поэтому музыка с ноутбука в телефоне не показывалась
     * вообще — ни строки, ни пульта.
     *
     * Приоритет:
     * 1. Локально играет — обычный вид (трек/артист + play/pause, слайдер = локальная громкость).
     * 2. Локально тихо, а трек держит ДРУГОЕ устройство — вид пульта: «Играет на X»/«Пауза на X»,
     *    трек ноутбука, play/pause шлёт remote-команду, «Слушать здесь» при [RemoteSessionView.canTransferHere],
     *    слайдер = громкость активного устройства.
     * 3. Иначе — локальный трек (в том числе на паузе) либо скрытая полоса.
     */
    fun resolveFor(
        view: RemoteSessionView,
        localTrack: MusicTrack?,
        localIsPlaying: Boolean,
        localVolumePercent: Int = 100,
        localPositionMs: Int = 0,
        localDurationMs: Int = 0,
    ): MiniPlayerUiState {
        if (localIsPlaying && localTrack != null) {
            return resolve(localTrack, isPlaying = true, positionMs = localPositionMs, durationMs = localDurationMs)
                .copy(volumePercent = localVolumePercent.coerceIn(0, 100))
        }
        val remoteControls = view.hasRemotePlayback && !view.isOwnDeviceActive
        if (remoteControls) {
            val remoteTrack = view.track
            val remoteDurationMs = durationMsOf(view.durationSeconds)
            return MiniPlayerUiState(
                visible = true,
                titleText = remoteTrack?.let { formatTitle(it.title, it.artist) } ?: UNKNOWN_TITLE,
                showPauseIcon = view.isPlaying,
                statusLabel = MusicA11yPolicy.playPauseAction(view.isPlaying),
                remoteLabel = RemoteSessionPolicy.remoteChipLabel(view),
                showListenHere = view.canTransferHere,
                volumePercent = percentOf(view.volume),
                isRemote = true,
                artworkUrl = artworkOf(remoteTrack),
                isFavorite = MusicSession.isFavorite(remoteTrack?.id),
                trackId = remoteTrack?.id,
                positionPercent = percentOfMs(durationMsOf(view.positionSeconds), remoteDurationMs),
                seekable = remoteDurationMs > 0,
                durationMs = remoteDurationMs.coerceAtLeast(0),
            )
        }
        if (localTrack == null) return MiniPlayerUiState.HIDDEN
        return resolve(localTrack, localIsPlaying, positionMs = localPositionMs, durationMs = localDurationMs)
            .copy(volumePercent = localVolumePercent.coerceIn(0, 100))
    }

    /** Громкость 0..1 → 0..100 для слайдера (клампится, а не падает на чужих значениях). */
    fun percentOf(volume: Double): Int = (volume.coerceIn(0.0, 1.0) * 100).toInt().coerceIn(0, 100)

    /** Значение слайдера 0..100 → громкость 0..1 для [MusicSession.setVolume]. */
    fun volumeOf(percent: Int): Float = percent.coerceIn(0, 100) / 100f

    /** «title · artist» with blank parts dropped; never returns an empty string. */
    fun formatTitle(title: String?, artist: String?): String {
        val parts = listOfNotNull(title, artist)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        return when (parts.size) {
            0 -> UNKNOWN_TITLE
            else -> parts.joinToString(SEPARATOR)
        }
    }
}
