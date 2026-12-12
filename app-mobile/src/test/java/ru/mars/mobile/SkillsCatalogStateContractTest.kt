package ru.mars.mobile

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * «Скиллы» различают ПУСТОЙ каталог и СБОЙ загрузки.
 *
 * Дефект из кадров волны 41 (`09_skills` в офлайне): экран показывал одну фразу
 * «Каталог скиллов пуст или недоступен». Два разных состояния слиты в одно, и
 * человек не может выбрать действие: «Повторить» помогает при сбое сети и
 * бесполезен при реально пустом каталоге (там нужна настройка скиллов на сервере).
 *
 * Источник различия — [ru.mars.network.repository.SkillCatalogOutcome]: репозиторий
 * отдаёт `Loaded` и на пустой каталог, `Failed` только при сбое. Экран обязан
 * пользоваться этим исходом, а не судить по длине списка.
 */
class SkillsCatalogStateContractTest {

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

    private val activity by lazy { source("src/main/java/ru/mars/mobile/SkillsActivity.kt") }

    private val load by lazy {
        activity.substringAfter("private fun load()").substringBefore("private fun renderChips")
    }

    @Test
    fun `экран пользуется исходом загрузки, а не длиной списка`() {
        assertTrue(
            "load() обязан читать SkillCatalogOutcome, иначе пустота и сбой неразличимы",
            load.contains("loadCatalog("),
        )
        assertTrue(
            "Ветка успешного ответа разбирается отдельно",
            load.contains("is SkillCatalogOutcome.Loaded"),
        )
    }

    @Test
    fun `сбой и пустой каталог дают разные состояния экрана`() {
        assertTrue(
            "Сбой обязан идти в ветку ошибки",
            load.contains("SkillCatalogOutcome.Failed"),
        )
        assertTrue(
            "Причина сбоя — про сеть, а не про пустоту каталога",
            activity.contains("проверьте сеть"),
        )
    }

    @Test
    fun `фраза пуст или недоступен больше не существует`() {
        // Проверяем исполняемые строки, а не весь файл: комментарий с историей
        // дефекта законен, а вот литерал в коде — нет (иначе офлайн снова соврёт).
        val code = activity.lines()
            .filterNot { it.trimStart().startsWith("//") || it.trimStart().startsWith("*") }
            .joinToString("\n")
        assertFalse(
            "Слитая формулировка не различает два состояния — в коде её быть не должно",
            code.contains("пуст или недоступен"),
        )
    }

    @Test
    fun `пустой каталог остаётся успехом, а не ошибкой`() {
        // Успешный ответ с пустым списком — законный случай: экран показывает
        // каталог (пустой, с фильтрами), а не «не удалось загрузить».
        assertTrue(
            "Ветка Loaded присваивает список как есть, без проверки на пустоту",
            load.contains("skills = catalog.skills"),
        )
    }
}
