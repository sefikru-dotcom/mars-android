package ru.mars.mobile

/**
 * Текст пустого списка диалогов — четыре РАЗНЫХ ситуации, четыре разных ответа.
 *
 * Пока политики не было, экран говорил «Диалогов пока нет — начните новый» во всех
 * случаях. В офлайне с пустым кэшем это прямая ложь: диалоги есть, их просто не
 * загрузили. Человек читает «их нет» и считает, что данные пропали.
 *
 * - поиск ничего не нашёл → «Ничего не найдено»;
 * - запрос ещё в полёте → «Загружаю диалоги…» (пустоты пока нет, есть ожидание);
 * - загрузка не удалась → «Нет связи — диалоги не загружены»;
 * - данных действительно нет → «Диалогов пока нет — начните новый».
 *
 * Признак — ИСХОД загрузки, а не снимок сети. Снимок сети ошибается: Wi-Fi есть,
 * а сервер не ответил (лежит, отдаёт 500, блокирует). При живом соединении экран
 * говорил «диалогов нет», хотя список не приходил вовсе.
 */
object SessionEmptyStatePolicy {

    const val NO_MATCH = "Ничего не найдено"

    const val LOADING = "Загружаю диалоги…"

    const val OFFLINE_NO_CACHE = "Нет связи — диалоги не загружены"

    const val NO_SESSIONS = "Диалогов пока нет — начните новый"

    /**
     * @param query введённый фильтр (пустой — фильтра нет).
     * @param loadState исход загрузки списка ([HomeChatPolicy.LoadState]).
     */
    fun resolve(query: String, loadState: HomeChatPolicy.LoadState): String = when {
        // Фильтр важнее исхода загрузки: если человек ищет, пустоту объясняет поиск.
        query.isNotBlank() -> NO_MATCH
        loadState == HomeChatPolicy.LoadState.LOADING -> LOADING
        loadState == HomeChatPolicy.LoadState.FAILED -> OFFLINE_NO_CACHE
        else -> NO_SESSIONS
    }

    /**
     * Прежняя форма по снимку сети. Оставлена для вызовов, у которых нет исхода
     * загрузки; предпочтительна перегрузка с [HomeChatPolicy.LoadState].
     */
    fun resolve(query: String, offline: Boolean): String = resolve(
        query = query,
        loadState = if (offline) HomeChatPolicy.LoadState.FAILED else HomeChatPolicy.LoadState.LOADED,
    )
}
