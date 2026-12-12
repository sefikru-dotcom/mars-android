package ru.mars.mobile

import ru.mars.network.model.MusicTrack

/**
 * Чистая политика карточки «Музыка» на главной (JVM-тестируемая, без Android).
 *
 * Вся логика видимости и состояния вынесена сюда, чтобы UI в
 * [HomeStatusBlocks.buildMusicBlock] был тонким: он раскладывает решение
 * [resolve], не принимая собственных решений.
 *
 * Что решает политика:
 * - [hasTransport] — показывать ли кнопки prev/play/next (нужен локальный трек);
 * - [hasVolumeControl] — показывать ли слайдер громкости (локальный плеер активен:
 *   либо своё устройство владеет сессией, либо remote-сессии нет вообще);
 * - [title]/[subtitle] — тексты карточки, включая remote-подпись «Играет на X»;
 * - [hasArtwork] — есть ли обложка для [ImageLoader.load] (иначе — заглушка);
 * - [playPauseIcon]/[playPauseDescription] — иконка и a11y-подпись кнопки play/pause.
 */
object MusicHomeBlockPolicy {

    /** Снимок состояния, по которому строится карточка. */
    data class Input(
        val track: MusicTrack?,
        val isPlaying: Boolean,
        val remoteSession: RemoteSessionView = RemoteSessionView(),
        /** Длительность текущего трека в миллисекундах (0 — неизвестна). */
        val durationMs: Int = 0,
        /** Позиция воспроизведения в миллисекундах. */
        val positionMs: Int = 0,
        /** Лайкнут ли трек: по общему кэшу избранного ([MusicSession]). */
        val isFavorite: Boolean = false,
    )

    /** Решение для рендера карточки. */
    data class State(
        val title: String,
        val subtitle: String,
        val hasArtwork: Boolean,
        val hasTransport: Boolean,
        val isPlaying: Boolean,
        /** Показывать ли ползунок трека: только при известной длительности. */
        val hasProgress: Boolean,
        /** Позиция 0..100 для ползунка трека. */
        val positionPercent: Int,
        /** Лайкнут ли трек — рисует сердечко рядом с транспортом. */
        val isFavorite: Boolean,
    )

    /** Локально ли сейчас управляется плеер (своё устройство или нет remote-сессии). */
    fun isLocalPlayback(remoteSession: RemoteSessionView): Boolean =
        remoteSession.isOwnDeviceActive || !remoteSession.hasRemotePlayback

    /** Есть ли локальный трек, которым можно управлять транспортом. */
    fun hasTransport(track: MusicTrack?): Boolean = track != null

    /** Показывать ли слайдер прогресса: нужен трек и известная длительность. */
    fun hasProgress(track: MusicTrack?, durationMs: Int): Boolean =
        track != null && durationMs > 0

    /** Позиция 0..100 для ползунка прогресса карточки. */
    fun positionPercent(positionMs: Int, durationMs: Int): Int =
        MiniPlayerPresenter.percentOfMs(positionMs, durationMs)

    /** Есть ли у трека обложка для [ImageLoader.load]. */
    fun hasArtwork(track: MusicTrack?): Boolean =
        track?.thumbnail?.takeIf { it.isNotBlank() } != null

    /** Заголовок карточки: название трека либо явная «пустая» подпись. */
    fun title(track: MusicTrack?): String =
        track?.title?.takeIf { it.isNotBlank() } ?: "Ничего не играет"

    /**
     * Подпись под заголовком: артист трека; если локально тихо, но трек играет на
     * другом устройстве — remote-подпись «Играет на X»; иначе — подсказка.
     */
    fun subtitle(track: MusicTrack?, remoteSession: RemoteSessionView): String {
        val artist = track?.artist?.takeIf { it.isNotBlank() }
        if (artist != null) return artist
        val remote = RemoteSessionPolicy.remoteChipLabel(remoteSession).ifBlank { null }
        return remote ?: "Откройте раздел, чтобы выбрать"
    }

    /** Иконка кнопки play/pause по состоянию воспроизведения. */
    fun playPauseIconRes(isPlaying: Boolean): Int =
        if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play

    /** A11y-подпись кнопки play/pause. */
    fun playPauseDescription(isPlaying: Boolean): String =
        MusicA11yPolicy.playPauseAction(isPlaying)

    /** Громкость слайдера 0..100 (переиспользует [MusicVolumePolicy]). */
    fun volumePercent(remoteSession: RemoteSessionView, localVolume: Float): Int =
        MusicVolumePolicy.sliderValue(remoteSession, localVolume)

    /** Полное решение для рендера карточки. */
    fun resolve(input: Input): State = State(
        title = title(input.track),
        subtitle = subtitle(input.track, input.remoteSession),
        hasArtwork = hasArtwork(input.track),
        hasTransport = hasTransport(input.track),
        isPlaying = input.isPlaying,
        hasProgress = hasProgress(input.track, input.durationMs),
        positionPercent = positionPercent(input.positionMs, input.durationMs),
        isFavorite = input.isFavorite,
    )
}
