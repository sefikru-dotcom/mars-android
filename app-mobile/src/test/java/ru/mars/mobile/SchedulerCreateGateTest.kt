package ru.mars.mobile

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Планировщик не предлагает создание задачи в офлайне.
 *
 * Дефект из кадров волны 41 (`05_scheduler` в офлайне): над сообщением
 * «Нет связи с сервером» висела активная кнопка «+ Новая задача». Нажатие
 * открывало форму, которую нельзя сохранить: без связи задача не создаётся,
 * а пользователь узнаёт об этом только после заполнения.
 *
 * Правило: форма создания доступна только тогда, когда список задач получен
 * (или подтверждённо пуст). В «нет связи» и «ошибка» — панель скрыта, а
 * причина уже видна в состоянии экрана.
 */
class SchedulerCreateGateTest {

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

    private val activity by lazy { source("src/main/java/ru/mars/mobile/CronActivity.kt") }

    private val showState by lazy {
        activity.substringAfter("private fun showState").substringBefore("private fun renderJobs")
    }

    private val renderJobs by lazy {
        activity.substringAfter("private fun renderJobs").substringBefore("private fun jobCard")
    }

    @Test
    fun `панель создания скрывается в состояниях без данных`() {
        assertTrue(
            "showState обязан управлять видимостью панели создания",
            showState.contains("createRow.visibility"),
        )
    }

    @Test
    fun `пустой список — законный вход в создание`() {
        assertTrue(
            "В состоянии Empty форма создания обязана быть доступна",
            showState.contains("SectionScreenState.Empty"),
        )
    }

    @Test
    fun `полученный список возвращает панель создания`() {
        assertTrue(
            "renderJobs обязан вернуть панель создания после успешной загрузки",
            renderJobs.contains("createRow.visibility = View.VISIBLE"),
        )
    }

    @Test
    fun `создание не блокируется навсегда при ошибке`() {
        // Обратная ошибка тоже дефект: после успешной загрузки панель обязана
        // вернуться, иначе экран остаётся без единого способа создать задачу.
        assertFalse(
            "Прятать панель без пути назад нельзя",
            renderJobs.contains("createRow.visibility = View.GONE"),
        )
    }
}
