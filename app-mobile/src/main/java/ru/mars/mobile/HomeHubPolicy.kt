package ru.mars.mobile

import ru.mars.network.model.MusicTrack
import ru.mars.network.model.SessionItem

/**
 * Чистая модель «живого хаба» — стартового экрана вместо левого бара (волна 28).
 *
 * Хаб собирает верхнюю зону «Сейчас» из трёх независимых сигналов:
 * последний/активный диалог, играющий трек и живой ход, — плюс сетку разделов
 * [AppDestination]. Вся логика выбора и упорядочивания — здесь, без Android,
 * чтобы покрывалась JVM-тестами (как [AppSectionsPolicy]/[ProjectsListPolicy]).
 *
 * Правила (продуктовый контракт):
 * - верхняя зона показывается, только когда есть хоть один «живой» сигнал;
 *   пустой хаб — сразу сетка разделов, без заглушки;
 * - диалог с живым ходом (activeTurn.canReattach или isStreaming) — выше диалога
 *   «просто последний», потому что туда надо вернуться первым;
 * - «Продолжить» всегда ведёт в открытый диалог, а не в список: лишний тап
 *   на стартовом экране — зло;
 * - «Новый чат» — всегда доступен FAB-ом, отдельной карточки в «Сейчас» нет.
 */

/** Что показать в верхней зоне «Сейчас». */
data class HomeNowCard(
    val kind: Kind,
    val title: String,
    val subtitle: String,
    /** Куда ведёт тап по карточке. */
    val action: HomeAction,
) {
    enum class Kind { CONTINUE_CHAT, LIVE_TURN, NOW_PLAYING }
}

/** Действие навигации хаба (UI-слой мапит в Intent через [AppNavIntents]). */
sealed interface HomeAction {
    /** Открыть диалог sessionId (или новый чат, если id — [ChatActivity.NEW_CHAT_NAV_KEY]). */
    data class OpenChat(val sessionId: String) : HomeAction

    /** Открыть раздел приложения. */
    data class OpenSection(val destination: AppDestination) : HomeAction

    /** Запустить/остановить текущий трек (хаб только показывает состояние). */
    data object TogglePlayback : HomeAction
}

/** Входные сигналы для [HomeHubPolicy.decide] — уже загруженные данные экрана. */
data class HomeHubInput(
    val sessions: List<SessionItem>,
    val currentTrack: MusicTrack?,
    val isPlaying: Boolean,
    /** Число «здоровых» сервисов из дашборда (null — метрики ещё не грузились). */
    val healthyServices: Int? = null,
    val totalServices: Int? = null,
    /** Снимок remote-сессии Mars Connect ([MusicSession.currentView]); дефолт — пусто. */
    val remoteSession: RemoteSessionView = RemoteSessionView(),
)

/** Решение хаба: карточка «Сейчас» (может быть null) + порядок плиток разделов. */
data class HomeHubDecision(
    val nowCard: HomeNowCard?,
    val sections: List<AppDestination>,
    val reason: String,
)

object HomeHubPolicy {

    /**
     * Приоритет «Сейчас»: живой ход → локальный трек → remote-трек (чужое устройство) →
     * последний диалог. Музыка стоит ВЫШЕ «продолжить диалог»: иначе карточка диалога,
     * которая есть всегда, навсегда перекрывает музыку, играющую на ноутбуке — ровно
     * так волна 31 и не показывала её на хабе.
     */
    fun decide(input: HomeHubInput): HomeHubDecision {
        val nowCard = liveTurnCard(input.sessions)
            ?: playbackCard(input.currentTrack, input.isPlaying)
            ?: remotePlaybackCard(input.remoteSession)
            ?: lastSessionCard(input.sessions)
        return HomeHubDecision(
            nowCard = nowCard,
            sections = AppSectionsPolicy.sections,
            reason = when (nowCard?.kind) {
                HomeNowCard.Kind.LIVE_TURN -> "live-turn"
                HomeNowCard.Kind.CONTINUE_CHAT -> "last-session"
                HomeNowCard.Kind.NOW_PLAYING -> "playback"
                null -> "sections-only"
            },
        )
    }

    /** Подпись статуса для плитки «Музыка»: локальный трек приоритетнее, иначе remote. */
    fun musicTileSubtitle(localTrack: MusicTrack?, remoteSession: RemoteSessionView): String? {
        localTrack?.let { return it.title.ifBlank { "Трек" } }
        if (!remoteSession.hasRemotePlayback) return null
        return RemoteSessionPolicy.remoteChipLabel(remoteSession)
            .ifBlank { null }
    }

    /** Подпись статуса для плитки «Проекты» (здоровье сервисов дашборда). */
    fun projectsSubtitle(healthy: Int?, total: Int?): String? {
        if (healthy == null || total == null || total <= 0) return null
        return if (healthy == total) "все $total работают" else "$healthy из $total"
    }

    private fun liveTurnCard(sessions: List<SessionItem>): HomeNowCard? {
        // Единый критерий живости ([LiveSessionPick.isLive]) — тот же, что у экрана задач:
        // `activeTurn != null` здесь был бы всегда истинным (объект не nullable).
        val live = sessions.firstOrNull(LiveSessionPick::isLive) ?: return null
        return HomeNowCard(
            kind = HomeNowCard.Kind.LIVE_TURN,
            title = live.title?.takeIf { it.isNotBlank() } ?: "Диалог",
            subtitle = "Идёт ход — вернуться",
            action = HomeAction.OpenChat(live.id),
        )
    }

    private fun lastSessionCard(sessions: List<SessionItem>): HomeNowCard? {
        // Свежесть — по РАЗОБРАННОМУ времени ([SessionRecency]), а не посимвольно:
        // сервер отдаёт updated_at и epoch-числом, и строкой ISO, и строковое
        // сравнение ставило старую ISO-дату выше свежего числа.
        val last = sessions.maxByOrNull { SessionRecency.millis(it) } ?: return null
        if (last.id.isBlank()) return null
        return HomeNowCard(
            kind = HomeNowCard.Kind.CONTINUE_CHAT,
            title = last.title?.takeIf { it.isNotBlank() } ?: "Диалог",
            subtitle = last.preview?.takeIf { it.isNotBlank() }?.let { preview ->
                if (preview.length > 60) preview.take(60) + "…" else preview
            } ?: "Продолжить диалог",
            action = HomeAction.OpenChat(last.id),
        )
    }

    private fun playbackCard(track: MusicTrack?, isPlaying: Boolean): HomeNowCard? {
        if (track == null) return null
        val title = track.title.ifBlank { "Трек" }
        val artist = track.artist.ifBlank { "" }
        return HomeNowCard(
            kind = HomeNowCard.Kind.NOW_PLAYING,
            title = if (isPlaying) "Слушаем" else "Пауза",
            subtitle = if (artist.isNotEmpty()) "$title — $artist" else title,
            action = HomeAction.TogglePlayback,
        )
    }

    /**
     * Remote-сценарий: локально тихо, но чужое устройство держит трек (ноутбук).
     * Тап ведёт в раздел «Музыка», где доступен пульт — сворачивать в TogglePlayback
     * нельзя, это чужой плеер.
     */
    private fun remotePlaybackCard(remote: RemoteSessionView): HomeNowCard? {
        if (!remote.hasRemotePlayback) return null
        val track = remote.track ?: return null
        val title = track.title.ifBlank { "Трек" }
        val artist = track.artist.ifBlank { "" }
        val where = remote.activeDeviceName.ifBlank { "другом устройстве" }
        return HomeNowCard(
            kind = HomeNowCard.Kind.NOW_PLAYING,
            title = if (remote.isPlaying) "Слушает $where" else "Пауза на $where",
            subtitle = if (artist.isNotEmpty()) "$title · $artist" else title,
            action = HomeAction.OpenSection(AppDestination.MUSIC),
        )
    }
}
