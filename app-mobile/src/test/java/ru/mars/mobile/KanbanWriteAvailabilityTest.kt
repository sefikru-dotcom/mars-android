package ru.mars.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Панель записи канбана в недоступном состоянии.
 *
 * Дефект из кадров волны 41 (экран `04_kanban` в офлайне): над сообщением
 * «Нет сети: доска недоступна» продолжают висеть активные чипы «+ Новая задача»
 * и «Выбрать». Нажатие на них открывает диалог создания и режим массового
 * выбора, то есть предлагает действие, которое сеть гарантированно отклонит:
 * пользователь заполняет форму и получает отказ в конце.
 *
 * Прежняя проверка (`isWritable`) учитывала только `serverReadOnly` и `NO_AUTH`
 * и считала доску на записи доступной во время [KanbanPhase.ERROR] — как только
 * колонок нет вообще, панель действий бессмысленна.
 */
class KanbanWriteAvailabilityTest {

    @Test
    fun `в ошибке без колонок запись недоступна`() {
        assertFalse(
            "При ошибке загрузки и пустых колонках предлагать создание задачи нельзя",
            KanbanWritePolicy.canWrite(
                phase = KanbanPhase.ERROR,
                serverReadOnly = false,
                columnCount = 0,
            ),
        )
    }

    @Test
    fun `в ошибке с колонками из кэша запись остаётся`() {
        // Offline-safe колонки из кэша — рабочий сценарий: сервер принимает
        // запись, как только связь вернётся, а экран уже показывает доску.
        assertTrue(
            KanbanWritePolicy.canWrite(
                phase = KanbanPhase.ERROR,
                serverReadOnly = false,
                columnCount = 3,
            ),
        )
    }

    @Test
    fun `read-only доска не пишется ни в каком состоянии`() {
        listOf(KanbanPhase.READY, KanbanPhase.EMPTY, KanbanPhase.ERROR, KanbanPhase.LOADING).forEach { phase ->
            assertFalse(
                "serverReadOnly закрывает запись в фазе $phase",
                KanbanWritePolicy.canWrite(phase = phase, serverReadOnly = true, columnCount = 2),
            )
        }
    }

    @Test
    fun `без авторизации запись закрыта`() {
        assertFalse(
            KanbanWritePolicy.canWrite(KanbanPhase.NO_AUTH, serverReadOnly = false, columnCount = 0),
        )
    }

    @Test
    fun `загруженная доска пишется`() {
        assertTrue(KanbanWritePolicy.canWrite(KanbanPhase.READY, serverReadOnly = false, columnCount = 4))
        assertTrue(KanbanWritePolicy.canWrite(KanbanPhase.EMPTY, serverReadOnly = false, columnCount = 1))
    }

    @Test
    fun `первая загрузка без колонок запись не предлагает`() {
        // Пока доска не пришла, создавать задачу некуда: диалог откроется
        // поверх пустого экрана, а колонки появятся позже.
        assertFalse(
            KanbanWritePolicy.canWrite(KanbanPhase.LOADING, serverReadOnly = false, columnCount = 0),
        )
    }

    @Test
    fun `загрузка с уже показанными колонками не гасит панель`() {
        // Refresh существующей доски: колонки на экране, панель действий
        // не должна мигать на каждом обновлении.
        assertTrue(
            KanbanWritePolicy.canWrite(KanbanPhase.LOADING, serverReadOnly = false, columnCount = 4),
        )
    }

    // ── Мутация существующей задачи: колонки на экране не нужны ──

    @Test
    fun `существующую задачу можно менять и без колонок на экране`() {
        // Карточку открывают из детали задачи, её данные приходят отдельным
        // запросом: требование «колонки на экране» относилось бы к доске, а не
        // к задаче, и закрывало бы комментарии при пустом списке колонок.
        assertTrue(KanbanWritePolicy.canMutate(KanbanPhase.ERROR, serverReadOnly = false))
        assertTrue(KanbanWritePolicy.canMutate(KanbanPhase.READY, serverReadOnly = false))
        assertTrue(KanbanWritePolicy.canMutate(KanbanPhase.LOADING, serverReadOnly = false))
    }

    @Test
    fun `read-only доска не даёт менять задачу`() {
        KanbanPhase.entries.forEach { phase ->
            assertFalse(
                "serverReadOnly закрывает мутацию в фазе $phase",
                KanbanWritePolicy.canMutate(phase, serverReadOnly = true),
            )
        }
    }

    @Test
    fun `без авторизации задачу менять нельзя`() {
        assertFalse(KanbanWritePolicy.canMutate(KanbanPhase.NO_AUTH, serverReadOnly = false))
    }
}
