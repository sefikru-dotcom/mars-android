package ru.mars.network

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import ru.mars.network.repository.MusicRepository

/**
 * Парсер полной главной GET /api/home ([MusicRepository.getHomePage]) против
 * живого формата сервера: hero/folders/artists/recent/shelf.sections. Stub-сервер
 * поднимает реальный HTTP, чтобы пройти настоящий путь запроса OkHttp.
 */
class MusicHomePageRepositoryTest {

    private lateinit var server: MockWebServer

    @Before fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After fun tearDown() {
        server.shutdown()
    }

    private fun repo(): MusicRepository =
        MusicRepository(baseUrl = server.url("/music").toString())

    private val liveLikeJson = """
        {
          "success": true,
          "hero": {"id":"h1","title":"Hero","artist":"A","duration":"2:46","thumbnail":"/music/api/thumb?v=h1","album":{"name":"Al","browseId":"MPREb_x"}},
          "folders": [
            {"id":"quick_picks","title":"Быстрый микс","desc":"d","tag":"Микс дня","count":20,"cover":"/music/api/thumb?v=q","items":[
              {"id":"q1","title":"T1","artist":"Ar1","thumbnail":"/music/api/thumb?v=q1","duration":"--:--","album":{"name":"Al1","browseId":"MPREb_1"}},
              {"title":"no id row"}
            ]},
            {"id":"empty","title":"Пустая","items":[]}
          ],
          "artists": [
            {"name":"Miyagi & Эндшпиль","thumbnail":"/music/api/thumb?url=x"},
            {"name":"  "}
          ],
          "recent": [{"id":"r1","title":"Recent","artist":"Ar","duration":"3:24","thumbnail":"/music/api/thumb?v=r1","album":null}],
          "shelf": {"sections":[{"id":"continue","title":"Продолжить слушать","items":[{"id":"s1","title":"S","artist":"SA","duration":"1:00"}]}],"generatedAt":1},
          "sections": []
        }
    """.trimIndent()

    @Test
    fun `live home json parses all blocks`() {
        server.enqueue(MockResponse().setBody(liveLikeJson))
        val page = runBlocking { repo().getHomePage() }
        assertEquals("h1", page.hero?.id)
        assertEquals("MPREb_x", page.hero?.albumBrowseId)
        assertEquals(2, page.folders.size)
        assertEquals(listOf("q1"), page.folders[0].items.map { it.id }) // строка без id отброшена
        assertEquals(20, page.folders[0].count)
        assertEquals(listOf("Miyagi & Эндшпиль"), page.artists.map { it.name }) // пустое имя отброшено
        assertEquals(listOf("r1"), page.recent.map { it.id })
        assertEquals(listOf("continue"), page.shelves.map { it.id })
    }

    @Test
    fun `success false throws with server message`() {
        server.enqueue(MockResponse().setBody("""{"success":false,"error":"boom"}"""))
        val thrown = runCatching { runBlocking { repo().getHomePage() } }.exceptionOrNull()
        assertTrue(thrown != null)
        assertTrue(thrown!!.message!!.contains("boom"))
    }

    @Test
    fun `missing blocks become empty lists not crash`() {
        server.enqueue(MockResponse().setBody("""{"success":true}"""))
        val page = runBlocking { repo().getHomePage() }
        assertNull(page.hero)
        assertTrue(page.folders.isEmpty())
        assertTrue(page.artists.isEmpty())
        assertTrue(page.recent.isEmpty())
        assertTrue(page.shelves.isEmpty())
    }
}
