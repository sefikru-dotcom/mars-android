package ru.mars.mobile

/**
 * Доступность записи в канбане: чистое решение «можно ли предлагать действие».
 *
 * Раньше проверка жила в `KanbanActivity.isWritable()` и учитывала только
 * `serverReadOnly` и `NO_AUTH`. Из-за этого в состоянии [KanbanPhase.ERROR]
 * без единой колонки над сообщением «Нет сети: доска недоступна» продолжали
 * висеть активные чипы «+ Новая задача» и «Выбрать»: нажатие открывало диалог
 * создания и режим массового выбора, а отказ приходил только в конце —
 * после заполнения формы.
 *
 * Правила:
 *  - доска read-only с сервера — запись закрыта в любой фазе;
 *  - нет пары (`NO_AUTH`) — запись закрыта: писать нечем;
 *  - колонок нет вообще (первая загрузка или ошибка без кэша) — панель действий
 *    бессмысленна: создавать задачу некуда, выбирать нечего;
 *  - колонки на экране есть — запись остаётся, даже если идёт refresh
 *    ([KanbanPhase.LOADING]) или сеть отвалилась ([KanbanPhase.ERROR]):
 *    offline-safe доска из кэша — рабочий сценарий, панель не должна мигать
 *    на каждом обновлении.
 *
 * Все состояния перечислены явно, поэтому новый случай в [KanbanPhase]
 * ломает компиляцию `when`, а не поведение молча.
 */
object KanbanWritePolicy {

    /** Сколько колонок на экране достаточно, чтобы панель действий имела смысл. */
    private const val NEEDS_COLUMNS = 1

    /**
     * Можно ли предлагать запись на доске: панель «+ Новая задача» и «Выбрать».
     *
     * @param phase фаза доски ([KanbanPhase]).
     * @param serverReadOnly сервер объявил доску только для чтения.
     * @param columnCount число колонок, реально показанных на экране.
     */
    fun canWrite(phase: KanbanPhase, serverReadOnly: Boolean, columnCount: Int): Boolean {
        if (serverReadOnly) return false
        return when (phase) {
            KanbanPhase.NO_AUTH -> false
            KanbanPhase.LOADING,
            KanbanPhase.READY,
            KanbanPhase.EMPTY,
            KanbanPhase.ERROR,
            -> columnCount >= NEEDS_COLUMNS
        }
    }

    /**
     * Можно ли менять СУЩЕСТВУЮЩУЮ задачу: перемещение, комментарий, блокировка.
     *
     * Здесь колонок не требуем: карточку открывают из детали задачи, и её данные
     * приходят отдельным запросом. Условие «колонки на экране» относилось бы к
     * доске, а не к задаче, и закрывало бы действия при пустом списке колонок.
     */
    fun canMutate(phase: KanbanPhase, serverReadOnly: Boolean): Boolean =
        !serverReadOnly && phase != KanbanPhase.NO_AUTH
}
