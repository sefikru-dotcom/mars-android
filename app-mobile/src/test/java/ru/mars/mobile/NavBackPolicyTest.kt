package ru.mars.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Контракт лестницы Back после волны 28 («живой хаб» вместо левого бара):
 * чат → диалоги → хаб → системный выход.
 */
class NavBackPolicyTest {

    private fun chat(searchOpen: Boolean = false) =
        NavBackPolicy.resolve(NavBackPolicy.Level.CHAT, searchOpen, drawerOpen = false)

    private fun list(searchOpen: Boolean = false) =
        NavBackPolicy.resolve(NavBackPolicy.Level.SESSION_LIST, searchOpen, drawerOpen = false)

    @Test
    fun `chat closes transcript search first`() {
        assertEquals(NavBackPolicy.Action.CLOSE_SEARCH, chat(searchOpen = true))
    }

    @Test
    fun `chat back goes to session list`() {
        assertEquals(NavBackPolicy.Action.GO_TO_SESSION_LIST, chat())
        // Связка с AppNavPolicy: back из диалога — всегда корень CHAT (список диалогов).
        val back = AppNavPolicy.back(AppNavState(AppDestination.CHAT, ChatLevel.Session("a")))
        assertEquals(AppNavState(AppDestination.CHAT), back)
    }

    @Test
    fun `session list back goes to home hub`() {
        assertEquals(NavBackPolicy.Action.GO_TO_HOME, list())
        assertEquals(NavBackPolicy.Action.CLOSE_SEARCH, list(searchOpen = true))
    }

    @Test
    fun `home hub back is system exit`() {
        assertEquals(
            NavBackPolicy.Action.SYSTEM_EXIT,
            NavBackPolicy.resolve(NavBackPolicy.Level.HOME, searchOpen = false, drawerOpen = false),
        )
        // Связка с AppNavPolicy: из корня back отсутствует — выход решает UI-слой.
        assertNull(AppNavPolicy.back(AppNavState.INITIAL))
    }

    @Test
    fun `full ladder is chat to dialogs to hub to system exit`() {
        // Три последовательных Back от уровня диалога до выхода из приложения.
        val actions = listOf(
            chat(), // чат → диалоги
            list(), // диалоги → хаб
            NavBackPolicy.resolve(NavBackPolicy.Level.HOME, false, false), // хаб → выход
        )
        assertEquals(NavBackPolicy.backLadder(), actions)
        assertEquals(
            listOf(
                NavBackPolicy.Action.GO_TO_SESSION_LIST,
                NavBackPolicy.Action.GO_TO_HOME,
                NavBackPolicy.Action.SYSTEM_EXIT,
            ),
            actions,
        )
    }
}
