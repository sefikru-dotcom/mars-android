package ru.mars.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Тесты чистой политики секции «Проекты» ([ProjectsListPolicy]).
 *
 * Актуальный контракт (жалоба владельца «в приложении не те проекты, что в вебе»):
 * источник секции — тот же дашборд, что рисует вкладку «Проекты» в веб-версии.
 * Ключевые гарантии:
 *  - живой ответ дашборда главнее снимка и статики, даже пустой;
 *  - снимок спасает при сбое сети и подписывается возрастом;
 *  - вшитый [MarsProjects.all] — ТОЛЬКО окончательный фолбэк, помечен предупреждением;
 *  - ссылки переносятся как есть, без выдумывания адресов из путей.
 */
class ProjectsListPolicyTest {

    private val now = 1_700_000_000_000L

    private fun entry(
        title: String,
        clientUrl: String = "",
        adminUrl: String = "",
        healthy: Boolean = true,
    ) = DashboardProject(
        key = title.lowercase(),
        title = title,
        description = "$title — описание",
        clientUrl = clientUrl,
        adminUrl = adminUrl,
        state = if (healthy) "active" else "inactive",
        healthy = healthy,
        stateLabel = if (healthy) "Работает" else "Остановлен",
        details = listOf("порт 8093"),
        group = ProjectGroup.SERVICE,
    )

    @Test
    fun `live dashboard list wins over snapshot and bundled fallback`() {
        val decision = ProjectsListPolicy.decide(
            projects = listOf(entry("Квартал"), entry("Альпен")),
            savedAtMs = null,
            nowMs = now,
            staticProjects = MarsProjects.all,
            cachedProjects = listOf(entry("Старый")),
        )
        assertEquals(ProjectsListSource.SERVER, decision.source)
        assertEquals(ProjectsListPolicy.BADGE_LIVE, decision.badgeText)
        assertEquals(ProjectsListTone.OK, decision.tone)
        assertEquals("live_data", decision.reason)
        assertEquals(listOf("Квартал", "Альпен"), decision.cards.map { it.name })
    }

    @Test
    fun `addresses are carried over and never invented`() {
        val decision = ProjectsListPolicy.decide(
            projects = listOf(entry("Квартал", "https://kvartalpro.ru/", "https://kvartalpro.ru/admin")),
            savedAtMs = null,
            nowMs = now,
            staticProjects = MarsProjects.all,
        )
        val card = decision.cards.single()
        assertEquals("https://kvartalpro.ru/", card.url)
        assertEquals("https://kvartalpro.ru/admin", card.adminUrl)
        assertEquals("детали дашборда попадают в строку", listOf("порт 8093"), card.details)
    }

    @Test
    fun `project without an address has no link to open`() {
        val decision = ProjectsListPolicy.decide(
            projects = listOf(entry("Квиз-Дуэль")),
            savedAtMs = null,
            nowMs = now,
            staticProjects = MarsProjects.all,
        )
        assertTrue("пустой url — кнопки нет", decision.cards.single().url.isEmpty())
        assertTrue(decision.cards.single().adminUrl.isEmpty())
    }

    @Test
    fun `empty live dashboard list is an honest empty state not a fallback`() {
        val decision = ProjectsListPolicy.decide(
            projects = emptyList(),
            savedAtMs = null,
            nowMs = now,
            staticProjects = MarsProjects.all,
            cachedProjects = listOf(entry("Старый")),
        )
        assertEquals(ProjectsListSource.SERVER, decision.source)
        assertTrue("пустой ответ — факт, а не повод рисовать фолбэк", decision.cards.isEmpty())
        assertEquals(ProjectsListPolicy.BADGE_EMPTY, decision.badgeText)
        assertEquals("live_empty", decision.reason)
    }

    @Test
    fun `snapshot is labelled with its age`() {
        val savedAt = now - 5 * 60_000L
        val decision = ProjectsListPolicy.decide(
            projects = null,
            savedAtMs = savedAt,
            nowMs = now,
            staticProjects = MarsProjects.all,
            cachedProjects = listOf(entry("Квартал")),
        )
        assertEquals(ProjectsListSource.CACHE, decision.source)
        assertEquals(OfflineCacheUiPolicy.cacheBadgeText(savedAt, now), decision.badgeText)
        assertTrue(decision.badgeText.startsWith(OfflineCacheUiPolicy.BADGE_PREFIX))
        assertEquals("cached_snapshot", decision.reason)
    }

    @Test
    fun `only a missing snapshot reaches the bundled list and it is marked stale`() {
        val decision = ProjectsListPolicy.decide(
            projects = null,
            savedAtMs = null,
            nowMs = now,
            staticProjects = MarsProjects.all,
            cachedProjects = null,
        )
        assertEquals(ProjectsListSource.STATIC, decision.source)
        assertEquals(MarsProjects.all, decision.cards)
        assertEquals(ProjectsListPolicy.BADGE_STATIC, decision.badgeText)
        assertEquals(ProjectsListTone.WARNING, decision.tone)
        assertFalse("фолбэк не должен притворяться серверным ответом", decision.badgeText == ProjectsListPolicy.BADGE_LIVE)
    }

    @Test
    fun `unhealthy project keeps its state label so the row is honest`() {
        val decision = ProjectsListPolicy.decide(
            projects = listOf(entry("Лежит", healthy = false)),
            savedAtMs = null,
            nowMs = now,
            staticProjects = MarsProjects.all,
        )
        assertEquals("Остановлен", decision.cards.single().status)
    }
}
