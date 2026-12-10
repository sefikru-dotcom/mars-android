package ru.mars.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Геометрия расширенных тач-целей.
 *
 * Дефект, ради которого появилась политика: иконочные кнопки рисовались
 * 30–34 dp (25 штук на 34 dp по замеру), палец по ним промахивался. Решение
 * Material — не раздувать кнопку, а расширить зону нажатия до 48 dp.
 *
 * Здесь проверяется именно то, что нельзя увидеть на скриншоте: попадёт ли
 * касание в нужную кнопку, когда расширенные зоны соседей перекрываются.
 */
class TouchTargetPolicyTest {

    private fun target(cx: Int, cy: Int, size: Int) =
        TouchTargetPolicy.Target(cx - size / 2, cy - size / 2, cx + size / 2, cy + size / 2)

    // ---- Расширение ----

    @Test
    fun `маленькая цель расширяется до порога, центр сохраняется`() {
        val expanded = TouchTargetPolicy.expand(0, 0, 34, 34, 48)
        assertEquals("ширина должна стать 48", 48, expanded.right - expanded.left)
        assertEquals("высота должна стать 48", 48, expanded.bottom - expanded.top)
        assertEquals("центр по X не должен сдвинуться", 17, expanded.centerX)
        assertEquals("центр по Y не должен сдвинуться", 17, expanded.centerY)
    }

    @Test
    fun `крупная цель не ужимается`() {
        val same = TouchTargetPolicy.expand(0, 0, 56, 56, 48)
        assertEquals(0, same.left)
        assertEquals(56, same.right)
    }

    @Test
    fun `расширение неотрицательно при равной стороне`() {
        val same = TouchTargetPolicy.expand(10, 20, 58, 68, 48)
        assertEquals(10, same.left)
        assertEquals(58, same.right)
    }

    // ---- Выбор цели ----

    @Test
    fun `точка в единственной цели возвращает её индекс`() {
        val targets = listOf(target(cx = 24, cy = 24, size = 48))
        assertEquals(0, TouchTargetPolicy.resolve(targets, 24, 24))
    }

    @Test
    fun `точка вне всех целей возвращает минус один`() {
        val targets = listOf(target(cx = 24, cy = 24, size = 48))
        assertEquals(-1, TouchTargetPolicy.resolve(targets, 500, 500))
    }

    @Test
    fun `при перекрытии зон выбирается ближайшая по центру`() {
        // Ряд кнопок 34 dp с целью 48 dp: зоны соседей перекрываются на 14 dp.
        // Палец на x=45 ближе к правой кнопке (центр 58), хотя формально попал
        // в обе — без выбора по расстоянию сработала бы первая в списке.
        val left = TouchTargetPolicy.expand(7, 0, 41, 34, 48)   // центр 24
        val right = TouchTargetPolicy.expand(41, 0, 75, 34, 48) // центр 58
        val targets = listOf(left, right)
        assertEquals(1, TouchTargetPolicy.resolve(targets, 45, 17))
        // Левая половина — левая кнопка.
        assertEquals(0, TouchTargetPolicy.resolve(targets, 20, 17))
    }

    @Test
    fun `ровно посередине выигрывает первая цель`() {
        // Нейтральная точка (x=41 — середина между центрами 24 и 58): расстояния
        // равны, и важен детерминированный ответ, а не «как получится».
        val left = TouchTargetPolicy.expand(7, 0, 41, 34, 48)
        val right = TouchTargetPolicy.expand(41, 0, 75, 34, 48)
        assertEquals(0, TouchTargetPolicy.resolve(listOf(left, right), 41, 17))
    }

    @Test
    fun `вертикальное смещение тоже учитывается`() {
        val upper = target(cx = 100, cy = 20, size = 48)
        val lower = target(cx = 100, cy = 60, size = 48)
        val targets = listOf(upper, lower)
        assertEquals(0, TouchTargetPolicy.resolve(targets, 100, 30))
        assertEquals(1, TouchTargetPolicy.resolve(targets, 100, 50))
    }

    @Test
    fun `цель включает верхнюю границу и исключает нижнюю`() {
        val t = TouchTargetPolicy.Target(0, 0, 48, 48)
        assertTrue(t.contains(0, 0))
        assertTrue(t.contains(47, 47))
        assertFalse("правый край не принадлежит цели", t.contains(48, 47))
        assertFalse("нижний край не принадлежит цели", t.contains(47, 48))
    }

    @Test
    fun `пустой список целей не падает`() {
        assertEquals(-1, TouchTargetPolicy.resolve(emptyList(), 10, 10))
    }
}
