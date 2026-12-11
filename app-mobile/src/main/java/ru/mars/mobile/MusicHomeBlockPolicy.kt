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
        val localVolume: Float = 1f,
    )

    /** Решение для рендера карточки. */
    data class State(
        val title: String,
        val subtitle: String,
        val hasArtwork: Boolean,
        val hasTransport: Boolean,
        val isPlaying: Boolean,
        val hasVolumeControl: Boolean,
        val volumePercent: Int,
    )

    /** Локально ли сейчас управляется плеер (своё устройство или нет remote-сессии). */
    fun isLocalPlayback(remoteSession: RemoteSessionView): Boolean =
        remoteSession.isOwnDeviceActive || !remoteSession.hasRemotePlayback

    /** Есть ли локальный трек, которым можно управлять транспортом. */
    fun hasTransport(track: MusicTrack?): Boolean = track != null

    /** Показывать ли слайдер громкости: только при локальном управлении. */
    fun hasVolumeControl(remoteSession: RemoteSessionView, track: MusicTrack?): Boolean =
        track != null && isLocalPlayback(remoteSession)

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
        hasVolumeControl = hasVolumeControl(input.remoteSession, input.track),
        volumePercent = volumePercent(input.remoteSession, input.localVolume),
    )
}
