package ru.mars.mobile

/**
 * Состав экрана «Ещё» (волна 38): все разделы, которых НЕТ в нижнем баре.
 *
 * Чат и Музыка исключены намеренно — они уже вкладки бара ([NavBarTab]),
 * и их дубль в списке разделов давал на главной «кучу вкладок и дублей».
 * Порядок — рабочий, а не алфавитный: повседневные экраны сверху, настройка
 * контекста и системные — ниже.
 *
 * Политика чистая (без Android): UI-слой ([MoreActivity]) только раскладывает
 * строки и резолвит `iconKey → R.drawable`, как [AppSectionsPolicy].
 */
object MoreSectionsPolicy {

    /**
     * Разделы «Ещё» в контрактном порядке.
     *
     * [AppDestination.CHAT] и [AppDestination.MUSIC] отсутствуют: это вкладки
     * нижнего бара. Группы идут от повседневного к системному.
     */
    val sections: List<AppDestination> = listOf(
        AppDestination.PROJECTS,
        AppDestination.TASKS,
        AppDestination.KANBAN,
        AppDestination.SCHEDULER,
        // Диагностика — рабочая группа: стоит внутри неё, иначе плоский порядок
        // списка расходится с порядком групп (контракт groups() = flatMap).
        AppDestination.VAG,
        AppDestination.MEMORY,
        AppDestination.SKILLS,
        AppDestination.ANALYTICS,
        AppDestination.SPACES,
        AppDestination.LOCAL,
        AppDestination.SETTINGS,
    )

    /** Групповой заголовок для раздела в списке «Ещё». */
    fun groupOf(destination: AppDestination): MoreGroup = when (destination) {
        AppDestination.PROJECTS, AppDestination.TASKS,
        AppDestination.KANBAN, AppDestination.SCHEDULER -> MoreGroup.WORK
        AppDestination.MEMORY, AppDestination.SKILLS,
        AppDestination.ANALYTICS -> MoreGroup.KNOWLEDGE
        // Автодиагностика — инструмент под рукой, а не «знание» и не настройка.
        AppDestination.VAG -> MoreGroup.WORK
        AppDestination.SPACES, AppDestination.LOCAL,
        AppDestination.SETTINGS -> MoreGroup.SYSTEM
        // Вкладки бара разделов «Ещё» не имеют — группы для них нет.
        AppDestination.CHAT, AppDestination.MUSIC -> MoreGroup.WORK
    }

    /** Порядок групп в списке «Ещё». */
    enum class MoreGroup(val title: String) {
        WORK("Работа"),
        KNOWLEDGE("Знание"),
        SYSTEM("Система"),
    }

    /** Группы в порядке [MoreGroup.entries], но только непустые. */
    fun groups(sections: List<AppDestination> = this.sections): List<Pair<MoreGroup, List<AppDestination>>> =
        MoreGroup.entries.map { group ->
            group to sections.filter { groupOf(it) == group }
        }.filter { (_, items) -> items.isNotEmpty() }

    /**
     * Подпись строки: заголовок раздела плюс короткое пояснение, что там.
     * Пояснение — часть информативности: пустой список названий не отвечает
     * на вопрос «зачем мне сюда».
     */
    fun subtitleOf(destination: AppDestination): String = when (destination) {
        AppDestination.PROJECTS -> "Статус и быстрый вход в проекты"
        AppDestination.TASKS -> "Список задач текущего диалога"
        AppDestination.KANBAN -> "Доска карточек и статусов"
        AppDestination.SCHEDULER -> "Расписание задач и напоминаний"
        AppDestination.MEMORY -> "Долговременная память и факты"
        AppDestination.SKILLS -> "Процедуры и наработанные приёмы"
        AppDestination.ANALYTICS -> "Мониторинг сервисов и ресурсов"
        AppDestination.VAG -> "Считывание ошибок по K-Line"
        AppDestination.SPACES -> "Рабочие контексты и профили"
        AppDestination.LOCAL -> "Чат напрямую к провайдеру"
        AppDestination.SETTINGS -> "Вход, звук, оформление, выход"
        AppDestination.CHAT -> "Диалоги с сервером"
        AppDestination.MUSIC -> "Плеер и медиатека"
    }
}
