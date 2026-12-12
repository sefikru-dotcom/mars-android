package ru.mars.mobile

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Пустая вкладка «Обзор» при старте без сети.
 *
 * Дефект из кадров волны 41 (`06_projects`): статус-строка сообщает
 * «Метрики недоступны — показан сохранённый список · проектов: 5», а сама
 * вкладка под табами пуста — ни сводки, ни строк проектов.
 *
 * Причина в проводке: `renderFallback()` меняет данные, но НЕ вызывает
 * `renderTabs()`/`renderActiveTab()`. В холодном старте без сети вкладка
 * собирается в `buildView()` ещё до данных (по пустым `dashProjects`), и
 * больше её никто не перестраивает. Успешный live-путь и кэш-путь вкладку
 * перерисовывают, фолбэк — нет.
 *
 * Контракт закрепляет правило, а не конкретную строку: любой путь, который
 * меняет данные экрана, обязан закончиться перерисовкой активной вкладки.
 */
class ProjectsFallbackRenderTest {

    private fun source(relative: String): String {
        var dir: File? = File(".").absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.isFile) return candidate.readText()
            val nested = File(dir, "app-mobile/$relative")
            if (nested.isFile) return nested.readText()
            dir = dir.parentFile
        }
        throw AssertionError("Не найден исходник: $relative")
    }

    private val activity by lazy { source("src/main/java/ru/mars/mobile/ProjectsActivity.kt") }

    private val fallback by lazy {
        activity.substringAfter("private fun renderFallback")
            .substringBefore("// --- Контракт секций")
    }

    @Test
    fun `фолбэк без сети перерисовывает активную вкладку`() {
        assertTrue(
            "renderFallback обязан вызвать renderActiveTab(): иначе вкладка остаётся пустой",
            fallback.contains("renderActiveTab()"),
        )
    }

    @Test
    fun `фолбэк без сети обновляет бейдж вкладки проектов`() {
        // Бейдж «требуют внимания» считается из dashProjects в renderTabs():
        // без перерисовки полосы вкладок он показывает значение прошлого кадра.
        assertTrue(
            "renderFallback обязан вызвать renderTabs(): бейдж считается из новых данных",
            fallback.contains("renderTabs()"),
        )
    }

    @Test
    fun `фолбэк заполняет список проектов, а не оставляет пустым`() {
        assertTrue(
            "Список проектов после фолбэка должен быть непустым (вшитый каталог)",
            fallback.contains("renderProjectSection("),
        )
    }

    @Test
    fun `статус-строка фолбэка честно говорит о сохранённом списке`() {
        assertTrue(
            "Статус обязан называть причину: метрики недоступны, список сохранённый",
            fallback.contains("ProjectsSummary.offlineLine("),
        )
    }
}
