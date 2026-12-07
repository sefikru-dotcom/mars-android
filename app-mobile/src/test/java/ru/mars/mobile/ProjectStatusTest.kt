package ru.mars.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Тесты вшитого списка проектов ([MarsProjects.all]).
 *
 * Это ОКОНЧАТЕЛЬНЫЙ фолбэк экрана (когда нет ни сети, ни снимка), поэтому состав
 * обязан совпадать с реальным дашбордом — иначе человек при сбое сети увидит
 * выдуманные или устаревшие строки. Живой список приходит из
 * [DashboardProjectsParser], этот — только страховка, и бейдж секции её помечает.
 */
class ProjectStatusTest {

    @Test
    fun `fallback lists the real production projects`() {
        assertEquals(
            listOf("Квартал", "Альпен", "Изи-Стафф", "Квиз-Дуэль", "Оранжевое облако"),
            MarsProjects.all.map { it.name },
        )
    }

    @Test
    fun `fallback has no legacy host row pretending to be a project`() {
        assertTrue(
            "хост — не проект: строка «Хост Aeza» убрана",
            MarsProjects.all.none { it.name.contains("Хост", ignoreCase = true) },
        )
    }

    @Test
    fun `projects with a known address expose a valid https link`() {
        val withLinks = MarsProjects.all.filter { it.url.isNotBlank() }
        assertTrue("хотя бы часть проектов открывается по ссылке", withLinks.isNotEmpty())
        assertTrue(
            "каждая ссылка — валидный https-адрес",
            withLinks.all { it.url.startsWith("https://") },
        )
    }

    @Test
    fun `every fallback row carries a human status label`() {
        assertTrue(
            "статус строки — подпись, а не машинный код состояния",
            MarsProjects.all.all { it.status.isNotBlank() && it.status in ProjectsListPolicy.ACTIVE_STATUSES },
        )
    }
}
