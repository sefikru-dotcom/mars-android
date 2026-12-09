package ru.mars.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mars.network.model.MusicFolder
import ru.mars.network.model.MusicHomePage
import ru.mars.network.model.MusicShelf
import ru.mars.network.model.MusicTrack

class MusicHomeTabPolicyTest {

    private fun track(id: String) = MusicTrack(id = id, title = "t$id", artist = "a")

    private fun folder(id: String, tracks: List<MusicTrack>) = MusicFolder(
        id = id, title = "Folder $id", items = tracks
    )

    private val page = MusicHomePage(
        hero = track("hero"),
        folders = listOf(
            folder("f1", listOf(track("a"), track("b"))),
            folder("empty", emptyList()),
            folder("f2", listOf(track("c"))),
        ),
        recent = (1..20).map { track("r$it") },
        shelves = listOf(
            MusicShelf("continue", "Продолжить слушать", listOf(track("s1"))),
            MusicShelf("empty_shelf", "Пустая", emptyList()),
        ),
    )

    @Test
    fun `carousel skips folders without tracks`() {
        val folders = MusicHomeTabPolicy.carouselFolders(page)
        assertEquals(listOf("f1", "f2"), folders.map { it.id })
    }

    @Test
    fun `recent is capped at RECENT_LIMIT`() {
        assertEquals(MusicHomeTabPolicy.RECENT_LIMIT, MusicHomeTabPolicy.recentTracks(page).size)
    }

    @Test
    fun `empty shelves are hidden`() {
        assertEquals(listOf("continue"), MusicHomeTabPolicy.visibleShelves(page).map { it.id })
    }

    @Test
    fun `home queue follows render order carousel then recent then shelves`() {
        val queue = MusicHomeTabPolicy.homePlaybackQueue(page)
        assertEquals(
            listOf("a", "b", "c") + (1..MusicHomeTabPolicy.RECENT_LIMIT).map { "r$it" } + listOf("s1"),
            queue.map { it.id },
        )
    }

    @Test
    fun `folder queue is the folder tracks`() {
        val f = MusicHomeTabPolicy.carouselFolders(page).first()
        assertEquals(listOf("a", "b"), MusicHomeTabPolicy.folderQueue(f).map { it.id })
    }

    @Test
    fun `home is empty only when carousel recent and shelves are all empty`() {
        assertTrue(MusicHomeTabPolicy.isHomeEmpty(MusicHomePage()))
        assertTrue(!MusicHomeTabPolicy.isHomeEmpty(page))
    }

    @Test
    fun `carousel index is clamped to size`() {
        assertEquals(0, MusicHomeTabPolicy.clampCarouselIndex(-5, 3))
        assertEquals(2, MusicHomeTabPolicy.clampCarouselIndex(99, 3))
        assertEquals(1, MusicHomeTabPolicy.clampCarouselIndex(1, 3))
        assertEquals(0, MusicHomeTabPolicy.clampCarouselIndex(5, 0))
    }

    @Test
    fun `nearest card index follows scroll position`() {
        // карточка 220dp, зазор 12dp, стартовый отступ 120dp; считаем в px при density 1
        val w = 220
        val gap = 12
        val off = 120
        val step = w + gap
        assertEquals(0, MusicHomeTabPolicy.nearestCardIndex(0, w, gap, off, 3))
        assertEquals(0, MusicHomeTabPolicy.nearestCardIndex(off + step / 2 - 1, w, gap, off, 3))
        assertEquals(1, MusicHomeTabPolicy.nearestCardIndex(off + step / 2, w, gap, off, 3))
        assertEquals(1, MusicHomeTabPolicy.nearestCardIndex(off + step + 10, w, gap, off, 3))
        assertEquals(2, MusicHomeTabPolicy.nearestCardIndex(off + 2 * step + 50, w, gap, off, 3))
    }

    @Test
    fun `nearest card index is clamped at both edges and empty carousel`() {
        assertEquals(0, MusicHomeTabPolicy.nearestCardIndex(-500, 220, 12, 120, 3))
        assertEquals(2, MusicHomeTabPolicy.nearestCardIndex(99999, 220, 12, 120, 3))
        assertEquals(0, MusicHomeTabPolicy.nearestCardIndex(500, 220, 12, 120, 0))
        assertEquals(0, MusicHomeTabPolicy.nearestCardIndex(500, 0, 0, 120, 3))
    }
}
