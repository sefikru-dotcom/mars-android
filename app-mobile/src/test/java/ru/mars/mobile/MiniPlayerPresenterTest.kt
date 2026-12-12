package ru.mars.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mars.network.model.MusicTrack

class MiniPlayerPresenterTest {
    private fun track(title: String, artist: String) =
        MusicTrack(id = "1", title = title, artist = artist)

    @Test fun noTrackHidesStrip() {
        val s = MiniPlayerPresenter.resolve(track = null, isPlaying = false)
        assertFalse(s.visible)
        assertEquals("", s.titleText)
        assertFalse(s.showPauseIcon)
        // Hidden strip keeps the idle action label («Воспроизвести») — the same voice
        // the music screen uses, straight from the shared MusicA11yPolicy.
        assertEquals(MusicA11yPolicy.ACTION_PLAY, s.statusLabel)
    }

    @Test fun hiddenStateIsSharedConstant() {
        assertEquals(MiniPlayerUiState.HIDDEN, MiniPlayerPresenter.resolve(null, true))
        assertFalse(MiniPlayerUiState.HIDDEN.visible)
    }

    @Test fun fullTrackFormatsTitleWithSeparator() {
        val s = MiniPlayerPresenter.resolve(track("Ночь", "Кино"), isPlaying = false)
        assertTrue(s.visible)
        assertEquals("Ночь · Кино", s.titleText)
    }

    @Test fun blankArtistFallsBackToTitleOnly() {
        assertEquals("Ночь", MiniPlayerPresenter.resolve(track("Ночь", "  "), false).titleText)
    }

    @Test fun blankTitleFallsBackToArtistOnly() {
        assertEquals("Кино", MiniPlayerPresenter.resolve(track("", "Кино"), false).titleText)
    }

    @Test fun bothBlankFallBackToUnknownTitle() {
        val s = MiniPlayerPresenter.resolve(track("   ", ""), false)
        assertTrue(s.visible)
        assertEquals(MiniPlayerPresenter.UNKNOWN_TITLE, s.titleText)
    }

    @Test fun partsAreTrimmedBeforeJoining() {
        assertEquals("Ночь · Кино", MiniPlayerPresenter.resolve(track(" Ночь ", "\tКино "), false).titleText)
    }

    // MUS-M1 parity: the play button's description is the ACTION the tap performs —
    // while playing it offers «Пауза», while paused «Воспроизвести» — resolved by the
    // shared MusicA11yPolicy, so the strip and the music screen never diverge.

    @Test fun playingTrackShowsPauseIconAndPauseAction() {
        val s = MiniPlayerPresenter.resolve(track("Ночь", "Кино"), isPlaying = true)
        assertTrue(s.showPauseIcon)
        assertEquals("Пауза", s.statusLabel)
        assertEquals(MusicA11yPolicy.playPauseAction(isPlaying = true), s.statusLabel)
    }

    @Test fun pausedTrackShowsPlayIconAndPlayAction() {
        val s = MiniPlayerPresenter.resolve(track("Ночь", "Кино"), isPlaying = false)
        assertFalse(s.showPauseIcon)
        assertEquals("Воспроизвести", s.statusLabel)
        assertEquals(MusicA11yPolicy.playPauseAction(isPlaying = false), s.statusLabel)
    }

    @Test fun formatTitleIsPureForRawInputs() {
        assertEquals("Неизвестный трек", MiniPlayerPresenter.formatTitle(null, null))
        assertEquals("a · b", MiniPlayerPresenter.formatTitle("a", "b"))
        assertEquals("b", MiniPlayerPresenter.formatTitle(null, "b"))
    }

    // --- wave31: полоса показывает ЧУЖОЕ воспроизведение (ноутбук) с пультом ----------

    private val laptopTrack = MusicTrack(id = "ZjGx-ayta6g", title = "Nothing Perfect", artist = "nimino")

    private fun remoteView(
        playing: Boolean = true,
        own: Boolean = false,
        track: MusicTrack? = laptopTrack,
        canTransfer: Boolean = true,
        volume: Double = 0.42,
    ) = RemoteSessionView(
        activeDeviceId = if (own) "phone-id" else "dev_laptop",
        activeDeviceName = if (own) "POCO F5" else "Office Ноутбук (Win11)",
        isOwnDeviceActive = own,
        track = track,
        isPlaying = playing,
        volume = volume,
        canTransferHere = canTransfer,
        hasRemotePlayback = track != null,
    )

    @Test fun nothingLocalAndNothingRemoteHidesStrip() {
        val s = MiniPlayerPresenter.resolveFor(RemoteSessionView(), localTrack = null, localIsPlaying = false)
        assertEquals(MiniPlayerUiState.HIDDEN, s)
    }

    @Test fun remotePlaybackWithSilentPhoneShowsTheLaptopTrackWithRemoteLabel() {
        // Главный дефект волны 31: на ноутбуке играет, на телефоне тихо — полосы не было вовсе.
        val s = MiniPlayerPresenter.resolveFor(remoteView(), localTrack = null, localIsPlaying = false)
        assertTrue(s.visible)
        assertEquals("Nothing Perfect · nimino", s.titleText)
        assertEquals("Играет на Office Ноутбук (Win11)", s.remoteLabel)
        assertTrue(s.isRemote)
        assertTrue(s.showPauseIcon)
        assertTrue(s.showListenHere)
        assertEquals(42, s.volumePercent)
    }

    @Test fun pausedRemoteShowsPlayIconAndPauseLabel() {
        val s = MiniPlayerPresenter.resolveFor(remoteView(playing = false), localTrack = null, localIsPlaying = false)
        assertFalse(s.showPauseIcon)
        assertEquals(MusicA11yPolicy.ACTION_PLAY, s.statusLabel)
        assertEquals("Пауза на Office Ноутбук (Win11)", s.remoteLabel)
        assertTrue(s.isRemote)
    }

    @Test fun remoteWithoutTransferOfferHasNoListenHereButton() {
        val s = MiniPlayerPresenter.resolveFor(
            remoteView(canTransfer = false),
            localTrack = null,
            localIsPlaying = false,
        )
        assertTrue(s.visible)
        assertFalse(s.showListenHere)
    }

    @Test fun localPlaybackWinsOverRemoteFrameAndKeepsLocalVolume() {
        // Локально играет — полоса обычная, даже если сервер сообщает о чужом треке.
        val s = MiniPlayerPresenter.resolveFor(
            remoteView(),
            localTrack = track("Ночь", "Кино"),
            localIsPlaying = true,
            localVolumePercent = 35,
        )
        assertTrue(s.visible)
        assertEquals("Ночь · Кино", s.titleText)
        assertEquals("", s.remoteLabel)
        assertFalse(s.isRemote)
        assertFalse(s.showListenHere)
        assertEquals(35, s.volumePercent)
        assertTrue(s.showPauseIcon)
    }

    @Test fun ownDeviceActiveFallsBackToLocalTrack() {
        val s = MiniPlayerPresenter.resolveFor(
            remoteView(own = true, canTransfer = false),
            localTrack = track("Ночь", "Кино"),
            localIsPlaying = false,
            localVolumePercent = 80,
        )
        assertFalse("своё устройство не рисует пульт", s.isRemote)
        assertEquals("", s.remoteLabel)
        assertEquals("Ночь · Кино", s.titleText)
        assertEquals(80, s.volumePercent)
    }

    @Test fun ownDeviceActiveWithNoLocalTrackHidesStrip() {
        val s = MiniPlayerPresenter.resolveFor(remoteView(own = true), localTrack = null, localIsPlaying = false)
        assertFalse(s.visible)
    }

    @Test fun remoteTrackWithBlankTitleFallsBackToUnknownTitle() {
        val s = MiniPlayerPresenter.resolveFor(
            remoteView(track = MusicTrack(id = "x", title = " ", artist = "")),
            localTrack = null,
            localIsPlaying = false,
        )
        assertEquals(MiniPlayerPresenter.UNKNOWN_TITLE, s.titleText)
    }

    @Test fun remoteVolumeIsClampedIntoSliderRange() {
        assertEquals(0, MiniPlayerPresenter.resolveFor(remoteView(volume = -1.0), null, false).volumePercent)
        assertEquals(100, MiniPlayerPresenter.resolveFor(remoteView(volume = 7.0), null, false).volumePercent)
    }

    @Test fun volumeConversionsRoundTrip() {
        assertEquals(42, MiniPlayerPresenter.percentOf(0.42))
        assertEquals(0.42f, MiniPlayerPresenter.volumeOf(42), 0.0001f)
        assertEquals(0, MiniPlayerPresenter.percentOf(-3.0))
        assertEquals(100, MiniPlayerPresenter.percentOf(3.0))
        assertEquals(0f, MiniPlayerPresenter.volumeOf(-20), 0f)
        assertEquals(1f, MiniPlayerPresenter.volumeOf(400), 0f)
    }

    // --- reveal/hide motion (fade+slide, pure JVM) ---

    @Test fun showMotionIsFadeSlideWithinCardExpandBudget() {
        val m = MiniPlayerPresenter.showMotion(reducedMotion = false)
        assertFalse(m.instant)
        assertEquals(MotionPolicy.durationFor(MotionCue.CARD_EXPAND, false), m.durationMs)
        assertTrue(m.durationMs in 1..200) // never heavier than base motion
        assertEquals(0f, m.alphaFrom, 0f)
        assertEquals(1f, m.alphaTo, 0f)
        assertEquals(6f, m.translationFromDp, 0f)
        assertEquals(0f, m.translationToDp, 0f)
    }

    @Test fun showMotionUnderReducedMotionIsInstantFinalState() {
        val m = MiniPlayerPresenter.showMotion(reducedMotion = true)
        assertEquals(0, m.durationMs)
        assertTrue(m.instant)
        // from == to == the final (fully visible, unshifted) state — no animator at all
        assertEquals(1f, m.alphaFrom, 0f)
        assertEquals(1f, m.alphaTo, 0f)
        assertEquals(0f, m.translationFromDp, 0f)
        assertEquals(0f, m.translationToDp, 0f)
    }

    @Test fun hideMotionMirrorsShowMotion() {
        val m = MiniPlayerPresenter.hideMotion(reducedMotion = false)
        assertFalse(m.instant)
        assertEquals(MiniPlayerPresenter.showMotion(reducedMotion = false).durationMs, m.durationMs)
        assertEquals(1f, m.alphaFrom, 0f)
        assertEquals(0f, m.alphaTo, 0f)
        assertEquals(0f, m.translationFromDp, 0f)
        assertEquals(6f, m.translationToDp, 0f)
    }

    @Test fun hideMotionUnderReducedMotionIsInstantHiddenState() {
        val m = MiniPlayerPresenter.hideMotion(reducedMotion = true)
        assertEquals(0, m.durationMs)
        assertTrue(m.instant)
        assertEquals(0f, m.alphaFrom, 0f)
        assertEquals(0f, m.alphaTo, 0f)
        assertEquals(6f, m.translationFromDp, 0f)
        assertEquals(6f, m.translationToDp, 0f)
    }

    @Test fun revealMotionTokensMatchTheCalmStance() {
        assertEquals(6f, MiniPlayerPresenter.REVEAL_SLIDE_DP, 0f)
        assertEquals(MarsMotion.baseMs, MiniPlayerPresenter.MAX_REVEAL_MS)
    }

    // --- intended-visibility action (mid-hide race) ---

    @Test fun trackArrivingMidHideRequestsRevealNotNone() {
        // The bug: while hiding, View.visibility is still VISIBLE, so a track arriving in
        // that window used to be dropped and the hide landed GONE on a live track.
        // Intent-based resolution must ask for a reveal (which cancels the in-flight hide).
        assertEquals(
            MiniPlayerAction.REVEAL,
            MiniPlayerPresenter.motionAction(intendedVisible = false, nextVisible = true),
        )
    }

    @Test fun trackGoingAwayRequestsHide() {
        assertEquals(
            MiniPlayerAction.HIDE,
            MiniPlayerPresenter.motionAction(intendedVisible = true, nextVisible = false),
        )
    }

    @Test fun unchangedVisibilityRequestsNoMotion() {
        // Status-only updates (play/pause) must never restart the reveal fade.
        assertEquals(MiniPlayerAction.NONE, MiniPlayerPresenter.motionAction(true, true))
        assertEquals(MiniPlayerAction.NONE, MiniPlayerPresenter.motionAction(false, false))
    }

    @Test fun repeatedTrackEventsAfterRevealStayMotionless() {
        // Two consecutive states with a live track: only the first animates.
        var intended = false
        val first = MiniPlayerPresenter.motionAction(intended, nextVisible = true)
        assertEquals(MiniPlayerAction.REVEAL, first)
        intended = true
        assertEquals(MiniPlayerAction.NONE, MiniPlayerPresenter.motionAction(intended, nextVisible = true))
    }

    @Test fun hideRevealHideSequenceAlternatesWithoutLosingTheTrack() {
        var intended = false
        // reveal
        assertEquals(MiniPlayerAction.REVEAL, MiniPlayerPresenter.motionAction(intended, true))
        intended = true
        // hide starts; view still VISIBLE but intent already false
        assertEquals(MiniPlayerAction.HIDE, MiniPlayerPresenter.motionAction(intended, false))
        intended = false
        // track returns INSIDE the hide window → must reveal again, not stall
        assertEquals(MiniPlayerAction.REVEAL, MiniPlayerPresenter.motionAction(intended, true))
    }

    // ─── Волна 40: обложка и лайк в полосе ────────────────────────────────────

    @Test fun artworkUrlIsTakenFromTrackThumbnail() {
        val t = MusicTrack(id = "1", title = "Ночь", artist = "Кино", thumbnail = "https://x/cover.jpg")
        assertEquals("https://x/cover.jpg", MiniPlayerPresenter.resolve(t, true).artworkUrl)
    }

    @Test fun blankThumbnailGivesNoArtwork() {
        val t = MusicTrack(id = "1", title = "Ночь", artist = "Кино", thumbnail = "   ")
        assertEquals(null, MiniPlayerPresenter.resolve(t, true).artworkUrl)
        assertEquals(null, MiniPlayerPresenter.resolve(null, true).artworkUrl)
    }

    @Test fun trackIdIsCarriedForFavoritesToggle() {
        // Полоса зовёт лайк по id: без него сердечко не знает, что переключать.
        val t = MusicTrack(id = "abc", title = "Ночь", artist = "Кино")
        assertEquals("abc", MiniPlayerPresenter.resolve(t, true).trackId)
        assertEquals(null, MiniPlayerUiState.HIDDEN.trackId)
    }

    @Test fun remoteStateCarriesArtworkAndTrackIdOfRemoteTrack() {
        val remote = MusicTrack(id = "r1", title = "Трек ноутбука", artist = "X", thumbnail = "https://x/r.jpg")
        val view = RemoteSessionView(
            activeDeviceId = "laptop",
            activeDeviceName = "Office Ноутбук",
            isOwnDeviceActive = false,
            track = remote,
            isPlaying = true,
            hasRemotePlayback = true,
        )
        val state = MiniPlayerPresenter.resolveFor(view, localTrack = null, localIsPlaying = false)
        assertEquals("https://x/r.jpg", state.artworkUrl)
        assertEquals("r1", state.trackId)
    }

    @Test fun percentOfClampsOutOfRangeVolumes() {
        assertEquals(100, MiniPlayerPresenter.percentOf(1.0))
        assertEquals(0, MiniPlayerPresenter.percentOf(0.0))
        assertEquals(100, MiniPlayerPresenter.percentOf(2.5))
        assertEquals(0, MiniPlayerPresenter.percentOf(-1.0))
        assertEquals(80, MiniPlayerPresenter.percentOf(0.8))
    }

    // Прогресс трека в мини-плеере (волна 41): вместо шкалы громкости полоса показывает
    // позицию трека. Длительность 0 — перематывать некуда, ползунок неактивен.

    @Test fun positionPercentIsZeroWhenDurationUnknown() {
        assertEquals(0, MiniPlayerPresenter.percentOfMs(positionMs = 30_000, durationMs = 0))
        assertEquals(0, MiniPlayerPresenter.percentOfMs(positionMs = 30_000, durationMs = -5))
    }

    @Test fun positionPercentMapsPositionOntoDuration() {
        assertEquals(0, MiniPlayerPresenter.percentOfMs(0, 200_000))
        assertEquals(50, MiniPlayerPresenter.percentOfMs(100_000, 200_000))
        assertEquals(100, MiniPlayerPresenter.percentOfMs(200_000, 200_000))
    }

    @Test fun positionPercentClampsOverrunAndNegative() {
        // Плеер может отчитаться позицией за концом трека — ползунок не должен уехать за 100.
        assertEquals(100, MiniPlayerPresenter.percentOfMs(500_000, 200_000))
        assertEquals(0, MiniPlayerPresenter.percentOfMs(-1_000, 200_000))
    }

    @Test fun localTrackCarriesSeekableProgress() {
        val s = MiniPlayerPresenter.resolve(
            track("Ночь", "Кино"),
            isPlaying = true,
            positionMs = 60_000,
            durationMs = 240_000,
        )
        assertTrue(s.seekable)
        assertEquals(25, s.positionPercent)
    }

    @Test fun localTrackWithUnknownDurationIsNotSeekable() {
        val s = MiniPlayerPresenter.resolve(track("Ночь", "Кино"), isPlaying = true)
        assertFalse(s.seekable)
        assertEquals(0, s.positionPercent)
    }

    @Test fun remoteViewCarriesDurationForTheSlider() {
        val remote = MusicTrack(id = "r1", title = "R", artist = "A")
        val view = RemoteSessionView(
            activeDeviceId = "laptop",
            activeDeviceName = "Ноут",
            isOwnDeviceActive = false,
            track = remote,
            isPlaying = true,
            hasRemotePlayback = true,
            positionSeconds = 30.0,
            durationSeconds = 120.0,
        )
        val state = MiniPlayerPresenter.resolveFor(view, localTrack = null, localIsPlaying = false)
        assertTrue(state.seekable)
        assertEquals(25, state.positionPercent)
    }

    @Test fun durationMsConversionHandlesZeroAndNegatives() {
        assertEquals(0, MiniPlayerPresenter.durationMsOf(0.0))
        assertEquals(0, MiniPlayerPresenter.durationMsOf(-10.0))
        assertEquals(200_000, MiniPlayerPresenter.durationMsOf(200.0))
    }
}
