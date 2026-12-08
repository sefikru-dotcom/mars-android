package ru.mars.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mars.network.model.MusicTrack

/** JVM-тесты ergonomics wave 24 виток 3: схлопывание шапки и набор действий трека. */
class MusicWave24ErgonomicsTest {

    private fun track(id: String) = MusicTrack(id, "T$id", "A$id")

    // --- MusicScrollPolicy: схлопывание шапки ---

    @Test
    fun headerStaysPutBeforeCollapseRange() {
        val c = MusicScrollPolicy.collapseFor(scrollYPx = 0, density = 2.75f)
        assertEquals(0f, c.translationYPx, 0.001f)
        assertEquals(0f, c.scrimAlpha, 0.001f)
    }

    @Test
    fun headerSlidesUpLinearlyWithinRange() {
        val density = 2.75f
        val range = MusicScrollPolicy.COLLAPSE_RANGE_DP * density
        val half = (range / 2).toInt()
        val c = MusicScrollPolicy.collapseFor(half, density)
        assertEquals(-half.toFloat(), c.translationYPx, 1f)
        assertEquals(0.5f, c.scrimAlpha, 0.01f)
    }

    @Test
    fun headerFullyCollapsedBeyondRange() {
        val density = 2.75f
        val beyond = (MusicScrollPolicy.COLLAPSE_RANGE_DP * density * 3).toInt()
        val c = MusicScrollPolicy.collapseFor(beyond, density)
        assertEquals(-(MusicScrollPolicy.COLLAPSE_RANGE_DP * density), c.translationYPx, 1f)
        assertEquals(1f, c.scrimAlpha, 0.001f)
    }

    @Test
    fun negativeScrollTreatedAsTop() {
        val c = MusicScrollPolicy.collapseFor(-50, 2.75f)
        assertEquals(0f, c.translationYPx, 0.001f)
    }

    // --- TrackActionsPolicy: набор действий ---

    @Test
    fun actionsOrderIsPlayQueueRadioFavoriteLyricsArtistPlaylist() {
        val labels = TrackActionsPolicy.actionsFor(
            track("x"), isFavorite = false, isCurrent = false, isPlaying = false,
        ).map { it.label }
        assertEquals(
            listOf("Играть сейчас", "В очередь", "Радио по треку", "В избранное", "Текст песни", "К исполнителю", "Добавить в плейлист"),
            labels,
        )
    }

    @Test
    fun favoriteActionFlipsWhenAlreadyFavorite() {
        val labels = TrackActionsPolicy.actionsFor(
            track("x"), isFavorite = true, isCurrent = false, isPlaying = false,
        ).map { it.label }
        assertTrue(labels.contains("Убрать из избранного"))
    }

    @Test
    fun playActionBecomesPauseForCurrentPlayingTrack() {
        val labels = TrackActionsPolicy.actionsFor(
            track("x"), isFavorite = false, isCurrent = true, isPlaying = true,
        ).map { it.label }
        assertEquals("Пауза", labels.first())
    }

    @Test
    fun alwaysSevenActions() {
        val n = TrackActionsPolicy.actionsFor(
            track("x"), isFavorite = true, isCurrent = true, isPlaying = false,
        ).size
        assertEquals(7, n)
    }
}
