package ru.mars.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 36-C: the rule «which player controls are disabled without a track» lives in the
 * pure [MusicPlayerStatePolicy]; the view layer only applies it. These tests pin the
 * rule itself: every track-dependent control is disabled and dimmed at hasTrack=false
 * and fully restored at hasTrack=true, and the description carries the unavailable mark.
 */
class MusicPlayerStatePolicyTest {

    @Test fun everyTrackControlIsDisabledWithoutTrack() {
        MusicPlayerStatePolicy.TrackControl.entries.forEach { control ->
            assertFalse("$control must be disabled without a track",
                MusicPlayerStatePolicy.isControlEnabled(control, hasTrack = false))
        }
    }

    @Test fun everyTrackControlIsEnabledWithTrack() {
        MusicPlayerStatePolicy.TrackControl.entries.forEach { control ->
            assertTrue("$control must be enabled with a track",
                MusicPlayerStatePolicy.isControlEnabled(control, hasTrack = true))
        }
    }

    @Test fun disabledAlphaIsVisibleButDimmed() {
        assertEquals(0.4f, MusicPlayerStatePolicy.alpha(hasTrack = false), 0.0001f)
        assertEquals(1f, MusicPlayerStatePolicy.alpha(hasTrack = true), 0.0001f)
        assertEquals(MusicPlayerStatePolicy.DISABLED_ALPHA, MusicPlayerStatePolicy.alpha(hasTrack = false), 0.0001f)
    }

    @Test fun unavailableMarkIsAppendedOnlyWithoutTrack() {
        assertEquals("Пауза", MusicPlayerStatePolicy.contentDescription("Пауза", hasTrack = true))
        assertEquals(
            "Пауза${MusicPlayerStatePolicy.UNAVAILABLE_MARK}",
            MusicPlayerStatePolicy.contentDescription("Пауза", hasTrack = false),
        )
        assertTrue(MusicPlayerStatePolicy.contentDescription("Воспроизвести", hasTrack = false)
            .contains("недоступно"))
    }

    @Test fun allControlsCoverThePlayerSurfaceFromFrame07() {
        // Frame 07_music «Ничего не играет» counted 13 active controls; the enum must
        // cover every track-dependent one: transport (5), seek, shuffle/repeat (already
        // in the 5), volume, radio, lyrics, heart.
        val names = MusicPlayerStatePolicy.TrackControl.entries.map { it.name }
        listOf("PLAY_PAUSE", "PREV", "NEXT", "SEEK", "SHUFFLE", "REPEAT", "VOLUME", "RADIO", "LYRICS", "HEART")
            .forEach { assertTrue("missing $it", it in names)
        }
    }
}
