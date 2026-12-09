package ru.mars.mobile

import ru.mars.network.model.SessionItem

/**
 * Выбор «живой» сессии — единственный критерий для всех экранов.
 *
 * Дефект, ради которого этот объект существует: `ActiveTurnInfo` — НЕ nullable поле
 * [SessionItem] (пустой снимок по умолчанию). Проверка `it.activeTurn != null` поэтому
 * всегда истинна, и «живой» оказывается любая первая строка списка. На экране задач это
 * открывало todo-снимок случайного диалога вместо того, где действительно идёт ход;
 * компилятор предупреждал «Condition is always 'true'», но код работал «без ошибок».
 *
 * Живой ход — это `isStreaming` ИЛИ непустой `activeStreamId` (можно досоединиться),
 * ровно как в [HomeHubPolicy] для карточки «Сейчас».
 */
object LiveSessionPick {

    /** Идёт ли в сессии ход, который можно показать/досоединить. */
    fun isLive(session: SessionItem): Boolean =
        session.activeTurn.isStreaming || session.activeTurn.canReattach

    /**
     * Сессия для «текущего» контекста: первая живая, иначе первая в списке.
     * Список уже отсортирован сервером по свежести.
     */
    fun pick(sessions: List<SessionItem>): SessionItem? =
        sessions.firstOrNull(::isLive) ?: sessions.firstOrNull()
}
