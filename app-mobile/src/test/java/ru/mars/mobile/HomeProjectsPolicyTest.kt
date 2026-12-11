package ru.mars.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeProjectsPolicyTest {

    private fun project(
        key: String,
        title: String = key,
        healthy: Boolean = true,
        stateLabel: String = if (healthy) "Работает" else "Остановлен",
    ) = DashboardProject(
        key = key, title = title, description = "", clientUrl = "",
        adminUrl = "", state = "", healthy = healthy, stateLabel = stateLabel,
        details = emptyList(), group = ProjectGroup.SERVICE,
    )

    @Test
    fun `упавшие проекты идут первыми`() {
        val block = HomeProjectsPolicy.block(listOf(
            project("ok1", "Здоровый"),
            project("bad", "Упал", healthy = false),
        ))
        assertEquals(listOf("bad", "ok1"), block.rows.map { it.key })
        assertEquals(1, block.attention)
    }

    @Test
    fun `внутри группы сортировка по имени без регистра`() {
        // Имена в одной письменности: сравнение идёт по lowercase-названию,
        // смешивать кириллицу с ASCII в ожидании нельзя — кодовые точки разные.
        val block = HomeProjectsPolicy.block(listOf(
            project("c", "цех"), project("a", "Альфа"), project("b", "бета"),
        ))
        assertEquals(listOf("Альфа", "бета", "цех"), block.rows.map { it.title })
    }

    @Test
    fun `строк не больше MAX_ROWS, счётчик считает все проекты`() {
        val block = HomeProjectsPolicy.block((1..6).map { project("p$it", "Проект $it") })
        assertEquals(HomeProjectsPolicy.MAX_ROWS, block.rows.size)
        assertEquals("6 проектов", block.countLabel)
    }

    @Test
    fun `склонение проект, проекта, проектов`() {
        assertEquals("проект", HomeProjectsPolicy.pluralProjects(1))
        assertEquals("проекта", HomeProjectsPolicy.pluralProjects(3))
        assertEquals("проектов", HomeProjectsPolicy.pluralProjects(5))
        assertEquals("проектов", HomeProjectsPolicy.pluralProjects(11))
        assertEquals("проект", HomeProjectsPolicy.pluralProjects(21))
    }

    @Test
    fun `пустой каталог — пустой блок, экран его не рисует`() {
        val block = HomeProjectsPolicy.block(emptyList())
        assertTrue(block.rows.isEmpty())
        assertEquals("", block.countLabel)
        assertEquals(0, block.attention)
    }

    @Test
    fun `статус по stateLabel, healthy флаг в строке`() {
        val block = HomeProjectsPolicy.block(listOf(
            project("ok", healthy = true, stateLabel = "Работает"),
            project("bad", healthy = false, stateLabel = "Остановлен"),
        ))
        val bad = block.rows.first { it.key == "bad" }
        assertFalse(bad.healthy)
        assertEquals("Остановлен", bad.statusLabel)
    }

    @Test
    fun `пустой stateLabel подставляется по healthy`() {
        val block = HomeProjectsPolicy.block(listOf(project("x", healthy = true, stateLabel = "")))
        assertEquals("Работает", block.rows.first().statusLabel)
    }
}
