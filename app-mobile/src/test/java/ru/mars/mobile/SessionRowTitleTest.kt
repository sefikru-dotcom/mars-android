package ru.mars.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mars.network.model.SessionItem
import ru.mars.network.model.WorkerStatusInfo

/**
 * Волна 39: заголовок строки диалога. Паритет с WebUI — у субагента в базе
 * `title` = NULL, поэтому все воркеры в списке назывались одинаково
 * «Subagent Session». Настоящая тема работы лежит в `worker_status.goal`,
 * её и обязан показывать заголовок строки.
 */
class SessionRowTitleTest {

    private fun root(id: String, title: String?) = SessionItem(id = id, title = title)

    private fun worker(
        id: String,
        goal: String? = null,
        status: String? = null,
        title: String? = "Subagent Session",
    ) = SessionItem(
        id = id,
        title = title,
        parentSessionId = "root",
        sourceTag = "subagent",
        workerStatus = WorkerStatusInfo(goal = goal, status = status),
    )

    @Test
    fun `заголовок воркера — тема работы, а не Subagent Session`() {
        val w = worker("w1", goal = "Переделать главный экран Android-клиента")
        assertEquals(
            "Переделать главный экран Android-клиента",
            SessionRowTitle.of(w),
        )
    }

    @Test
    fun `безликий серверный заголовок не показывается`() {
        // Даже если goal пуст, «Subagent Session» на экране бесполезен:
        // нейтральная подпись понятнее английского служебного имени.
        assertEquals("Воркер", SessionRowTitle.of(worker("w1", goal = null)))
        assertEquals("Воркер", SessionRowTitle.of(worker("w2", goal = "   ")))
    }

    @Test
    fun `длинная тема обрезается до предела подписи`() {
        val long = "а".repeat(200)
        val title = SessionRowTitle.of(worker("w1", goal = long))
        assertEquals(SessionRowTitle.MAX_CHARS, title.length)
    }

    @Test
    fun `нормальный заголовок корневой сессии не подменяется`() {
        assertEquals("Дроссель Golf 4: цены", SessionRowTitle.of(root("r1", "Дроссель Golf 4: цены")))
    }

    @Test
    fun `пустой заголовок корневой сессии даёт Новый диалог`() {
        assertEquals("Новый диалог", SessionRowTitle.of(root("r1", null)))
        assertEquals("Новый диалог", SessionRowTitle.of(root("r2", "  ")))
    }

    @Test
    fun `служебное имя Subagent Session не протекает наружу`() {
        // Проверка на конкретную грабли: сервер отдаёт это имя всем воркерам.
        val title = SessionRowTitle.of(worker("w", goal = null, title = "Subagent Session"))
        assertFalse("служебный заголовок сервера не должен попадать на экран",
            title.contains("Subagent", ignoreCase = true))
    }

    // --- счётчик воркеров у родителя -----------------------------------------

    @Test
    fun `счётчик воркеров склоняется по-русски`() {
        assertEquals("1 воркер", SessionRowTitle.workersLabel(1))
        assertEquals("2 воркера", SessionRowTitle.workersLabel(2))
        assertEquals("5 воркеров", SessionRowTitle.workersLabel(5))
        assertEquals("11 воркеров", SessionRowTitle.workersLabel(11))
        assertEquals("21 воркер", SessionRowTitle.workersLabel(21))
        assertEquals("22 воркера", SessionRowTitle.workersLabel(22))
    }

    @Test
    fun `нет воркеров — нет подписи, а не ноль воркеров`() {
        assertEquals("", SessionRowTitle.workersLabel(0))
        assertEquals("", SessionRowTitle.workersLabel(-3))
    }

    @Test
    fun `подпись воркеров показывается только у раскрываемого родителя`() {
        assertTrue(SessionRowTitle.showsWorkers(3))
        assertFalse(SessionRowTitle.showsWorkers(0))
    }
}
