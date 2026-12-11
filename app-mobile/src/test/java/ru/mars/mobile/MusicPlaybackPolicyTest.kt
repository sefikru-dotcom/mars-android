package ru.mars.mobile

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM-тесты чистой политики воспроизведения (волна 40): скорость, фейд,
 * таймер сна, ручная кривая эквалайзера и персистентный слой
 * [MusicPlaybackSettings]. Имена без `:`, `/`, `.` — иначе javac не компилирует.
 */
class MusicPlaybackPolicyTest {

    // --- Скорость ---

    @Test fun speedOptionsAreSortedAndContainNormal() {
        assertEquals(listOf(0.75f, 1.0f, 1.25f, 1.5f), MusicPlaybackPolicy.SPEED_OPTIONS)
        assertTrue(1.0f in MusicPlaybackPolicy.SPEED_OPTIONS)
    }

    @Test fun sanitizeSpeedPicksNearestOption() {
        assertEquals(1.0f, MusicPlaybackPolicy.sanitizeSpeed(0.99f))
        assertEquals(1.25f, MusicPlaybackPolicy.sanitizeSpeed(1.3f))
        assertEquals(0.75f, MusicPlaybackPolicy.sanitizeSpeed(0.5f))
        assertEquals(1.5f, MusicPlaybackPolicy.sanitizeSpeed(9.9f))
        assertEquals(1.0f, MusicPlaybackPolicy.sanitizeSpeed(Float.NaN))
    }

    @Test fun speedRoundTripsThroughString() {
        MusicPlaybackPolicy.SPEED_OPTIONS.forEach { speed ->
            assertEquals(speed, MusicPlaybackPolicy.speedFromString(MusicPlaybackPolicy.speedToString(speed)))
        }
        assertEquals(1.0f, MusicPlaybackPolicy.speedFromString(null))
        assertEquals(1.0f, MusicPlaybackPolicy.speedFromString("мусор"))
    }

    // --- Фейд ---

    @Test fun fadeVolumeRampsLinearlyFromZeroToOne() {
        assertEquals(0f, MusicPlaybackPolicy.fadeVolume(0))
        assertEquals(0.5f, MusicPlaybackPolicy.fadeVolume(MusicPlaybackPolicy.FADE_MS / 2), 0.001f)
        assertEquals(1f, MusicPlaybackPolicy.fadeVolume(MusicPlaybackPolicy.FADE_MS))
        assertEquals(1f, MusicPlaybackPolicy.fadeVolume(MusicPlaybackPolicy.FADE_MS * 3))
        assertEquals(0f, MusicPlaybackPolicy.fadeVolume(-5))
    }

    @Test fun zeroFadeMeansInstantFullVolume() {
        assertEquals(1f, MusicPlaybackPolicy.fadeVolume(0, fadeMs = 0))
    }

    // --- Таймер сна ---

    @Test fun sleepDeadlineIsNullWhenDisabled() {
        assertNull(MusicPlaybackPolicy.sleepDeadlineMillis(0, nowMs = 1000L))
        assertNull(MusicPlaybackPolicy.sleepDeadlineMillis(-30, nowMs = 1000L))
    }

    @Test fun sleepDeadlineAddsMinutes() {
        assertEquals(1000L + 30 * 60_000L, MusicPlaybackPolicy.sleepDeadlineMillis(30, nowMs = 1000L))
    }

    @Test fun sleepRemainingClampsToZeroAfterDeadline() {
        val deadline = 60_000L
        assertEquals(10_000L, MusicPlaybackPolicy.sleepRemainingMs(deadline, nowMs = 50_000L))
        assertEquals(0L, MusicPlaybackPolicy.sleepRemainingMs(deadline, nowMs = 999_000L))
        assertNull(MusicPlaybackPolicy.sleepRemainingMs(null, nowMs = 0L))
    }

    // --- Ручная кривая эквалайзера ---

    @Test fun eqBandsAreTheStandardFiveFrequencies() {
        assertArrayEquals(intArrayOf(60, 230, 910, 3600, 14000), MusicPlaybackPolicy.EQ_BAND_HZ)
        assertEquals(5, MusicPlaybackPolicy.EQ_BANDS)
    }

    @Test fun sanitizeEqCurveClampsAndPadsToFiveBands() {
        assertArrayEquals(intArrayOf(0, 0, 0, 0, 0), MusicPlaybackPolicy.sanitizeEqCurve(null))
        assertArrayEquals(intArrayOf(15, 15, 15, 15, 15), MusicPlaybackPolicy.sanitizeEqCurve(intArrayOf(99, 20, 15, 16, 100)))
        assertArrayEquals(intArrayOf(-15, -15, 0, 0, 0), MusicPlaybackPolicy.sanitizeEqCurve(intArrayOf(-99, -20)))
        // Массив длиннее 5 обрезается до 5.
        assertArrayEquals(intArrayOf(1, 2, 3, 4, 5), MusicPlaybackPolicy.sanitizeEqCurve(intArrayOf(1, 2, 3, 4, 5, 6, 7)))
    }

    @Test fun customCurveDetectsManualEdit() {
        assertFalse(MusicPlaybackPolicy.isCustomCurve(null, AudioFxPreset.FLAT))
        assertFalse(MusicPlaybackPolicy.isCustomCurve(intArrayOf(0, 0, 0, 0, 0), AudioFxPreset.FLAT))
        assertTrue(MusicPlaybackPolicy.isCustomCurve(intArrayOf(0, 0, 1, 0, 0), AudioFxPreset.FLAT))
        assertFalse(MusicPlaybackPolicy.isCustomCurve(intArrayOf(9, 5, -1, 0, 2), AudioFxPreset.BASS_BOOST))
    }

    @Test fun customBandLevelsMatchCurveExactlyForFiveBands() {
        val curve = intArrayOf(3, -4, 0, 7, -2)
        assertArrayEquals(
            shortArrayOf(300, -400, 0, 700, -200),
            MusicPlaybackPolicy.customBandLevelsMb(curve, 5, -1500, 1500),
        )
    }

    @Test fun customBandLevelsClampToDeviceRange() {
        val curve = intArrayOf(15, 15, 15, 15, 15)
        assertArrayEquals(
            shortArrayOf(300, 300, 300, 300, 300),
            MusicPlaybackPolicy.customBandLevelsMb(curve, 5, -300, 300),
        )
    }

    @Test fun customBandLevelsEmptyForZeroBands() {
        assertEquals(0, MusicPlaybackPolicy.customBandLevelsMb(intArrayOf(1, 2, 3, 4, 5), 0, -1500, 1500).size)
    }

    // --- Состояние и персистентный слой ---

    @Test fun sanitizePlaybackStateCleansEveryField() {
        val dirty = MusicPlaybackState(
            speed = 42f,
            eqCurveDb = intArrayOf(99, -99),
            virtualizerStrength = 5000,
            sleepTimerMinutes = -5,
        )
        val clean = MusicPlaybackPolicy.sanitizePlaybackState(dirty)
        assertEquals(1.5f, clean.speed)
        assertArrayEquals(intArrayOf(15, -15, 0, 0, 0), clean.eqCurveDb)
        assertEquals(1000, clean.virtualizerStrength)
        assertEquals(0, clean.sleepTimerMinutes)
    }

    private class FakePlaybackStorage(initial: MusicPlaybackState = MusicPlaybackState()) : MusicPlaybackStorage {
        var saved: MusicPlaybackState = initial
        var saveCount = 0
        override fun load(): MusicPlaybackState = saved
        override fun save(state: MusicPlaybackState) {
            saved = state
            saveCount++
        }
    }

    @Test fun playbackSettingsDefaultToNormalSpeed() {
        val settings = MusicPlaybackSettings(FakePlaybackStorage())
        assertEquals(MusicPlaybackState(), settings.state)
    }

    @Test fun setSpeedPersistsNearestOption() {
        val storage = FakePlaybackStorage()
        val settings = MusicPlaybackSettings(storage)
        settings.setSpeed(1.3f)
        assertEquals(1.25f, settings.state.speed)
        assertEquals(1.25f, storage.saved.speed)
        assertEquals(1, storage.saveCount)
    }

    @Test fun setEqCurveNullRestoresPresetMode() {
        val storage = FakePlaybackStorage()
        val settings = MusicPlaybackSettings(storage)
        settings.setEqCurve(intArrayOf(1, 2, 3, 4, 5))
        assertArrayEquals(intArrayOf(1, 2, 3, 4, 5), settings.state.eqCurveDb)
        settings.setEqCurve(null)
        assertNull(settings.state.eqCurveDb)
        assertNull(storage.saved.eqCurveDb)
    }

    @Test fun setSleepTimerPersistsAndClamps() {
        val settings = MusicPlaybackSettings(FakePlaybackStorage())
        settings.setSleepTimer(60)
        assertEquals(60, settings.state.sleepTimerMinutes)
        settings.setSleepTimer(-10)
        assertEquals(0, settings.state.sleepTimerMinutes)
    }

    @Test fun setVirtualizerClampsToHardwareScale() {
        val settings = MusicPlaybackSettings(FakePlaybackStorage())
        settings.setVirtualizer(4242)
        assertEquals(1000, settings.state.virtualizerStrength)
    }
}
