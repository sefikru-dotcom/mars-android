package ru.mars.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mars.network.model.ActiveTurnInfo
import ru.mars.network.model.MusicTrack
import ru.mars.network.model.SessionItem

class HomeHubPolicyTest {

    private fun session(
        id: String,
        title: String? = null,
        preview: String? = null,
        updatedAt: String? = null,
        activeTurn: ActiveTurnInfo = ActiveTurnInfo(),
    ) = SessionItem(id = id, title = title, preview = preview, updatedAt = updatedAt, activeTurn = activeTurn)

    private fun track(title: String = "Song", artist: String = "Artist") =
        MusicTrack(id = "t1", title = title, artist = artist)

    @Test
    fun `пустой ввод — только сетка разделов, без карточки Сейчас`() {
        val d = HomeHubPolicy.decide(HomeHubInput(sessions = emptyList(), currentTrack = null, isPlaying = false))
        assertNull(d.nowCard)
        assertEquals("sections-only", d.reason)
        assertEquals(AppSectionsPolicy.sections, d.sections)
    }

    @Test
    fun `последний диалог становится карточкой Продолжить`() {
        val sessions = listOf(
            session("a", title = "Старый", updatedAt = "2026-12-01T10:00:00"),
            session("b", title = "Свежий", preview = "привет", updatedAt = "2026-12-08T19:00:00"),
        )
        val d = HomeHubPolicy.decide(HomeHubInput(sessions, null, false))
        assertEquals("last-session", d.reason)
        assertEquals(HomeNowCard.Kind.CONTINUE_CHAT, d.nowCard?.kind)
        assertEquals("Свежий", d.nowCard?.title)
        assertEquals("привет", d.nowCard?.subtitle)
        assertEquals(HomeAction.OpenChat("b"), d.nowCard?.action)
    }

    @Test
    fun `живой ход выше последнего диалога`() {
        val sessions = listOf(
            session("idle", title = "Последний", updatedAt = "2026-12-08T19:00:00"),
            session("live", title = "В работе", updatedAt = "2026-12-01T10:00:00",
                activeTurn = ActiveTurnInfo(activeStreamId = "s1", isStreaming = true)),
        )
        val d = HomeHubPolicy.decide(HomeHubInput(sessions, null, false))
        assertEquals("live-turn", d.reason)
        assertEquals(HomeNowCard.Kind.LIVE_TURN, d.nowCard?.kind)
        assertEquals(HomeAction.OpenChat("live"), d.nowCard?.action)
    }

    @Test
    fun `играющий трек — карточка Слушаем, тап переключает воспроизведение`() {
        val d = HomeHubPolicy.decide(HomeHubInput(emptyList(), track(), isPlaying = true))
        assertEquals("playback", d.reason)
        assertEquals(HomeNowCard.Kind.NOW_PLAYING, d.nowCard?.kind)
        assertEquals("Слушаем", d.nowCard?.title)
        assertEquals("Song — Artist", d.nowCard?.subtitle)
        assertEquals(HomeAction.TogglePlayback, d.nowCard?.action)
    }

    @Test
    fun `пауза в музыке тоже видна как карточка`() {
        val d = HomeHubPolicy.decide(HomeHubInput(emptyList(), track(), isPlaying = false))
        assertEquals("Пауза", d.nowCard?.title)
    }

    @Test
    fun `музыка обгоняет диалог, а живой ход обгоняет музыку`() {
        val withBoth = HomeHubPolicy.decide(
            HomeHubInput(listOf(session("x", updatedAt = "2026-12-08T19:00:00")), track(), true)
        )
        // Было наоборот — и карточка диалога, которая есть ВСЕГДА, навсегда закрывала
        // музыку, играющую на ноутбуке. Дефект живого экрана, а не украшение теста.
        assertEquals(HomeNowCard.Kind.NOW_PLAYING, withBoth.nowCard?.kind)
        val withLive = HomeHubPolicy.decide(
            HomeHubInput(
                listOf(session("live", updatedAt = "2026-12-08T19:00:00", activeTurn = ActiveTurnInfo(activeStreamId = "s1", isStreaming = true))),
                track(),
                true,
            )
        )
        assertEquals(HomeNowCard.Kind.LIVE_TURN, withLive.nowCard?.kind)
    }

    @Test
    fun `длинный превью обрезается до 60 символов`() {
        val long = "а".repeat(100)
        val d = HomeHubPolicy.decide(HomeHubInput(listOf(session("x", preview = long, updatedAt = "2026-12-08T19:00:00")), null, false))
        assertTrue((d.nowCard?.subtitle ?: "").length <= 61) // 60 + многоточие
    }

    @Test
    fun `подпись проектов — все работают или часть`() {
        assertEquals("все 5 работают", HomeHubPolicy.projectsSubtitle(5, 5))
        assertEquals("3 из 5", HomeHubPolicy.projectsSubtitle(3, 5))
        assertNull(HomeHubPolicy.projectsSubtitle(null, 5))
        assertNull(HomeHubPolicy.projectsSubtitle(0, 0))
    }

    private fun remoteView(
        deviceName: String = "Office Ноутбук",
        track: MusicTrack? = track(),
        isPlaying: Boolean = true,
    ) = RemoteSessionView(
        activeDeviceId = "laptop",
        activeDeviceName = deviceName,
        isOwnDeviceActive = false,
        track = track,
        isPlaying = isPlaying,
        hasRemotePlayback = track != null,
    )

    @Test
    fun `remote-трек виден как карточка при пустом локальном плеере`() {
        val d = HomeHubPolicy.decide(
            HomeHubInput(emptyList(), currentTrack = null, isPlaying = false, remoteSession = remoteView())
        )
        assertEquals("playback", d.reason)
        assertEquals(HomeNowCard.Kind.NOW_PLAYING, d.nowCard?.kind)
        assertEquals("Слушает Office Ноутбук", d.nowCard?.title)
        assertEquals("Song · Artist", d.nowCard?.subtitle)
        assertEquals(HomeAction.OpenSection(AppDestination.MUSIC), d.nowCard?.action)
    }

    @Test
    fun `remote на паузе — заголовок Пауза на устройстве`() {
        val d = HomeHubPolicy.decide(
            HomeHubInput(emptyList(), null, false, remoteSession = remoteView(isPlaying = false))
        )
        assertEquals("Пауза на Office Ноутбук", d.nowCard?.title)
    }

    @Test
    fun `локальный трек приоритетнее remote`() {
        val d = HomeHubPolicy.decide(
            HomeHubInput(emptyList(), track("Local"), true, remoteSession = remoteView())
        )
        assertEquals("Слушаем", d.nowCard?.title)
        assertEquals("Local — Artist", d.nowCard?.subtitle)
        assertEquals(HomeAction.TogglePlayback, d.nowCard?.action)
    }

    @Test
    fun `без локального и remote — карточки нет`() {
        val d = HomeHubPolicy.decide(
            HomeHubInput(emptyList(), null, false, remoteSession = RemoteSessionView())
        )
        assertNull(d.nowCard)
        assertEquals("sections-only", d.reason)
    }

    @Test
    fun `музыка приоритетнее диалога`() {
        val d = HomeHubPolicy.decide(
            HomeHubInput(listOf(session("x", title = "Чат", updatedAt = "2026-12-08T19:00:00")), null, false, remoteSession = remoteView())
        )
        assertEquals(HomeNowCard.Kind.NOW_PLAYING, d.nowCard?.kind)
        assertEquals("Слушает Office Ноутбук", d.nowCard?.title)
    }

    @Test
    fun `подпись плитки Музыка — локальный трек приоритетнее remote`() {
        assertEquals("Local", HomeHubPolicy.musicTileSubtitle(track("Local"), remoteView()))
        assertEquals("Играет на Office Ноутбук", HomeHubPolicy.musicTileSubtitle(null, remoteView()))
        assertEquals("Пауза на Office Ноутбук", HomeHubPolicy.musicTileSubtitle(null, remoteView(isPlaying = false)))
        assertNull(HomeHubPolicy.musicTileSubtitle(null, RemoteSessionView()))
    }
}
