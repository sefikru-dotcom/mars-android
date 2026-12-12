package ru.mars.mobile

import ru.mars.network.model.MusicPlayerState
import ru.mars.network.model.MusicTrack
import ru.mars.network.model.PlaybackStatus

/**
 * Данные remote-сессии Mars Connect в форме, удобной для ЛЮБОГО экрана (хаб, чат, музыка).
 *
 * Чистая модель без Android-импортов: её строит [RemoteSessionPolicy], а UI только рисует.
 * Именно поэтому чип «Играет на …» и мини-плеер в чате/хабе показывают одно и то же
 * состояние — расчёт один, поверхностей много.
 */
data class RemoteSessionView(
    /** Id устройства, которое сейчас владеет воспроизведением (null — сессии нет). */
    val activeDeviceId: String? = null,
    /** Человеческое имя активного устройства для подписи. */
    val activeDeviceName: String = "",
    /** Активное устройство — телефон, на котором крутится это приложение. */
    val isOwnDeviceActive: Boolean = false,
    /** Трек, который реально звучит на активном устройстве. */
    val track: MusicTrack? = null,
    /** Играет ли активное устройство прямо сейчас (а не стоит на паузе). */
    val isPlaying: Boolean = false,
    /** Громкость активного устройства 0..1. */
    val volume: Double = 0.8,
    /** Позиция активного устройства в секундах (для «где-то на 2:31»). */
    val positionSeconds: Double = 0.0,
    /**
     * Можно ли позвать воспроизведение сюда кнопкой «Слушать здесь»: сессию держит
     * ДРУГОЕ устройство, трек есть, а локально ничего не играет.
     */
    val canTransferHere: Boolean = false,
    /** Нужно ли рисовать сам мини-плеер remote-сценария (есть что показать). */
    val hasRemotePlayback: Boolean = false,
    /**
     * Длительность трека активного устройства в секундах (для ползунка прогресса
     * мини-плеера). 0 — длительность неизвестна, ползунок показывает пустой трек.
     */
    val durationSeconds: Double = 0.0,
)

/**
 * Чистая политика remote-сессии (JVM-тестируемая, без Android).
 *
 * Зачем отдельный слой: до wave31 чип «Играет на …» жил ВНУТРИ экрана «Музыка» и
 * строился по живой подписке Activity. Как только поверхностей стало три (хаб, чат,
 * музыка), копирование этой логики по экранам разошлось бы молча — ровно та же
 * грабля, что с копиями фона в wave29.
 */
object RemoteSessionPolicy {

    /** Имя устройства из карты `id -> name`, с безопасным фолбэком. */
    fun deviceName(activeDeviceId: String?, devices: Map<String, String>): String {
        val id = activeDeviceId?.takeIf { it.isNotBlank() } ?: return ""
        return devices[id]?.takeIf { it.isNotBlank() } ?: id
    }

    /**
     * Собирает [RemoteSessionView] из последнего кадра сервера.
     *
     * @param state последний `SESSION_RESTORE`/`DEVICES_UPDATE` (null — кадров ещё не было)
     * @param ownDeviceId id ЭТОГО устройства (для эха и «моё/чужое»)
     * @param devices карта `id -> имя` из той же `DEVICES_UPDATE`
     * @param localIsPlaying играет ли локальный плеер телефона
     */
    fun view(
        state: MusicPlayerState?,
        ownDeviceId: String,
        devices: Map<String, String>,
        localIsPlaying: Boolean,
    ): RemoteSessionView {
        if (state == null) return RemoteSessionView()
        val activeId = state.activeDeviceId?.takeIf { it.isNotBlank() }
        val own = activeId != null && activeId == ownDeviceId
        val track = state.track
        val playing = state.playback == PlaybackStatus.PLAYING
        // «Слушать здесь» осмысленно только когда играет ЧУЖОЕ устройство и локально тихо.
        val canTransfer = activeId != null && !own && track != null && !localIsPlaying
        return RemoteSessionView(
            activeDeviceId = activeId,
            activeDeviceName = deviceName(activeId, devices),
            isOwnDeviceActive = own,
            track = track,
            isPlaying = playing,
            volume = state.volume,
            positionSeconds = state.positionSeconds,
            canTransferHere = canTransfer,
            hasRemotePlayback = track != null && activeId != null,
            durationSeconds = state.durationSeconds,
        )
    }

    /**
     * Нужно ли показать мини-плеер в чате/хабе: локально играет ИЛИ на чужом устройстве
     * есть трек. Раньше условием был только локальный трек — поэтому при прослушивании
     * на ноутбуке в телефоне не было видно ничего.
     */
    fun shouldShowMiniPlayer(view: RemoteSessionView, localTrack: MusicTrack?): Boolean =
        localTrack != null || view.hasRemotePlayback

    /** Подпись состояния для remote-чипа: «Играет на X» / «Пауза на X». */
    fun remoteChipLabel(view: RemoteSessionView): String {
        if (!view.hasRemotePlayback) return ""
        val where = view.activeDeviceName.ifBlank { "другом устройстве" }
        return if (view.isPlaying) "Играет на $where" else "Пауза на $where"
    }
}
