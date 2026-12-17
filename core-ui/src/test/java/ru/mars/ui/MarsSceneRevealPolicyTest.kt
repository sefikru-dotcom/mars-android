package ru.mars.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Контракт политики всплытия живой сцены [MarsSceneRevealPolicy].
 *
 * Сцена появляется не рывком: слой-вуаль цвета фона гаснет от 1 к 0, а сам
 * GL-слой слегка наезжает 0.96 → 1.0 вокруг диска планеты. Это маскирует
 * момент подъёма GL-контекста (первый кадр приходит через десятки миллисекунд
 * после attach) и убирает «мелькнул обсидиан, потом сразу готовая сцена».
 *
 * Политика — только числа и арифметика, без Android: экран/вью её исполняют.
 */
class MarsSceneRevealPolicyTest {

    @Test
    fun `constants stay in a sane corridor`() {
        assertEquals(350, MarsSceneRevealPolicy.REVEAL_MS)
        assertTrue("всплытие обязано быть заметным, но не затянутым",
            MarsSceneRevealPolicy.REVEAL_MS in 200..500)
        assertEquals(0.96f, MarsSceneRevealPolicy.SCALE_FROM, 0.0001f)
        assertTrue("масштаб старта — лишь лёгкий наезд, не ужим", MarsSceneRevealPolicy.SCALE_FROM in 0.9f..1f)
    }

    @Test
    fun `progress starts at zero and ends at one`() {
        assertEquals(0f, MarsSceneRevealPolicy.progress(0f), 0.0001f)
        assertEquals(1f, MarsSceneRevealPolicy.progress(1f), 0.0001f)
    }

    @Test
    fun `progress is monotonic and stays in range`() {
        var prev = -1f
        for (i in 0..100) {
            val p = MarsSceneRevealPolicy.progress(i / 100f)
            assertTrue("выход за [0,1] на $i: $p", p in 0f..1f)
            assertTrue("немонотонность на $i: $p < $prev", p >= prev)
            prev = p
        }
    }

    @Test
    fun `progress eases out so the scene settles rather than slams`() {
        // При decelerate первая половина времени даёт больше половины пути.
        assertTrue("ожидался ease-out", MarsSceneRevealPolicy.progress(0.5f) > 0.5f)
        assertEquals(0.875f, MarsSceneRevealPolicy.progress(0.5f), 0.001f)
    }

    @Test
    fun `progress clamps garbage input`() {
        assertEquals(0f, MarsSceneRevealPolicy.progress(-3f), 0.0001f)
        assertEquals(1f, MarsSceneRevealPolicy.progress(7f), 0.0001f)
        assertEquals(0f, MarsSceneRevealPolicy.progress(Float.NaN), 0.0001f)
        assertEquals(0f, MarsSceneRevealPolicy.progress(Float.NEGATIVE_INFINITY), 0.0001f)
        assertEquals(1f, MarsSceneRevealPolicy.progress(Float.POSITIVE_INFINITY), 0.0001f)
    }

    @Test
    fun `scale starts at SCALE_FROM and ends at one`() {
        assertEquals(0.96f, MarsSceneRevealPolicy.scaleFor(0f), 0.0001f)
        assertEquals(1f, MarsSceneRevealPolicy.scaleFor(1f), 0.0001f)
        // Та же ease-out кривая, что у вуали: в середине времени пройдено 87.5 % пути.
        assertEquals(0.96f + 0.04f * 0.875f, MarsSceneRevealPolicy.scaleFor(0.5f), 0.0001f)
    }

    @Test
    fun `veil alpha starts opaque and ends fully transparent`() {
        assertEquals(1f, MarsSceneRevealPolicy.veilAlphaFor(0f), 0.0001f)
        assertEquals(0f, MarsSceneRevealPolicy.veilAlphaFor(1f), 0.0001f)
        // Вуаль — дополнение к прогрессу (ease-out), поэтому в середине времени
        // она уже почти прозрачна: 1 - 0.875 = 0.125.
        assertEquals(0.125f, MarsSceneRevealPolicy.veilAlphaFor(0.5f), 0.0001f)
    }

    @Test
    fun `scale and veil clamp garbage progress`() {
        assertEquals(0.96f, MarsSceneRevealPolicy.scaleFor(Float.NaN), 0.0001f)
        assertEquals(1f, MarsSceneRevealPolicy.scaleFor(9f), 0.0001f)
        assertEquals(1f, MarsSceneRevealPolicy.veilAlphaFor(-1f), 0.0001f)
        assertEquals(0f, MarsSceneRevealPolicy.veilAlphaFor(9f), 0.0001f)
    }

    @Test
    fun `pivot is the shader planet center in screen coordinates`() {
        val w = 1080f
        val h = 2400f
        val minDim = minOf(w, h)
        assertEquals(w * 0.5f + MarsSpaceShaderPolicy.PLANET_CENTER_X * minDim,
            MarsSceneRevealPolicy.pivotX(w, h), 0.01f)
        assertEquals(h * 0.5f - MarsSpaceShaderPolicy.PLANET_CENTER_Y * minDim,
            MarsSceneRevealPolicy.pivotY(w, h), 0.01f)
        assertEquals(540f, MarsSceneRevealPolicy.pivotX(w, h), 0.01f)
        assertEquals(1200f - 0.24f * 1080f, MarsSceneRevealPolicy.pivotY(w, h), 0.01f)
    }

    @Test
    fun `pivot follows landscape orientation`() {
        val w = 2400f
        val h = 1080f
        assertEquals(1200f, MarsSceneRevealPolicy.pivotX(w, h), 0.01f)
        assertEquals(540f - 0.24f * 1080f, MarsSceneRevealPolicy.pivotY(w, h), 0.01f)
    }

    @Test
    fun `pivot survives zero and negative sizes`() {
        assertEquals(0f, MarsSceneRevealPolicy.pivotX(0f, 0f), 0.0001f)
        assertEquals(0f, MarsSceneRevealPolicy.pivotY(0f, 0f), 0.0001f)
        assertEquals(0f, MarsSceneRevealPolicy.pivotX(-10f, -20f), 0.0001f)
        assertEquals(0f, MarsSceneRevealPolicy.pivotY(-10f, -20f), 0.0001f)
    }
}
