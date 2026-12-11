package ru.mars.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Состояние связи на главной теперь выражает блок «Чат» (число диалогов в
 * шапке), поэтому склонение «диалогов» переехало в [HomeChatPolicy] —
 * проверяем, что единый словарь не разъехался.
 */
class HomeStatusBlocksTest {

    @Test
    fun `склонение диалогов из HomeChatPolicy`() {
        assertEquals("диалог", HomeChatPolicy.pluralDialogs(1))
        assertEquals("диалог", HomeChatPolicy.pluralDialogs(21))
        assertEquals("диалог", HomeChatPolicy.pluralDialogs(101))
        assertEquals("диалога", HomeChatPolicy.pluralDialogs(2))
        assertEquals("диалога", HomeChatPolicy.pluralDialogs(4))
        assertEquals("диалога", HomeChatPolicy.pluralDialogs(22))
        assertEquals("диалогов", HomeChatPolicy.pluralDialogs(5))
        assertEquals("диалогов", HomeChatPolicy.pluralDialogs(11))
        assertEquals("диалогов", HomeChatPolicy.pluralDialogs(0))
        listOf(11, 12, 13, 14, 111, 112, 113, 114).forEach { n ->
            assertEquals("для $n", "диалогов", HomeChatPolicy.pluralDialogs(n))
        }
    }

    @Test
    fun `бейдж живого хода`() {
        assertEquals("Идёт ход", HomeChatPolicy.liveBadgeLabel())
    }
}
