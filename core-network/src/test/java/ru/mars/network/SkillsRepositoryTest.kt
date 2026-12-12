package ru.mars.network

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mars.network.model.ConsumedDeviceCredential
import ru.mars.network.model.SkillDetail
import ru.mars.network.model.SkillItem
import ru.mars.network.repository.SkillCatalogOutcome
import ru.mars.network.repository.SkillsRepository

class SkillsRepositoryTest {
    private val credential = ConsumedDeviceCredential("token", "Bearer", "device", emptyList(), 1)

    /** Real GET /api/skills payload shape: `skills[]` of `{name, description, category}`. */
    private val realPayload = """
        {
          "skills": [
            {"name": "mars-toolkit", "description": "RAG-память и карта кода", "category": "devops"},
            {"name": "weather-stavropol", "description": "Погода Ставрополя", "category": "productivity"}
          ]
        }
    """.trimIndent()

    @Test
    fun loadsSkillCatalogWithBearerToken() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(realPayload))
            val result = SkillsRepository().getSkills(server.url("/").toString(), credential)

            val request = server.takeRequest()
            assertEquals("GET", request.method)
            assertEquals("/api/skills", request.path)
            assertEquals("Bearer token", request.getHeader("Authorization"))

            assertEquals(
                listOf(
                    SkillItem("mars-toolkit", "RAG-память и карта кода", "devops"),
                    SkillItem("weather-stavropol", "Погода Ставрополя", "productivity"),
                ),
                result,
            )
        }
    }

    @Test
    fun categoryFilterBecomesQueryParameter() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"skills":[]}"""))
            SkillsRepository().getSkills(server.url("/").toString(), credential, category = "devops")
            assertEquals("/api/skills?category=devops", server.takeRequest().path)
        }
    }

    @Test
    fun loadsSkillContentByName() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"name":"mars-toolkit","content":"# SKILL.md body"}"""))
            val result = SkillsRepository().getSkillContent(server.url("/").toString(), credential, "mars-toolkit")

            val request = server.takeRequest()
            assertEquals("GET", request.method)
            assertEquals("/api/skills/content?name=mars-toolkit", request.path)
            assertEquals("Bearer token", request.getHeader("Authorization"))
            assertEquals(SkillDetail("mars-toolkit", "# SKILL.md body"), result)
        }
    }

    @Test
    fun blankSkillNameNeverHitsNetwork() = runBlocking {
        MockWebServer().use { server ->
            assertNull(SkillsRepository().getSkillContent(server.url("/").toString(), credential, "  "))
            assertEquals(0, server.requestCount)
        }
    }

    @Test
    fun httpFailuresMapToEmptyCatalogAndNullDetail() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(500).setBody("boom"))
            server.enqueue(MockResponse().setResponseCode(404).setBody("nope"))
            val repo = SkillsRepository()
            assertEquals(emptyList<SkillItem>(), repo.getSkills(server.url("/").toString(), credential))
            assertNull(repo.getSkillContent(server.url("/").toString(), credential, "mars-toolkit"))
        }
    }

    /**
     * Каталог скиллов различает ТРИ исхода, а не два.
     *
     * `getSkills` на сбой сети возвращает пустой список — по контракту, без
     * исключения. Экран из этого делал один текст «каталог пуст ИЛИ недоступен»,
     * то есть не мог сказать, нужен ли повтор запроса или каталог действительно
     * пуст. Лечение и диагностика у этих состояний противоположны.
     */
    @Test
    fun loadCatalogReportsFailureSeparatelyFromEmpty() = runBlocking {
        MockWebServer().use { server ->
            val repo = SkillsRepository()

            // 1. Успешный ответ с пустым каталогом — это НЕ неудача.
            server.enqueue(MockResponse().setBody("""{"skills":[]}"""))
            val empty = repo.loadCatalog(server.url("/").toString(), credential)
            assertTrue("Пустой каталог — успех", empty is SkillCatalogOutcome.Loaded)
            assertTrue((empty as SkillCatalogOutcome.Loaded).skills.isEmpty())

            // 2. HTTP 500 — неудача.
            server.enqueue(MockResponse().setResponseCode(500).setBody("boom"))
            assertTrue(
                "Серверная ошибка обязана быть неудачей",
                repo.loadCatalog(server.url("/").toString(), credential) is SkillCatalogOutcome.Failed,
            )

            // 3. Нет сети: соединение отклонено.
            server.shutdown()
            assertTrue(
                "Транспортный сбой обязан быть неудачей",
                repo.loadCatalog(server.url("/").toString(), credential) is SkillCatalogOutcome.Failed,
            )
        }
    }

    /** Нормальный каталог через [SkillsRepository.loadCatalog] отдаёт те же скиллы. */
    @Test
    fun loadCatalogReturnsSkills() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(realPayload))
            val outcome = SkillsRepository().loadCatalog(server.url("/").toString(), credential)
            assertTrue(outcome is SkillCatalogOutcome.Loaded)
            assertEquals(
                listOf("mars-toolkit", "weather-stavropol"),
                (outcome as SkillCatalogOutcome.Loaded).skills.map { it.name },
            )
        }
    }

    @Test
    fun parseSkillsSkipsBrokenEntriesAndDefaultsMetadata() {
        val parsed = SkillsRepository().parseSkills(
            """{"skills":[{"name":"a"},{"description":"no-name"},{"name":"  "},"junk",{"name":"b","category":"devops"}]}"""
        )
        assertEquals(listOf(SkillItem("a"), SkillItem("b", "", "devops")), parsed)
    }

    @Test
    fun parseSkillsRejectsGarbage() {
        val repo = SkillsRepository()
        assertEquals(emptyList<SkillItem>(), repo.parseSkills("not json"))
        assertEquals(emptyList<SkillItem>(), repo.parseSkills(""))
        assertEquals(emptyList<SkillItem>(), repo.parseSkills("""{"other":1}"""))
    }

    @Test
    fun parseSkillDetailRequiresName() {
        val repo = SkillsRepository()
        assertEquals(SkillDetail("x", "body"), repo.parseSkillDetail("""{"name":"x","content":"body"}"""))
        assertEquals(SkillDetail("x", ""), repo.parseSkillDetail("""{"name":"x"}"""))
        assertNull(repo.parseSkillDetail("""{"content":"body"}"""))
        assertNull(repo.parseSkillDetail("not json"))
        assertNull(repo.parseSkillDetail(""))
    }
}
