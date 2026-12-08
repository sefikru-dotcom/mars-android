package ru.mars.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * Поведение хаба «Проекты» на JVM-модели: видимость каталога, поиск, фильтры,
 * сводка и закрепление. Экран только рисует решения этой политики, поэтому
 * контракт закреплён здесь, а не в чтении разметки.
 */
class ProjectsHubPolicyTest {

    private fun project(
        key: String,
        title: String,
        group: ProjectGroup = ProjectGroup.SERVICE,
        healthy: Boolean = true,
        state: String = "active",
        description: String = "",
        details: List<String> = emptyList(),
        clientUrl: String = "",
        adminUrl: String = "",
    ) = DashboardProject(
        key = key,
        title = title,
        description = description,
        clientUrl = clientUrl,
        adminUrl = adminUrl,
        state = state,
        healthy = healthy,
        stateLabel = if (healthy) "Работает" else "Остановлен",
        details = details,
        group = group,
    )

    private val kvartal = project("kvartal", "Квартал", description = "Гео-игра", clientUrl = "https://kvartalpro.ru/")
    private val alpen = project("alpen", "Альпен", description = "Караоке-баттл", clientUrl = "https://alpenhall.ru/")
    private val quiz = project("quiz", "Квиз-Дуэль", healthy = false, state = "failed", details = listOf("HTTP 502"))
    private val savanna = project("savanna", "Саванна Кофе", group = ProjectGroup.NFC, adminUrl = "https://nfc-metka.ru/admin.html")
    private val drive = project("drive", "Запись на вождение", group = ProjectGroup.NFC, healthy = false, state = "inactive")

    private val all = listOf(kvartal, alpen, quiz, savanna, drive)

    // --- Вкладки и фильтры -------------------------------------------------------------

    @Test
    fun `tabs are overview projects and infra in product order`() {
        assertEquals(
            listOf(ProjectsTab.OVERVIEW, ProjectsTab.PROJECTS, ProjectsTab.INFRA),
            ProjectsHubPolicy.tabs,
        )
        assertEquals(listOf("Обзор", "Проекты", "Инфраструктура"), ProjectsHubPolicy.tabs.map { it.label })
    }

    @Test
    fun `all filter keeps every project`() {
        val visible = ProjectsHubPolicy.visibleProjects(all, ProjectsCatalogState())
        assertEquals(5, visible.size)
    }

    @Test
    fun `attention filter keeps only unhealthy projects`() {
        val visible = ProjectsHubPolicy.visibleProjects(all, ProjectsCatalogState(filter = ProjectsFilter.ATTENTION))
        // Проблемные первыми, внутри — по названию: «Запись на вождение», «Квиз-Дуэль».
        assertEquals(listOf("drive", "quiz"), visible.map { it.key })
    }

    @Test
    fun `group filters split services and nfc`() {
        val services = ProjectsHubPolicy.visibleProjects(all, ProjectsCatalogState(filter = ProjectsFilter.SERVICES))
        val nfc = ProjectsHubPolicy.visibleProjects(all, ProjectsCatalogState(filter = ProjectsFilter.NFC))
        assertEquals(listOf("quiz", "alpen", "kvartal"), services.map { it.key })
        assertEquals(listOf("drive", "savanna"), nfc.map { it.key })
    }

    @Test
    fun `filter label is shown on every chip`() {
        assertEquals(listOf("Все", "Внимание", "Сервисы", "NFC"), ProjectsHubPolicy.filters.map { it.label })
    }

    // --- Поиск ---------------------------------------------------------------------------

    @Test
    fun `empty query matches everything and blank spaces are ignored`() {
        assertTrue(ProjectsHubPolicy.matchesQuery(kvartal, ""))
        assertTrue(ProjectsHubPolicy.matchesQuery(kvartal, "   "))
    }

    @Test
    fun `query matches title description key and group case-insensitively`() {
        assertTrue(ProjectsHubPolicy.matchesQuery(kvartal, "кварт"))
        assertTrue(ProjectsHubPolicy.matchesQuery(kvartal, "ГЕО"))
        assertTrue(ProjectsHubPolicy.matchesQuery(kvartal, "kvartal"))
        assertTrue(ProjectsHubPolicy.matchesQuery(savanna, "nfc"))
        assertFalse(ProjectsHubPolicy.matchesQuery(kvartal, "саванна"))
    }

    @Test
    fun `multi-word query requires every word`() {
        assertTrue(ProjectsHubPolicy.matchesQuery(kvartal, "квартал игра"))
        assertFalse(ProjectsHubPolicy.matchesQuery(kvartal, "квартал офлайн"))
    }

    @Test
    fun `search works inside a filter`() {
        val visible = ProjectsHubPolicy.visibleProjects(
            all,
            ProjectsCatalogState(query = "кофе", filter = ProjectsFilter.NFC),
        )
        assertEquals(listOf("savanna"), visible.map { it.key })
    }

    // --- Сортировка и закрепление ---------------------------------------------------------

    @Test
    fun `pinned projects go first then attention then title`() {
        val visible = ProjectsHubPolicy.visibleProjects(
            all,
            ProjectsCatalogState(pinned = setOf("savanna")),
        )
        // Закреплённая первой, затем проблемные по названию, затем здоровые по названию.
        assertEquals(listOf("savanna", "drive", "quiz", "alpen", "kvartal"), visible.map { it.key })
    }

    @Test
    fun `order is stable regardless of input order`() {
        val forward = ProjectsHubPolicy.visibleProjects(all, ProjectsCatalogState()).map { it.key }
        val reversed = ProjectsHubPolicy.visibleProjects(all.reversed(), ProjectsCatalogState()).map { it.key }
        assertEquals(forward, reversed)
    }

    @Test
    fun `toggle adds and removes pinned key`() {
        assertEquals(setOf("kvartal"), ProjectsHubPolicy.togglePinned(emptySet(), "kvartal"))
        assertEquals(emptySet<String>(), ProjectsHubPolicy.togglePinned(setOf("kvartal"), "kvartal"))
    }

    @Test
    fun `reconcile drops dead keys and returns null when nothing changes`() {
        assertNull(ProjectsHubPolicy.reconcilePinned(setOf("kvartal", "alpen"), all))
        assertEquals(setOf("kvartal"), ProjectsHubPolicy.reconcilePinned(setOf("kvartal", "gone"), all))
        assertEquals(emptySet<String>(), ProjectsHubPolicy.reconcilePinned(setOf("gone"), all))
    }

    // --- Сводка «Обзора» ------------------------------------------------------------------

    @Test
    fun `summary counts healthy attention and alerts`() {
        val summary = ProjectsHubPolicy.summary(all, listOf("диск 91%"))
        assertEquals(3, summary.healthy)
        assertEquals(5, summary.total)
        assertEquals(2, summary.attention)
        assertEquals(1, summary.alerts)
        assertEquals(ProjectsHealthSummary.Tone.WARNING, summary.tone)
        assertEquals("Работают: 3 из 5 · Внимание: 2 · Алертов: 1", summary.statusText())
    }

    @Test
    fun `summary is ok when everything is healthy`() {
        val summary = ProjectsHubPolicy.summary(listOf(kvartal, alpen), emptyList())
        assertEquals(ProjectsHealthSummary.Tone.OK, summary.tone)
        assertEquals("Работают: 2 из 2", summary.statusText())
    }

    @Test
    fun `empty catalog is not reported as healthy`() {
        val summary = ProjectsHubPolicy.summary(emptyList(), emptyList())
        assertEquals(ProjectsHealthSummary.Tone.EMPTY, summary.tone)
        assertEquals("Данных о проектах нет", summary.statusText())
    }

    @Test
    fun `attention list puts projects before alerts and keeps project key`() {
        val items = ProjectsHubPolicy.attentionItems(all, listOf("диск 91%"))
        assertEquals(3, items.size)
        assertEquals(AttentionKind.PROJECT, items[0].kind)
        assertEquals("quiz", items[0].projectKey)
        assertEquals("Остановлен · HTTP 502", items[0].detail)
        assertEquals(AttentionKind.ALERT, items[2].kind)
        assertEquals("диск 91%", items[2].title)
        assertNull(items[2].projectKey)
    }

    @Test
    fun `healthy catalog produces no attention items`() {
        assertTrue(ProjectsHubPolicy.attentionItems(listOf(kvartal, alpen), emptyList()).isEmpty())
    }

    // --- Вспомогательное -------------------------------------------------------------------

    @Test
    fun `tab badge counts attention and is zero when all healthy`() {
        assertEquals(2, ProjectsHubPolicy.projectsTabBadge(all))
        assertEquals(0, ProjectsHubPolicy.projectsTabBadge(listOf(kvartal)))
    }

    @Test
    fun `actions exist only when server gave a real url`() {
        assertTrue(ProjectsHubPolicy.hasActions(kvartal))
        assertTrue(ProjectsHubPolicy.hasActions(savanna))
        assertFalse(ProjectsHubPolicy.hasActions(project("bare", "Без ссылок")))
    }
}
