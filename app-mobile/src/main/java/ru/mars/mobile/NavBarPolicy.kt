package ru.mars.mobile

/**
 * Чистая политика нижнего бара быстрых переходов (волна 37). Без Android:
 * состав вкладок, активная вкладка для экрана и видимость бара — всё
 * тестируется на JVM. Резолвинг `iconKey → R.drawable` выполняет UI-слой
 * ([BottomNavBar]), как в [AppSectionsPolicy.iconKeyFor].
 */
enum class NavBarTab(val key: String, val iconKey: String) {
    HOME("home", "ic_nav_home"),
    CHAT("chat", "ic_nav_chat"),
    MUSIC("music", "ic_nav_music"),
    MORE("more", "ic_nav_more")
}

object NavBarPolicy {

    /** Вкладки бара в контрактном порядке. */
    val tabs: List<NavBarTab> = NavBarTab.entries

    /**
     * Какая вкладка активна для экрана. null (главная) -> [NavBarTab.HOME];
     * [AppDestination.CHAT] -> [NavBarTab.CHAT] (это список диалогов, корень
     * раздела «Чат»); [AppDestination.MUSIC] -> [NavBarTab.MUSIC]; все остальные
     * разделы (SETTINGS/TASKS/PROJECTS/... и локальный чат) -> [NavBarTab.MORE].
     */
    fun activeTabFor(section: AppDestination?): NavBarTab = when (section) {
        null -> NavBarTab.HOME
        AppDestination.CHAT -> NavBarTab.CHAT
        AppDestination.MUSIC -> NavBarTab.MUSIC
        else -> NavBarTab.MORE
    }

    /**
     * Раздел, для которого активна вкладка «Ещё»: экран [MoreActivity] держит
     * бар как [NavBarTab.MORE], но пришёл он из списка разделов, а не из
     * «Настроек». Своего значения у [AppDestination] нет — бар получает
     * `AppDestination.SETTINGS` как признак «это не чат и не музыка», поэтому
     * [MoreActivity] запрашивает вкладку явно.
     */
    fun moreTabSection(): AppDestination = AppDestination.SETTINGS

    /**
     * Нужно ли вообще рисовать бар: на локальном чате (у него свой контекст),
     * в голосовом режиме и на экранах входа — нет. Главная, чат и музыка — да.
     */
    fun isBarVisible(section: AppDestination?): Boolean = section != AppDestination.LOCAL

    /** Индекс вкладки для анимации индикатора: порядковый номер в [tabs]. */
    fun indexOf(tab: NavBarTab): Int = tabs.indexOf(tab)

    /** Иконка вкладки -> имя drawable (резолвинг в UI-слое). */
    fun iconKeyFor(tab: NavBarTab): String = tab.iconKey
}
