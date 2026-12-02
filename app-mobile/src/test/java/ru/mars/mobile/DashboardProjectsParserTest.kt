package ru.mars.mobile

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Тесты разбора проектов из дашборда ([DashboardProjectsParser]) и решения секции
 * ([ProjectsListPolicy]).
 *
 * Жалоба владельца: «во вкладке проекты должны отображаться реальные проекты,
 * которые видны в веб-версии». Гарантии:
 *  - источник — тот же `/dashboard/api/metrics` (prod.services + nfc), а не пустой
 *    реестр агентских каталогов;
 *  - состав, имена и ссылки совпадают с дашбордом;
 *  - сбой/битый ответ не выдумывает проекты: снимок или честный фолбэк с бейджем.
 */
class DashboardProjectsParserTest {

    private fun metrics(): JSONObject = JSONObject(
        """
        {
          "prod": {
            "services": [
              {"name":"kvartal","title":"Квартал","desc":"Гео-игра","url":"https://kvartalpro.ru/",
               "state":"active","uptime":"5 д","restarts":0,"http":"200"},
              {"name":"izi-staff","title":"Изи-Стафф","desc":"Доска вакансий","url":"https://izi-staff.ru/",
               "state":"inactive","uptime":"","restarts":3,"http":"502"}
            ]
          },
          "nfc": [
            {"key":"savanna","title":"Саванна Кофе","desc":"NFC-витрина",
             "client_url":"https://savanna.marscore.ru/","admin_url":"https://savanna.marscore.ru/admin/",
             "unit":"savanna-api.service","counters":[["Пожеланий",1],["Новостей",2]],
             "state":"active","client_http":"200","admin_http":"200","ok":true}
          ]
        }
        """.trimIndent(),
    )

    @Test
    fun `services and nfc projects are both parsed`() {
        val projects = DashboardProjectsParser.parse(metrics())
        assertEquals(3, projects.size)
        assertEquals(listOf("Квартал", "Изи-Стафф", "Саванна Кофе"), projects.map { it.title })
        assertEquals(ProjectGroup.SERVICE, projects[0].group)
        assertEquals(ProjectGroup.NFC, projects[2].group)
    }

    @Test
    fun `client and admin addresses survive the parse`() {
        val savanna = DashboardProjectsParser.parse(metrics()).last()
        assertEquals("https://savanna.marscore.ru/", savanna.clientUrl)
        assertEquals("https://savanna.marscore.ru/admin/", savanna.adminUrl)
        assertTrue(savanna.hasClient)
        assertTrue(savanna.hasAdmin)
    }

    @Test
    fun `health reflects service state and http code`() {
        val projects = DashboardProjectsParser.parse(metrics())
        assertTrue("active + 200", projects[0].healthy)
        assertFalse("inactive + 502", projects[1].healthy)
        assertEquals("Работает", projects[0].stateLabel)
        assertEquals("Остановлен", projects[1].stateLabel)
    }

    @Test
    fun `nfc counters become readable details`() {
        val savanna = DashboardProjectsParser.parse(metrics()).last()
        assertTrue(savanna.details.any { it.contains("Пожеланий: 1") })
        assertTrue(savanna.details.any { it.contains("Новостей: 2") })
    }

    @Test
    fun `broken response yields no invented projects`() {
        assertTrue(DashboardProjectsParser.parse(JSONObject("{}")).isEmpty())
        assertTrue(DashboardProjectsParser.parse(JSONObject("""{"prod":[]}""")).isEmpty())
    }

    @Test
    fun `a project without a title is skipped rather than shown blank`() {
        val json = JSONObject("""{"prod":{"services":[{"name":"x"},{"title":"Живой","state":"active"}]}}""")
        val projects = DashboardProjectsParser.parse(json)
        assertEquals(1, projects.size)
        assertEquals("Живой", projects.single().title)
    }

    // --- политика выбора источника ------------------------------------------------

    private fun entry(title: String) = DashboardProject(
        key = title,
        title = title,
        description = "desc",
        clientUrl = "https://$title/",
        adminUrl = "",
        state = "active",
        healthy = true,
        stateLabel = "Работает",
        details = emptyList(),
        group = ProjectGroup.SERVICE,
    )

    @Test
    fun `live projects win and keep their addresses`() {
        val decision = ProjectsListPolicy.decide(
            projects = listOf(entry("kvartal")),
            savedAtMs = null,
            nowMs = 1_700_000_000_000L,
            staticProjects = MarsProjects.all,
        )
        assertEquals(ProjectsListSource.SERVER, decision.source)
        assertEquals(ProjectsListPolicy.BADGE_LIVE, decision.badgeText)
        assertEquals("https://kvartal/", decision.cards.single().url)
    }

    @Test
    fun `empty live list is an honest empty state`() {
        val decision = ProjectsListPolicy.decide(
            projects = emptyList(),
            savedAtMs = null,
            nowMs = 1_700_000_000_000L,
            staticProjects = MarsProjects.all,
        )
        assertEquals(ProjectsListSource.SERVER, decision.source)
        assertTrue(decision.cards.isEmpty())
        assertEquals(ProjectsListPolicy.BADGE_EMPTY, decision.badgeText)
    }

    @Test
    fun `snapshot is used when the network failed`() {
        val savedAt = 1_700_000_000_000L - 5 * 60_000L
        val decision = ProjectsListPolicy.decide(
            projects = null,
            savedAtMs = savedAt,
            nowMs = 1_700_000_000_000L,
            staticProjects = MarsProjects.all,
            cachedProjects = listOf(entry("kvartal")),
        )
        assertEquals(ProjectsListSource.CACHE, decision.source)
        assertTrue(decision.badgeText.startsWith(OfflineCacheUiPolicy.BADGE_PREFIX))
    }

    @Test
    fun `bundled list is the last resort and is marked as stale`() {
        val decision = ProjectsListPolicy.decide(
            projects = null,
            savedAtMs = null,
            nowMs = 1_700_000_000_000L,
            staticProjects = MarsProjects.all,
        )
        assertEquals(ProjectsListSource.STATIC, decision.source)
        assertEquals(MarsProjects.all, decision.cards)
        assertEquals(ProjectsListPolicy.BADGE_STATIC, decision.badgeText)
        assertEquals(ProjectsListTone.WARNING, decision.tone)
    }

    @Test
    fun `bundled fallback lists the real projects instead of the old stub`() {
        val names = MarsProjects.all.map { it.name }
        assertTrue("Изи-Стафф", names.contains("Изи-Стафф"))
        assertTrue("Оранжевое облако", names.contains("Оранжевое облако"))
        assertTrue("Квартал", names.contains("Квартал"))
        assertFalse("легаси-строка про хост убрана", names.any { it.contains("Хост", ignoreCase = true) })
        assertEquals("Квартал", MarsProjects.all.first().name)
    }
}
