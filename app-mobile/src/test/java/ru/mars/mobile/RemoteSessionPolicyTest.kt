package ru.mars.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mars.network.model.MusicPlayerState
import ru.mars.network.model.MusicTrack
import ru.mars.network.model.PlaybackStatus

/** Pins the remote-session surface rules (one calculation for hub, chat and the music screen). */
class RemoteSessionPolicyTest {

    private val laptopId = "dev_laptop"
    private val phoneId = "phone-id"
    private val devices = mapOf(laptopId to "Office Ноутбук (Win11)", phoneId to "POCO F5")

    private val track = MusicTrack(
        id = "ZjGx-ayta6g",
        title = "Nothing Perfect",
        artist = "nimino",
        duration = "2:46",
        thumbnail = null,
    )

    private fun state(
        active: String?,
        status: PlaybackStatus = PlaybackStatus.PLAYING,
        t: MusicTrack? = track,
        volume: Double = 0.8,
    ) = MusicPlayerState(
        track = t,
        positionSeconds = 13.0,
        durationSeconds = 166.0,
        playback = status,
        volume = volume,
        queue = listOfNotNull(t),
        currentIndex = 0,
        activeDeviceId = active,
    )

    @Test
    fun noFramesYet_givesEmptyView() {
        val v = RemoteSessionPolicy.view(null, phoneId, devices, localIsPlaying = false)
        assertEquals(null, v.activeDeviceId)
        assertFalse(v.hasRemotePlayback)
        assertFalse(v.canTransferHere)
        assertEquals("", RemoteSessionPolicy.remoteChipLabel(v))
    }

    @Test
    fun laptopOwnsSession_phoneCanTransferHere() {
        val v = RemoteSessionPolicy.view(state(laptopId), phoneId, devices, localIsPlaying = false)
        assertEquals("Office Ноутбук (Win11)", v.activeDeviceName)
        assertFalse(v.isOwnDeviceActive)
        assertTrue(v.hasRemotePlayback)
        assertTrue(v.canTransferHere)
        assertEquals("Играет на Office Ноутбук (Win11)", RemoteSessionPolicy.remoteChipLabel(v))
    }

    @Test
    fun pausedRemote_saysPause() {
        val v = RemoteSessionPolicy.view(state(laptopId, PlaybackStatus.PAUSED), phoneId, devices, false)
        assertEquals("Пауза на Office Ноутбук (Win11)", RemoteSessionPolicy.remoteChipLabel(v))
    }

    @Test
    fun ownDeviceActive_noTransferButton() {
        val v = RemoteSessionPolicy.view(state(phoneId), phoneId, devices, localIsPlaying = true)
        assertTrue(v.isOwnDeviceActive)
        assertTrue(v.hasRemotePlayback)
        assertFalse(v.canTransferHere)
    }

    @Test
    fun localPlaybackSuppressesTransfer() {
        // Remote track is shown for context, but we are already playing here.
        val v = RemoteSessionPolicy.view(state(laptopId), phoneId, devices, localIsPlaying = true)
        assertFalse(v.canTransferHere)
    }

    @Test
    fun unknownDevice_fallsBackToId() {
        val v = RemoteSessionPolicy.view(state("dev_unknown"), phoneId, devices, false)
        assertEquals("dev_unknown", v.activeDeviceName)
    }

    @Test
    fun miniPlayerShowsForRemotePlaybackWithoutLocalTrack() {
        val v = RemoteSessionPolicy.view(state(laptopId), phoneId, devices, false)
        // THE regression from wave30: no local track, yet the laptop is playing — the
        // phone must still show a mini player instead of nothing.
        assertTrue(RemoteSessionPolicy.shouldShowMiniPlayer(v, localTrack = null))
    }

    @Test
    fun miniPlayerHiddenWhenNothingPlaysAnywhere() {
        val idle = RemoteSessionPolicy.view(state(null, PlaybackStatus.STOPPED, t = null), phoneId, devices, false)
        assertFalse(RemoteSessionPolicy.shouldShowMiniPlayer(idle, localTrack = null))
    }

    @Test
    fun miniPlayerShownForLocalTrackWithoutSession() {
        val idle = RemoteSessionPolicy.view(null, phoneId, devices, localIsPlaying = true)
        assertTrue(RemoteSessionPolicy.shouldShowMiniPlayer(idle, localTrack = track))
    }

    @Test
    fun volumeIsCarriedThrough() {
        val v = RemoteSessionPolicy.view(state(laptopId, volume = 0.25), phoneId, devices, false)
        assertEquals(0.25, v.volume, 0.0001)
    }
}
