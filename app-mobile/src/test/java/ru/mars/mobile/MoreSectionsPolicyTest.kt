package ru.mars.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Контракт экрана «Ещё» (волна 38): там НЕТ вкладок нижнего бара и нет
 * потерянных разделов — каждый [AppDestination] либо вкладка бара, либо строка
 * «Ещё», и ровно один раз.
 */
class MoreSectionsPolicyTest {

    @Test
    fun `chat and music are not duplicated in the more list`() {
        assertFalse(
            "«Чат» — вкладка нижнего бара, дубль в списке разделов недопустим",
            MoreSectionsPolicy.sections.contains(AppDestination.CHAT),
        )
        assertFalse(
            "«Музыка» — вкладка нижнего бара, дубль в списке разделов недопустим",
            MoreSectionsPolicy.sections.contains(AppDestination.MUSIC),
        )
    }

    @Test
    fun `every destination lives in exactly one place - bar tab or more list`() {
        val barOwned = setOf(AppDestination.CHAT, AppDestination.MUSIC)
        val moreListed = MoreSectionsPolicy.sections.toSet()

        assertTrue(
            "вкладки бара не могут попасть в общий список: $barOwned ∩ $moreListed",
            barOwned.intersect(moreListed).isEmpty(),
        )
        val missing = AppDestination.entries.toSet() - barOwned - moreListed
        assertTrue("разделы потеряны в навигации: $missing", missing.isEmpty())
        assertEquals(
            "список «Ещё» не должен содержать повторов",
            MoreSectionsPolicy.sections.size,
            moreListed.size,
        )
    }

    @Test
    fun `group order is work then knowledge then system`() {
        val groups = MoreSectionsPolicy.groups()

        assertEquals(
            listOf(
                MoreSectionsPolicy.MoreGroup.WORK,
                MoreSectionsPolicy.MoreGroup.KNOWLEDGE,
                MoreSectionsPolicy.MoreGroup.SYSTEM,
            ),
            groups.map { it.first },
        )
    }

    @Test
    fun `groups partition the list without losses`() {
        val grouped = MoreSectionsPolicy.groups().flatMap { it.second }

        assertEquals(
            "группировка не должна терять или дублировать разделы",
            MoreSectionsPolicy.sections,
            grouped,
        )
    }

    @Test
    fun `every row has a non blank subtitle`() {
        MoreSectionsPolicy.sections.forEach { destination ->
            assertTrue(
                "у раздела ${destination.key} нет пояснения — строка списка неинформативна",
                MoreSectionsPolicy.subtitleOf(destination).isNotBlank(),
            )
        }
    }

    @Test
    fun `subtitles are distinct - identical hints make the list useless`() {
        val subtitles = MoreSectionsPolicy.sections.map { MoreSectionsPolicy.subtitleOf(it) }

        assertEquals("пояснения к разделам повторяются: $subtitles", subtitles.size, subtitles.toSet().size)
    }

    @Test
    fun `settings is the last row - it is the exit door`() {
        assertEquals(AppDestination.SETTINGS, MoreSectionsPolicy.sections.last())
    }

    @Test
    fun `more tab maps to the more tab and not to home`() {
        assertEquals(
            NavBarTab.MORE,
            NavBarPolicy.activeTabFor(NavBarPolicy.moreTabSection()),
        )
    }
}
