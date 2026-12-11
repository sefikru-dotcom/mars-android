package ru.mars.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mars.network.model.MusicTrack

class MusicVolumePolicyTest {

    private fun view(
        activeDeviceId: String? = "laptop",
        own: Boolean = false,
        track: MusicTrack? = MusicTrack(id = "t1", title = "T", artist = "A", duration = "3:00"),
        volume: Double = 0.42,
    ) = RemoteSessionView(
        activeDeviceId = activeDeviceId,
        activeDeviceName = "Office Ноутбук",
        isOwnDeviceActive = own,
        track = track,
        isPlaying = true,
        volume = volume,
        hasRemotePlayback = track != null && activeDeviceId != null,
        canTransferHere = activeDeviceId != null && !own && track != null,
    )

    @Test
    fun `local session shows local volume on the slider`() {
        val v = view(activeDeviceId = "phone", own = true)
        assertTrue(MusicVolumePolicy.isLocalTarget(v))
        assertEquals(80, MusicVolumePolicy.sliderValue(v, localVolume = 0.8f))
    }

    @Test
    fun `no remote playback falls back to local volume`() {
        val v = view(activeDeviceId = null, track = null)
        assertTrue(MusicVolumePolicy.isLocalTarget(v))
        assertEquals(35, MusicVolumePolicy.sliderValue(v, localVolume = 0.35f))
    }

    @Test
    fun `foreign session shows remote device volume and is not local`() {
        val v = view()
        assertFalse(MusicVolumePolicy.isLocalTarget(v))
        assertEquals(42, MusicVolumePolicy.sliderValue(v, localVolume = 1f))
    }

    @Test
    fun `slider value is clamped between 0 and 100`() {
        val local = view(activeDeviceId = null, track = null)
        assertEquals(0, MusicVolumePolicy.sliderValue(local, localVolume = -5f))
        assertEquals(100, MusicVolumePolicy.sliderValue(local, localVolume = 9f))
        assertEquals(100, MusicVolumePolicy.sliderValue(view(activeDeviceId = "laptop", volume = 12.0), localVolume = 0f))
    }

    @Test
    fun `slider position converts back to a fraction`() {
        assertEquals(0f, MusicVolumePolicy.toFraction(-3), 0.0001f)
        assertEquals(0.5f, MusicVolumePolicy.toFraction(50), 0.0001f)
        assertEquals(1f, MusicVolumePolicy.toFraction(250), 0.0001f)
    }

    @Test
    fun `state without session keeps local target`() {
        val empty = RemoteSessionView()
        assertTrue(MusicVolumePolicy.isLocalTarget(empty))
        assertEquals(100, MusicVolumePolicy.sliderValue(empty, localVolume = 1f))
    }

    @Test
    fun `own device active with full local volume gives 100 not zero`() {
        // Регресс «ползунок на минимуме на старте»: своё устройство активно и
        // локальная громкость 1f обязаны дать 100, даже если в кадре сервера
        // volume пришёл нулевым/отсутствующим (state.volume уходит в view.volume,
        // но при isOwnDeviceActive слайдер читает localVolume).
        val own = view(activeDeviceId = "phone", own = true, volume = 0.0)
        assertTrue(MusicVolumePolicy.isLocalTarget(own))
        assertEquals(100, MusicVolumePolicy.sliderValue(own, localVolume = 1f))
    }

    @Test
    fun `empty snapshot never produces zero from nowhere`() {
        // Пустой снимок (кадров ещё не было): локальный таргет, локальная громкость —
        // ноль не возникает «из воздуха».
        val empty = RemoteSessionView()
        assertEquals(100, MusicVolumePolicy.sliderValue(empty, localVolume = 1f))
        assertEquals(0, MusicVolumePolicy.sliderValue(empty, localVolume = 0f))
    }
}
