package ru.mars.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mars.network.model.MusicTrack

class MusicHomeBlockPolicyTest {

    private fun track(thumbnail: String? = "/music/api/thumb?v=abc") = MusicTrack(
        id = "t1", title = "Песня", artist = "Артист", duration = "3:00", thumbnail = thumbnail,
    )

    private fun remote(
        activeDeviceId: String? = "laptop",
        own: Boolean = false,
        hasPlayback: Boolean = true,
        volume: Double = 0.42,
    ) = RemoteSessionView(
        activeDeviceId = activeDeviceId,
        activeDeviceName = "Office Ноутбук",
        isOwnDeviceActive = own,
        track = if (hasPlayback) track() else null,
        isPlaying = true,
        volume = volume,
        hasRemotePlayback = hasPlayback && activeDeviceId != null,
    )

    private fun input(
        track: MusicTrack? = track(),
        isPlaying: Boolean = true,
        remoteSession: RemoteSessionView = RemoteSessionView(),
        durationMs: Int = 200_000,
        positionMs: Int = 0,
        isFavorite: Boolean = false,
    ) = MusicHomeBlockPolicy.Input(
        track = track,
        isPlaying = isPlaying,
        remoteSession = remoteSession,
        durationMs = durationMs,
        positionMs = positionMs,
        isFavorite = isFavorite,
    )

    // --- транспорт ---------------------------------------------------------------------------

    @Test
    fun `transport shown only when local track exists`() {
        assertTrue(MusicHomeBlockPolicy.hasTransport(track()))
        assertFalse(MusicHomeBlockPolicy.hasTransport(null))
        val state = MusicHomeBlockPolicy.resolve(input(track = null))
        assertFalse(state.hasTransport)
    }

    @Test
    fun `transport is present with a track`() {
        assertTrue(MusicHomeBlockPolicy.resolve(input()).hasTransport)
    }

    // --- громкость и прогресс ---------------------------------------------------------------

    @Test
    fun `volume control is gone from the home card — progress takes its place`() {
        // Волна 41: мини-плеер везде одинаков — громкость живёт только в раскрытом плеере,
        // а карточка показывает ПОЛЗУНОК ТРЕКА. Проверяем, что старых полей больше нет.
        assertFalse(
            "У политики не должно остаться решения о громкости",
            runCatching { MusicHomeBlockPolicy::class.java.getDeclaredMethod("hasVolumeControl", RemoteSessionView::class.java, MusicTrack::class.java) }.isSuccess,
        )
    }

    @Test
    fun `progress shown when the track length is known`() {
        val state = MusicHomeBlockPolicy.resolve(input(durationMs = 200_000, positionMs = 50_000))
        assertTrue(state.hasProgress)
        assertEquals(25, state.positionPercent)
    }

    @Test
    fun `progress hidden when duration is unknown`() {
        val state = MusicHomeBlockPolicy.resolve(input(durationMs = 0, positionMs = 50_000))
        assertFalse("Без длительности перематывать некуда", state.hasProgress)
        assertEquals(0, state.positionPercent)
    }

    @Test
    fun `progress is hidden without a track`() {
        val state = MusicHomeBlockPolicy.resolve(input(track = null, durationMs = 200_000))
        assertFalse(state.hasProgress)
    }

    @Test
    fun `progress clamps overrun position`() {
        val state = MusicHomeBlockPolicy.resolve(input(durationMs = 100_000, positionMs = 400_000))
        assertEquals(100, state.positionPercent)
    }

    @Test
    fun `favorite flag follows the shared favorite cache`() {
        val state = MusicHomeBlockPolicy.resolve(input(isFavorite = true))
        assertTrue(state.isFavorite)
        assertFalse(MusicHomeBlockPolicy.resolve(input(isFavorite = false)).isFavorite)
    }

    // --- обложка -----------------------------------------------------------------------------

    @Test
    fun `artwork present only when thumbnail is non-blank`() {
        assertTrue(MusicHomeBlockPolicy.hasArtwork(track(thumbnail = "/thumb")))
        assertFalse(MusicHomeBlockPolicy.hasArtwork(track(thumbnail = null)))
        assertFalse(MusicHomeBlockPolicy.hasArtwork(track(thumbnail = "  ")))
        assertFalse(MusicHomeBlockPolicy.hasArtwork(null))
    }

    // --- тексты ------------------------------------------------------------------------------

    @Test
    fun `title is track title or empty placeholder`() {
        assertEquals("Песня", MusicHomeBlockPolicy.resolve(input()).title)
        assertEquals("Ничего не играет", MusicHomeBlockPolicy.resolve(input(track = null)).title)
    }

    @Test
    fun `subtitle is artist when present`() {
        assertEquals("Артист", MusicHomeBlockPolicy.resolve(input()).subtitle)
    }

    @Test
    fun `subtitle falls back to remote chip label when no local track`() {
        val state = MusicHomeBlockPolicy.resolve(input(track = null, remoteSession = remote()))
        assertEquals("Играет на Office Ноутбук", state.subtitle)
    }

    @Test
    fun `subtitle falls back to hint without track and remote`() {
        assertEquals("Откройте раздел, чтобы выбрать", MusicHomeBlockPolicy.resolve(input(track = null)).subtitle)
    }

    // --- play/pause --------------------------------------------------------------------------

    @Test
    fun `play pause icon and description follow playing state`() {
        assertEquals(R.drawable.ic_pause, MusicHomeBlockPolicy.playPauseIconRes(isPlaying = true))
        assertEquals(R.drawable.ic_play, MusicHomeBlockPolicy.playPauseIconRes(isPlaying = false))
        assertEquals(MusicA11yPolicy.ACTION_PAUSE, MusicHomeBlockPolicy.playPauseDescription(true))
        assertEquals(MusicA11yPolicy.ACTION_PLAY, MusicHomeBlockPolicy.playPauseDescription(false))
        assertTrue(MusicHomeBlockPolicy.resolve(input(isPlaying = true)).isPlaying)
    }
}
