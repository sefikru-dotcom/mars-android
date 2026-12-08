package ru.mars.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mars.network.model.MusicArtistChip
import ru.mars.network.model.MusicFolder
import ru.mars.network.model.MusicHome
import ru.mars.network.model.MusicShelf
import ru.mars.network.model.MusicTrack

/**
 * Контракты персональной ленты «Для тебя» (MUS-HOME): пустые полки не рендерятся,
 * порядок сервера сохраняется, очередь воспроизведения — плоская конкатенация видимых.
 * Wave 24 добавляет контракты главного экрана: hero, карусели миксов/исполнителей/
 * «недавно слушали» и сквозная очередь главной страницы.
 */
class MusicHomePolicyTest {

    private fun track(id: String) = MusicTrack(id, "T$id", "A$id")

    @Test
    fun emptyFeedIsReportedEmpty() {
        assertTrue(MusicHomePolicy.isFeedEmpty(emptyList()))
        assertTrue(
            MusicHomePolicy.isFeedEmpty(
                listOf(
                    MusicShelf("continue", "Продолжить слушать", emptyList()),
                    MusicShelf("new", "Новинки", emptyList()),
                ),
            ),
        )
    }

    @Test
    fun visibleShelvesSkipEmptyAndPreserveServerOrder() {
        val shelves = listOf(
            MusicShelf("continue", "Продолжить слушать", emptyList()),
            MusicShelf("new", "Новинки", listOf(track("n1"))),
            MusicShelf("for_you", "Для тебя", emptyList()),
            MusicShelf("similar", "Похожие на «Song»", listOf(track("s1"), track("s2"))),
        )
        assertEquals(listOf("new", "similar"), MusicHomePolicy.visibleShelves(shelves).map { it.id })
    }

    @Test
    fun playbackQueueConcatenatesVisibleShelvesInRenderOrder() {
        val shelves = listOf(
            MusicShelf("continue", "Продолжить слушать", listOf(track("c1"))),
            MusicShelf("new", "Новинки", emptyList()),
            MusicShelf("similar", "Похожие на «Song»", listOf(track("s1"))),
        )
        assertEquals(listOf("c1", "s1"), MusicHomePolicy.playbackQueue(shelves).map { it.id })
    }

    @Test
    fun isFeedEmptyFalseWhenAnyShelfHasTracks() {
        assertFalse(
            MusicHomePolicy.isFeedEmpty(
                listOf(MusicShelf("new", "Новинки", listOf(track("n1")))),
            ),
        )
    }

    // ------------------------------------------------------------------
    // Wave 24: главный экран (hero + карусели + сквозная очередь)
    // ------------------------------------------------------------------

    @Test
    fun foldersDeduplicateById() {
        val f1 = MusicFolder(id = "quick_picks", title = "Быстрый микс")
        val f1dup = MusicFolder(id = "quick_picks", title = "Быстрый микс (дубль)")
        val f2 = MusicFolder(id = "top_hits", title = "Топ-100")
        assertEquals(listOf(f1, f2), MusicHomePolicy.visibleFolders(listOf(f1, f1dup, f2)))
    }

    @Test
    fun artistsDeduplicateByNameCaseInsensitive() {
        val a1 = MusicArtistChip(name = "Miyagi")
        val a2 = MusicArtistChip(name = "miyagi")
        val a3 = MusicArtistChip(name = "JANAGA")
        assertEquals(listOf(a1, a3), MusicHomePolicy.visibleArtists(listOf(a1, a2, a3)))
    }

    @Test
    fun recentDeduplicatesByTrackId() {
        val r = MusicHomePolicy.visibleRecent(listOf(track("x"), track("x"), track("y")))
        assertEquals(listOf("x", "y"), r.map { it.id })
    }

    @Test
    fun homeQueueIsHeroThenRecentThenShelvesWithoutDuplicates() {
        val page = MusicHome(
            hero = track("hero"),
            recent = listOf(track("r1"), track("a")), // «a» дублируется с полкой — уйдёт из recent
            shelves = listOf(
                MusicShelf("continue", "Продолжить слушать", listOf(track("a"), track("b"))),
                MusicShelf("for_you", "Для тебя", listOf(track("c"))),
            ),
        )
        assertEquals(listOf("hero", "r1", "a", "b", "c"), MusicHomePolicy.homePlaybackQueue(page).map { it.id })
    }

    @Test
    fun heroIsNullWhenServerSentNone() {
        assertNull(MusicHomePolicy.visibleHero(MusicHome()))
    }
}
