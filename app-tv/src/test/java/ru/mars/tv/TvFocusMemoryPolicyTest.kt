package ru.mars.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Гейт восстановления позиции D-pad.
 *
 * Ошибка здесь невидима: `requestFocus()` возвращает `false` молча, и экран просто
 * открывается без курсора — на пульте это читается как «приложение зависло». Поэтому
 * каждое правило проверяется отдельно, включая случаи, когда сохранение УСТАРЕЛО.
 */
class TvFocusMemoryPolicyTest {

    private val фокус = setOf(101, 102, 103)

    @Test
    fun `saved id wins when it still exists`() {
        assertEquals(
            102,
            TvFocusMemoryPolicy.resolve(savedId = 102, availableIds = фокус, fallbackId = 101),
        )
    }

    @Test
    fun `first entry falls back to the start point`() {
        // Нет сохранения — экран обязан иметь определённую точку старта, а не
        // неявный «первый добавленный элемент»: он зависит от порядка addView.
        assertEquals(
            101,
            TvFocusMemoryPolicy.resolve(
                savedId = TvFocusMemoryPolicy.NO_ID,
                availableIds = фокус,
                fallbackId = 101,
            ),
        )
    }

    @Test
    fun `stale id after a list shrank goes to the fallback, not nowhere`() {
        // Сохранён пятый элемент, список стал из трёх. Оставлять фокус «висим» нельзя.
        assertEquals(
            101,
            TvFocusMemoryPolicy.resolve(savedId = 999, availableIds = фокус, fallbackId = 101),
        )
    }

    @Test
    fun `no usable target returns NO_ID instead of a random element`() {
        assertEquals(
            TvFocusMemoryPolicy.NO_ID,
            TvFocusMemoryPolicy.resolve(
                savedId = 999,
                availableIds = фокус,
                fallbackId = 888,
            ),
        )
        assertEquals(
            TvFocusMemoryPolicy.NO_ID,
            TvFocusMemoryPolicy.resolve(
                savedId = TvFocusMemoryPolicy.NO_ID,
                availableIds = emptySet(),
                fallbackId = TvFocusMemoryPolicy.NO_ID,
            ),
        )
    }

    @Test
    fun `elements without an id are never saved`() {
        // id = -1 (NO_ID) или 0 не найдётся при следующем запуске, а запись -1
        // маскировалась бы под «позиция сохранена».
        assertFalse(TvFocusMemoryPolicy.shouldSave(TvFocusMemoryPolicy.NO_ID))
        assertFalse(TvFocusMemoryPolicy.shouldSave(0))
        assertTrue(TvFocusMemoryPolicy.shouldSave(101))
    }
}
