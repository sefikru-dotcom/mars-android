package ru.mars.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Контракт нижнего бара быстрых переходов: 4 вкладки без подписей в порядке
 * HOME/CHAT/MUSIC/MORE, активная вкладка для экрана, бар скрыт только на
 * локальном чате, иконочные ключи существуют.
 */
class NavBarPolicyTest {

    @Test
    fun `tabs are exactly four in contract order`() {
        assertEquals(4, NavBarPolicy.tabs.size)
        assertEquals(
            listOf(NavBarTab.HOME, NavBarTab.CHAT, NavBarTab.MUSIC, NavBarTab.MORE),
            NavBarPolicy.tabs,
        )
    }

    @Test
    fun `tab keys are unique`() {
        val keys = NavBarPolicy.tabs.map { it.key }
        assertEquals(keys.size, keys.toSet().size)
    }

    @Test
    fun `null section maps to home tab`() {
        assertEquals(NavBarTab.HOME, NavBarPolicy.activeTabFor(null))
    }

    @Test
    fun `chat section maps to chat tab`() {
        assertEquals(NavBarTab.CHAT, NavBarPolicy.activeTabFor(AppDestination.CHAT))
    }

    @Test
    fun `music section maps to music tab`() {
        assertEquals(NavBarTab.MUSIC, NavBarPolicy.activeTabFor(AppDestination.MUSIC))
    }

    @Test
    fun `settings and secondary sections map to more tab`() {
        assertEquals(NavBarTab.MORE, NavBarPolicy.activeTabFor(AppDestination.SETTINGS))
        assertEquals(NavBarTab.MORE, NavBarPolicy.activeTabFor(AppDestination.PROJECTS))
        assertEquals(NavBarTab.MORE, NavBarPolicy.activeTabFor(AppDestination.TASKS))
        assertEquals(NavBarTab.MORE, NavBarPolicy.activeTabFor(AppDestination.KANBAN))
        assertEquals(NavBarTab.MORE, NavBarPolicy.activeTabFor(AppDestination.LOCAL))
    }

    @Test
    fun `bar is visible on home chat and music`() {
        assertTrue(NavBarPolicy.isBarVisible(null))
        assertTrue(NavBarPolicy.isBarVisible(AppDestination.CHAT))
        assertTrue(NavBarPolicy.isBarVisible(AppDestination.MUSIC))
    }

    @Test
    fun `bar is hidden on local chat`() {
        assertFalse(NavBarPolicy.isBarVisible(AppDestination.LOCAL))
    }

    @Test
    fun `icon keys match existing drawables`() {
        val known = setOf("ic_nav_home", "ic_nav_chat", "ic_nav_music", "ic_nav_more")
        NavBarPolicy.tabs.forEach { tab ->
            assertEquals(tab.iconKey, NavBarPolicy.iconKeyFor(tab))
            assertTrue("unknown icon key ${tab.iconKey}", tab.iconKey in known)
        }
    }

    @Test
    fun `index of tabs is stable zero based order`() {
        assertEquals(0, NavBarPolicy.indexOf(NavBarTab.HOME))
        assertEquals(1, NavBarPolicy.indexOf(NavBarTab.CHAT))
        assertEquals(2, NavBarPolicy.indexOf(NavBarTab.MUSIC))
        assertEquals(3, NavBarPolicy.indexOf(NavBarTab.MORE))
        NavBarPolicy.tabs.forEachIndexed { i, tab -> assertEquals(i, NavBarPolicy.indexOf(tab)) }
    }
}
