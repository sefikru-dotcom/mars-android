package ru.mars.network

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mars.network.repository.MusicRepository

/**
 * Контракт [MusicRepository.getHomePage] (wave 24): полный разбор ответа
 * GET /api/home — hero, folders, artists, recent, shelf.sections. Тесты гоняются
 * против живого формата ответа mars-music (тот же JSON, что отдаёт сервер).
 */
class MusicHomePageRepositoryTest {

    private fun repo(server: MockWebServer) =
        MusicRepository(server.url("/music").toString().removeSuffix("/"))

    private fun trackJson(id: String) =
        """{"id":"$id","title":"Song $id","artist":"Artist $id","duration":"3:24","thumbnail":"/music/api/thumb?v=$id"}"""

    @Test
    fun homePageParsesAllBlocksOfLiveResponse() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse().setBody(
                    """{"success":true,
                       |"hero":{"id":"h1","title":"Hero Song","artist":"Hero Artist","duration":"3:08","thumbnail":"/music/api/thumb?v=h1"},
                       |"folders":[{"id":"quick_picks","title":"Быстрый микс","desc":"Свежие треки","tag":"Микс дня","count":20,"cover":"/music/api/thumb?v=q1"}],
                       |"artists":[{"name":"Miyagi & Эндшпиль","thumbnail":"/music/api/thumb?url=x"}],
                       |"recent":[${trackJson("r1")},${trackJson("r2")}],
                       |"shelf":{"sections":[{"id":"continue","title":"Продолжить слушать","items":[${trackJson("c1")}]}],"generatedAt":1796711654}}"""
                        .trimMargin().replace("\n", ""),
                ),
            )
            val page = repo(server).getHomePage()
            assertEquals("/music/api/home", server.takeRequest().path)

            assertNotNull(page.hero)
            assertEquals("h1", page.hero!!.id)
            assertEquals("Hero Song", page.hero!!.title)

            assertEquals(1, page.folders.size)
            assertEquals("quick_picks", page.folders[0].id)
            assertEquals("Микс дня", page.folders[0].tag)
            assertEquals(20, page.folders[0].count)

            assertEquals(1, page.artists.size)
            assertEquals("Miyagi & Эндшпиль", page.artists[0].name)

            assertEquals(listOf("r1", "r2"), page.recent.map { it.id })
            assertEquals(listOf("continue"), page.shelves.map { it.id })
            assertEquals(listOf("c1"), page.shelves[0].items.map { it.id })
        }
    }

    @Test
    fun homePageToleratesMissingNewBlocks() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse().setBody(
                    """{"success":true,"shelf":{"sections":[{"id":"new","title":"Новинки","items":[${trackJson("n1")}]}]}}""",
                ),
            )
            val page = repo(server).getHomePage()
            assertEquals(null, page.hero)
            assertTrue(page.folders.isEmpty())
            assertTrue(page.artists.isEmpty())
            assertTrue(page.recent.isEmpty())
            assertEquals(listOf("new"), page.shelves.map { it.id })
        }
    }

    @Test
    fun homePageSkipsFolderWithoutIdAndArtistWithoutName() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse().setBody(
                    """{"success":true,"folders":[{"title":"Без id"},{"id":"ok","title":"Микс"}],
                       |"artists":[{"thumbnail":"x"},{"name":"JANAGA"}],"sections":[]}"""
                        .trimMargin().replace("\n", ""),
                ),
            )
            val page = repo(server).getHomePage()
            assertEquals(listOf("ok"), page.folders.map { it.id })
            assertEquals(listOf("JANAGA"), page.artists.map { it.name })
        }
    }

    @Test
    fun homePageThrowsOnSuccessFalse() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"success":false,"error":"boom"}"""))
            val thrown = runCatching { repo(server).getHomePage() }.exceptionOrNull()
            assertNotNull(thrown)
            assertTrue(thrown!!.message!!.contains("boom"))
        }
    }
}
