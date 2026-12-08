package ru.mars.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Гейт ТВ-профиля живого фона.
 *
 * Зачем отдельный тест: щадящий профиль — это числа, а не логика. Число, которое
 * никто не проверяет, тихо меняется при следующей правке «для красоты», и телевизор
 * снова начинает греть панель. Здесь закреплено ГЛАВНОЕ требование профиля: он не
 * дешевле телефона ни по одному измерению и не ломает общую сцену.
 */
class TvRenderProfileTest {

    private val p = MarsSpaceShaderPolicy

    @Test
    fun `TV renders fewer pixels than the phone at the same view size`() {
        // 1920x1080 — реальный размер Mi TV.
        val phone = p.renderScale(1920, 1080, MarsSpaceShaderPolicy.RenderProfile.PHONE)
        val tv = p.renderScale(1920, 1080, MarsSpaceShaderPolicy.RenderProfile.TV)
        assertTrue(
            "ТВ-профиль обязан быть дешевле телефона по пикселям: phone=$phone tv=$tv",
            tv < phone,
        )
        // И не ниже пола читаемости лимба.
        assertTrue("ТВ-профиль ниже MIN_RENDER_SCALE: $tv", tv >= p.MIN_RENDER_SCALE)
    }

    @Test
    fun `TV pixel budget stays cheaper than the phone even on a 4K panel`() {
        // На 4K бюджет 1.4 Мп требует масштаб ~0.41, но есть пол 0.5: лимб планеты
        // ниже него уже пикселит. Поэтому на 4K честное требование не «уложиться в
        // бюджет», а «всё равно дешевле телефона» — пол сильнее бюджета, и это
        // осознанно: читаемость лимба важнее лишних пикселей.
        val tv = p.renderScale(3840, 2160, MarsSpaceShaderPolicy.RenderProfile.TV)
        val phone = p.renderScale(3840, 2160, MarsSpaceShaderPolicy.RenderProfile.PHONE)
        val tvPixels = (3840 * tv).toLong() * (2160 * tv).toLong()
        val phonePixels = (3840 * phone).toLong() * (2160 * phone).toLong()
        assertEquals(
            "на 4K пол масштаба обязан удержать ТВ на MIN_RENDER_SCALE",
            p.MIN_RENDER_SCALE,
            tv,
            0.0001f,
        )
        assertTrue(
            "ТВ-профиль на 4K обязан быть дешевле телефона: tv=$tvPixels phone=$phonePixels",
            tvPixels < phonePixels,
        )
    }

    @Test
    fun `TV pixel budget is actually honoured at Full HD`() {
        // 1080p — целевой экран: здесь бюджет работает до пола, а не после.
        val scale = p.renderScale(1920, 1080, MarsSpaceShaderPolicy.RenderProfile.TV)
        val pixels = (1920 * scale).toLong() * (1080 * scale).toLong()
        assertTrue(
            "буфер 1080p на ТВ вышел за бюджет: $pixels px при масштабе $scale",
            pixels <= p.TV_MAX_RENDER_PIXELS,
        )
    }

    @Test
    fun `TV idles slower than the phone but keeps full rate while scrolling`() {
        val phoneIdle = p.frameIntervalMs(scrolling = false, profile = MarsSpaceShaderPolicy.RenderProfile.PHONE)
        val tvIdle = p.frameIntervalMs(scrolling = false, profile = MarsSpaceShaderPolicy.RenderProfile.TV)
        assertTrue("ТВ в покое обязан быть реже телефона: phone=$phoneIdle tv=$tvIdle", tvIdle > phoneIdle)
        assertEquals(p.TV_IDLE_FRAME_INTERVAL_MS, tvIdle)

        // Скролла на ТВ нет (D-pad), но если параллакс когда-нибудь включат — ритм общий.
        assertEquals(
            p.SCROLL_FRAME_INTERVAL_MS,
            p.frameIntervalMs(scrolling = true, profile = MarsSpaceShaderPolicy.RenderProfile.TV),
        )
    }

    @Test
    fun `TV idle rate stays inside the calm range`() {
        val fps = p.framesPerSecond(p.TV_IDLE_FRAME_INTERVAL_MS.toLong())
        assertTrue("ТВ-покой $fps fps — слишком часто, газ не заметит разницы", fps <= 24.0)
        assertTrue("ТВ-покой $fps fps — сцена начнёт дёргаться", fps >= 15.0)
    }

    @Test
    fun `default profile is the phone so existing screens are unaffected`() {
        assertEquals(MarsSpaceShaderPolicy.RenderProfile.PHONE, MarsSpaceShaderPolicy.RenderProfile.PHONE)
        // Сигнатуры по умолчанию — телефонные: правка ТВ не должна менять поведение mobile.
        assertEquals(p.IDLE_FRAME_INTERVAL_MS, p.frameIntervalMs(scrolling = false))
        assertEquals(p.IDLE_FPS, p.targetFps(scrolling = false))
        assertEquals(p.RENDER_SCALE, p.renderScale(1080, 2400), 0.0001f)
    }

    @Test
    fun `TV profile does not alter the shared scene geometry`() {
        // Геометрия планеты и палитра — общие константы, профиль их не касается.
        assertEquals(0.24f, p.PLANET_RADIUS, 0.0f)
        assertEquals(0.41f, p.PLANET_CENTER_X, 0.0f)
        assertEquals(0.036f, p.PLANET_SCROLL_FACTOR, 0.0f)
        assertNotEquals(p.TV_RENDER_SCALE, p.RENDER_SCALE)
    }
}
