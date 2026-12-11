package ru.mars.mobile

import android.content.Context
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import ru.mars.network.model.MusicPlayerState
import ru.mars.network.model.MusicTrack
import ru.mars.network.repository.MusicRepository
import java.io.Closeable

/**
 * Mars Connect на уровне ПРИЛОЖЕНИЯ, а не экрана (wave31).
 *
 * Почему так: в wave30 подписка жила внутри [MusicActivity] — открыл музыку, увидел
 * ноутбук; ушёл на хаб или в чат — сессия закрыта, и «играет на Office Ноутбук» нигде
 * не видно. Пользователь слушает на ноутбуке и в телефоне не наблюдает вообще ничего.
 *
 * Здесь одна подписка на процесс:
 * - держим [repository] с постоянным deviceId;
 * - держим последний кадр сервера ([lastState]) и карту устройств ([devices]);
 * - раздаём подписчикам [RemoteSessionView] — один расчёт на хаб, чат и экран музыки;
 * - шлём STATE_SYNC своего состояния, чтобы ноутбук видел телефон в списке устройств;
 * - даём действия пульта: play/pause/next/prev/volume и «Слушать здесь».
 *
 * Подписка открывается в [MarsApplication], закрывается вместе с процессом — экраны
 * лишь приходят/уходят как наблюдатели.
 */
object MusicSession {

    /** Наблюдатель remote-сессии: получает новый снимок на каждый кадр и на локальные изменения. */
    fun interface Observer {
        fun onSessionChanged(view: RemoteSessionView)
    }

    private val observers = mutableListOf<Observer>()

    /** Главный поток процесса: кадры Mars Connect приходят с потока OkHttp. */
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    private var appContext: Context? = null
    private var subscription: Closeable? = null

    /** Репозиторий с постоянной identity устройства; создаётся один раз на процесс. */
    @Volatile
    var repository: MusicRepository? = null
        private set

    /** Последний кадр сервера (SESSION_RESTORE/DEVICES_UPDATE). */
    @Volatile
    var lastState: MusicPlayerState? = null
        private set

    /** Карта `deviceId -> имя` из DEVICES_UPDATE. */
    @Volatile
    var devices: Map<String, String> = emptyMap()
        private set

    /** Id этого устройства (для эха и «моё/чужое»). */
    val ownDeviceId: String get() = repository?.deviceId ?: "android-client"

    /** Текущий снимок для UI: считается одной политикой [RemoteSessionPolicy]. */
    fun currentView(): RemoteSessionView = RemoteSessionPolicy.view(
        state = lastState,
        ownDeviceId = ownDeviceId,
        devices = devices,
        localIsPlaying = MarsMusicPlayer.isPlaying,
    )

    // ─── Избранное: один кэш на процесс ───────────────────────────────────────
    // Раньше набор жил в MusicActivity. Но сердечко теперь есть и в мини-плеере
    // чата, и в полосе списка диалогов: два независимых набора разошлись бы молча
    // (лайк в чате не виден в музыке). Источник истины — здесь, экраны читают.

    @Volatile
    private var favorites: Set<String> = emptySet()

    /** Идентификаторы лайкнутых треков (снимок; менять только через [refreshFavorites]/[toggleFavorite]). */
    val favoriteIds: Set<String> get() = favorites

    /** Лайкнут ли трек (null/пусто — нет). */
    fun isFavorite(videoId: String?): Boolean = videoId != null && favorites.contains(videoId)

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Перечитывает избранное с сервера и перерисовывает наблюдателей.
     * Ошибка сети НЕ сбрасывает кэш: показать «ничего не лайкнуто» при обрыве —
     * хуже, чем оставить прошлый достоверный снимок.
     */
    fun refreshFavorites(onDone: (() -> Unit)? = null) {
        val repo = repository ?: return
        ioScope.launch {
            val favs = runCatching { repo.getFavorites() }.getOrNull()
            if (favs != null) favorites = favs.map { it.id }.toSet()
            mainHandler.post {
                publish()
                onDone?.invoke()
            }
        }
    }

    /**
     * Переключает лайк и обновляет общий кэш. Сетевой вызов идёт на IO, а результат
     * приходит на главный поток: [onResult] получает null при сбое (тогда кэш не
     * трогаем — UI не должен показывать ложное состояние).
     */
    fun toggleFavorite(track: MusicTrack, onResult: (Boolean?) -> Unit = {}) {
        val repo = repository ?: run {
            onResult(null)
            return
        }
        ioScope.launch {
            val result = runCatching { repo.toggleFavorite(track.id, track) }.getOrNull()
            if (result != null) {
                favorites = if (result) favorites + track.id else favorites - track.id
            }
            mainHandler.post {
                publish()
                onResult(result)
            }
        }
    }

    /**
     * Запускает сессию: один раз на процесс. Повторный вызов — no-op (Activity может
     * звать смело, например при холодном старте из сервиса).
     */
    @Synchronized
    fun attach(context: Context) {
        if (subscription != null) return
        val app = context.applicationContext
        appContext = app
        val repo = MarsConnectDevice.createRepository(app)
        repository = repo
        subscription = repo.subscribeSync(
            stateProvider = ::localStateJson,
            onUpdate = ::onRemoteFrame,
            onCommand = ::onRemoteCommand,
            onTransfer = ::onTransfer,
        )
        // Локальные изменения (старт/пауза/смена трека) тоже меняют снимок: мини-плеер
        // обязан показать трек сразу, не дожидаясь кадра сервера.
        MarsMusicPlayer.registerListener(localBridge)
    }

    /** Добавляет наблюдателя и сразу отдаёт ему текущий снимок (UI не ждёт следующего кадра). */
    fun addObserver(observer: Observer) {
        synchronized(observers) { observers.add(observer) }
        observer.onSessionChanged(currentView())
    }

    fun removeObserver(observer: Observer) {
        synchronized(observers) { observers.remove(observer) }
    }

    /**
     * Широковещательный пересчёт снимка (кадр сервера или локальное изменение плеера).
     *
     * Вызывается с ДВУХ потоков: поток OkHttp (кадры Mars Connect) и главный (локальные
     * изменения плеера). Наблюдатели трогают View, поэтому доставка всегда идёт через
     * главный поток — а вызывающий из главного потока получает обновление синхронно,
     * без лишнего кадра задержки.
     */
    private fun publish() {
        val current = currentView()
        if (Looper.myLooper() == Looper.getMainLooper()) {
            dispatch(current)
        } else {
            mainHandler.post { dispatch(currentView()) }
        }
    }

    private fun dispatch(view: RemoteSessionView) {
        val snapshot = synchronized(observers) { observers.toList() }
        snapshot.forEach { runCatching { it.onSessionChanged(view) } }
    }

    private fun onRemoteFrame(state: MusicPlayerState) {
        lastState = state
        repository?.let { devices = it.remoteDevices }
        publish()
        // Слияние очередей с remote — прежним контроллером, без дублей логики.
        val local = LocalPlaybackSnapshot(
            queue = MarsMusicPlayer.tracks,
            isPlaying = MarsMusicPlayer.isPlaying,
            currentTrackId = MarsMusicPlayer.currentTrack?.id,
            deviceId = ownDeviceId,
        )
        // Плеер Android Main-поток: adoptQueue/enqueue трогают экземпляр ExoPlayer.
        mainHandler.post {
            when (val outcome = remoteSync.onRemoteState(state, local)) {
                is RemoteSyncOutcome.Adopted -> MarsMusicPlayer.adoptQueue(outcome.queue, outcome.startIndex)
                is RemoteSyncOutcome.Merged -> outcome.appendedTracks.forEach { MarsMusicPlayer.enqueue(it) }
                is RemoteSyncOutcome.Kept, is RemoteSyncOutcome.IgnoredStale -> Unit
            }
        }
    }

    private val remoteSync = RemoteQueueSyncController()

    /** Локальные изменения плеера → пересчёт снимка (трек, пауза, объём). */
    private val localBridge = object : MarsMusicPlayer.MarsMusicListener {
        override fun onStateChanged(track: MusicTrack?, isPlaying: Boolean) = publish()
        override fun onProgress(currentMs: Int, totalMs: Int) = Unit
    }

    /**
     * Состояние локального плеера в форме `STATE_SYNC` — ровно тот JSON, который
     * сервер ждёт от клиента. Раньше строился в Activity; теперь у приложения одна
     * точка, поэтому телефон виден на ноутбуке независимо от открытого экрана.
     */
    fun localStateJson(): String {
        fun esc(s: String) = s.replace("\\", "\\\\").replace("\"", "\\\"")
        fun trackJson(t: MusicTrack?): String = if (t == null) "null" else
            "{\"id\":\"${esc(t.id)}\",\"title\":\"${esc(t.title)}\",\"artist\":\"${esc(t.artist)}\",\"duration\":\"${esc(t.duration)}\"}"
        val queueJson = MarsMusicPlayer.tracks.joinToString(prefix = "[", postfix = "]") { trackJson(it) }
        val current = trackJson(MarsMusicPlayer.currentTrack)
        val positionSec = MarsMusicPlayer.currentPosition / 1000.0
        val playing = MarsMusicPlayer.isPlaying
        return "{\"track\":$current,\"currentTime\":$positionSec,\"isPlaying\":$playing," +
            "\"volume\":$localVolume,\"queue\":$queueJson,\"currentIndex\":${MarsMusicPlayer.index}}"
    }

    /** Громкость локального плеера 0..1 (для STATE_SYNC и слайдера). */
    @Volatile
    var localVolume: Float = 1f
        private set

    /** Устанавливает локальную громкость и сообщает о ней серверу. */
    fun setLocalVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        localVolume = clamped
        MarsMusicPlayer.setVolume(clamped)
        publish()
    }

    /**
     * Команда пульта с другого устройства (`EXEC_CMD`). Приходит С ПОТОКА OkHttp
     * ([MusicRepository.subscribeSync] документирует это), а трогает плеер — значит
     * переключается на главный поток. Раньше вызов шёл напрямую: `play()`/`seekTo()`
     * меняли состояние ExoPlayer из чужого потока и уведомляли слушателей, которые
     * сразу лезли в View.
     */
    private fun onRemoteCommand(action: String, payloadJson: String) {
        mainHandler.post { applyRemoteCommand(action, payloadJson) }
    }

    private fun applyRemoteCommand(action: String, payloadJson: String) {
        when (action) {
            "play" -> MarsMusicPlayer.play()
            "pause" -> MarsMusicPlayer.pause()
            "togglePlay" -> MarsMusicPlayer.togglePlay()
            "next" -> MarsMusicPlayer.next()
            "prev", "previous" -> MarsMusicPlayer.previous()
            "seek" -> {
                val seconds = payloadJson.substringAfter("\"position\":", "")
                    .substringBefore('}').substringBefore(',').toDoubleOrNull()
                val ms = payloadJson.substringAfter("\"ms\":", "").substringBefore('}').substringBefore(',')
                    .toIntOrNull()
                if (seconds != null) MarsMusicPlayer.seekTo((seconds * 1000).toInt())
                else if (ms != null) MarsMusicPlayer.seekTo(ms)
            }
            "volume", "setVolume" -> {
                payloadJson.substringAfter("\"volume\":", "").substringBefore('}').substringBefore(',')
                    .toDoubleOrNull()?.toFloat()?.let { setLocalVolume(it) }
            }
            "transferPlayback" -> {
                val target = payloadJson.substringAfter("\"targetDeviceId\":\"", "").substringBefore('"')
                if (target.isNotBlank()) {
                    val repo = repository ?: return
                    Thread {
                        runCatching {
                            kotlinx.coroutines.runBlocking { repo.sendTransferPlayback(target, localStateJson()) }
                        }
                    }.start()
                }
            }
        }
    }

    /** `RECEIVE_TRANSFER`: звук переехал на этот телефон — принимаем очередь и играем. */
    private fun onTransfer(state: MusicPlayerState) {
        // Тот же потоковый контракт, что у команд: adoptQueue/play трогают ExoPlayer.
        mainHandler.post { applyTransfer(state) }
    }

    private fun applyTransfer(state: MusicPlayerState) {
        val track = state.track ?: return
        if (state.queue.isEmpty()) return
        val index = if (state.currentIndex in state.queue.indices) state.currentIndex
        else state.queue.indexOfFirst { it.id == track.id }.takeIf { it >= 0 } ?: 0
        MarsMusicPlayer.adoptQueue(state.queue, index)
        MarsMusicPlayer.play()
        val ms = (state.positionSeconds * 1000).toInt()
        if (ms > 0) MarsMusicPlayer.seekTo(ms)
        publish()
    }

    /** Кнопка «Слушать здесь»: просим активное устройство отдать воспроизведение. */
    fun requestTransferHere(onError: (String) -> Unit = {}) {
        val repo = repository ?: return
        Thread {
            runCatching { kotlinx.coroutines.runBlocking { repo.requestTransfer() } }
                .onFailure {
                    // Колбэк приходит с фонового потока, и вызывающий экран кладёт текст
                    // прямо в View — поэтому доставка идёт главным потоком.
                    postToMain { onError("Не удалось попросить перенос — устройство офлайн?") }
                }
        }.start()
    }

    /** Доставка колбэка на главный поток: экраны меняют View без собственной обёртки. */
    private fun postToMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else mainHandler.post(block)
    }

    /**
     * Пульт на активное устройство. [targetDeviceId] по умолчанию — активное из сессии;
     * если оно наше, команда не нужна (локальный плеер и так управляется напрямую).
     */
    fun sendRemoteCommand(action: String, payload: String = "{}", targetDeviceId: String? = null) {
        val repo = repository ?: return
        val target = targetDeviceId ?: currentView().activeDeviceId ?: return
        if (target == ownDeviceId) return
        Thread {
            // sendRemoteCommand — suspend: внутри Thread нужен свой блокирующий мост,
            // как в requestTransferHere (иначе файл просто не компилируется).
            runCatching { kotlinx.coroutines.runBlocking { repo.sendRemoteCommand(target, action, payload) } }
        }.start()
    }

    /** Меняет громкость активного устройства: локально или пультом на чужое. */
    fun setVolume(volume: Float, onLocal: Boolean) {
        if (onLocal) {
            setLocalVolume(volume)
            return
        }
        val v = volume.coerceIn(0f, 1f)
        sendRemoteCommand("setVolume", "{\"volume\":$v}")
    }
}
