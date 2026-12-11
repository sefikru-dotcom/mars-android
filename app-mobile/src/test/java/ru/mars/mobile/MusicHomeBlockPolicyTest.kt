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
        localVolume: Float = 1f,
    ) = MusicHomeBlockPolicy.Input(track, isPlaying, remoteSession, localVolume)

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

    // --- громкость ---------------------------------------------------------------------------

    @Test
    fun `volume control shown for local playback with track`() {
        assertTrue(MusicHomeBlockPolicy.hasVolumeControl(RemoteSessionView(), track()))
        assertTrue(MusicHomeBlockPolicy.hasVolumeControl(remote(own = true), track()))
    }

    @Test
    fun `volume control hidden without track or when foreign device owns session`() {
        assertFalse(MusicHomeBlockPolicy.hasVolumeControl(RemoteSessionView(), null))
        assertFalse(MusicHomeBlockPolicy.hasVolumeControl(remote(), track()))
        assertFalse(MusicHomeBlockPolicy.resolve(input(remoteSession = remote())).hasVolumeControl)
    }

    @Test
    fun `volume percent uses local volume for local target`() {
        val state = MusicHomeBlockPolicy.resolve(input(localVolume = 0.35f))
        assertEquals(35, state.volumePercent)
    }

    @Test
    fun `volume percent uses remote device volume for foreign session`() {
        val state = MusicHomeBlockPolicy.resolve(input(remoteSession = remote(volume = 0.42), localVolume = 1f))
        assertEquals(42, state.volumePercent)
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
