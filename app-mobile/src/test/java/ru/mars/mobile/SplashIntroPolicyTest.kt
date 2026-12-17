package ru.mars.mobile

import ru.mars.ui.MarsPulsePolicy
import ru.mars.ui.MarsSpaceShaderPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Контрактные JVM-тесты интро-политики заставки [SplashIntroPolicy].
 *
 * Политика — чистые числа и арифметика (без Android), поэтому проверяется
 * обычным JUnit. Экран [SplashActivity] лишь исполняет её решения.
 *
 * Что ловит каждая группа:
 * - геометрия ореола: центр ореола обязан совпасть с центром диска планеты
 *   в шейдере/Canvas-фоллбэке (`PLANET_CENTER_X/Y`, `PLANET_RADIUS`) — иначе
 *   «дыхание» снова оторвётся от планеты и повиснет в пустоте;
 * - компенсация трекинга: `letterSpacing` добавляет хвост после последней
 *   буквы, и слово «МАРС» визуально съезжает влево; компенсация возвращает
 *   его в центр;
 * - reduce motion: длительности и задержки обнуляются;
 * - полоса загрузки: появляется только при ожидании и не раньше порога,
 *   заполняется монотонно до 1 к верхней границе ожидания;
 * - диапазон анимации системного сплэша (рекомендация платформы ≤ 1000 мс).
 */
class SplashIntroPolicyTest {

    // ── Геометрия ореола ─────────────────────────────────────────────────────

    @Test
    fun `halo center coincides with the shader planet center`() {
        val w = 1080f
        val h = 2400f
        val minDim = minOf(w, h)
        // Шейдер: uv = (frag - 0.5*uRes)/minDim, планета в (0.0, 0.24).
        // Экранные координаты (ось Y вниз): cy = h/2 - 0.24*minDim.
        val expectedX = w * 0.5f + MarsSpaceShaderPolicy.PLANET_CENTER_X * minDim
        val expectedY = h * 0.5f - MarsSpaceShaderPolicy.PLANET_CENTER_Y * minDim
        assertEquals(expectedX, SplashIntroPolicy.haloCenterX(w, h), 0.01f)
        assertEquals(expectedY, SplashIntroPolicy.haloCenterY(w, h), 0.01f)
        assertEquals(540f, SplashIntroPolicy.haloCenterX(w, h), 0.01f)
        assertEquals(1200f - 0.24f * 1080f, SplashIntroPolicy.haloCenterY(w, h), 0.01f)
    }

    @Test
    fun `halo center follows landscape orientation`() {
        val w = 2400f
        val h = 1080f
        val minDim = minOf(w, h)
        assertEquals(w * 0.5f, SplashIntroPolicy.haloCenterX(w, h), 0.01f)
        assertEquals(h * 0.5f - MarsSpaceShaderPolicy.PLANET_CENTER_Y * minDim,
            SplashIntroPolicy.haloCenterY(w, h), 0.01f)
    }

    @Test
    fun `halo diameter is a fixed multiple of the planet disk`() {
        val minDim = 1080f
        val radius = MarsSpaceShaderPolicy.PLANET_RADIUS * minDim
        val diameter = SplashIntroPolicy.haloDiameterPx(minDim)
        // Диаметр = 2 * HALO_RADIUS_MULTIPLIER радиусов диска, а не случайное число.
        assertEquals(2f * radius * SplashIntroPolicy.HALO_RADIUS_MULTIPLIER, diameter, 0.01f)
        // 1.45 — множитель гало, которым уже рисует Canvas-фоллбэк (radius * 1.45f).
        assertEquals(1.45f, SplashIntroPolicy.HALO_RADIUS_MULTIPLIER, 0.0001f)
        assertEquals(2f * 259.2f * 1.45f, diameter, 0.01f)
        assertTrue("ореол обязан быть больше диска", diameter > 2f * radius)
    }

    @Test
    fun `halo geometry survives zero and tiny sizes`() {
        assertEquals(0f, SplashIntroPolicy.haloDiameterPx(0f), 0.0001f)
        assertEquals(0f, SplashIntroPolicy.haloCenterX(0f, 0f), 0.0001f)
        assertTrue(SplashIntroPolicy.haloDiameterPx(1f) > 0f)
    }

    // ── Компенсация трекинга слова ───────────────────────────────────────────

    @Test
    fun `tracking compensation shifts exactly the trailing spacing`() {
        // letterSpacing*textSize — хвост после последней буквы в px. Padding слева
        // увеличивает и ширину самой вью, поэтому для идеальной центровки нужен
        // ровно полный хвост, а не его половина.
        val comp = SplashIntroPolicy.trackingCompensationPx(
            textSizeSp = 28f,
            letterSpacing = 0.34f,
            scaledDensity = 2.625f,
        )
        assertEquals(0.34f * 28f * 2.625f, comp, 0.01f)
        assertEquals(24.99f, comp, 0.01f)
    }

    @Test
    fun `tracking compensation is zero when letter spacing is zero`() {
        assertEquals(0f, SplashIntroPolicy.trackingCompensationPx(28f, 0f, 2.625f), 0.0001f)
        assertEquals(0f, SplashIntroPolicy.trackingCompensationPx(28f, 0.34f, 0f), 0.0001f)
    }

    @Test
    fun `negative tracking compensation is clamped upward`() {
        // Отрицательный трекинг сдвинул бы слово влево ещё сильнее — не помогаем.
        assertTrue(SplashIntroPolicy.trackingCompensationPx(28f, -0.1f, 2.625f) >= 0f)
    }

    // ── Reduce motion ────────────────────────────────────────────────────────

    @Test
    fun `reduce motion collapses every intro duration to zero`() {
        assertEquals(0, SplashIntroPolicy.sceneRevealMs(reducedMotion = true))
        assertEquals(0, SplashIntroPolicy.wordFadeInMs(reducedMotion = true))
        assertEquals(0, SplashIntroPolicy.wordStartDelayMs(reducedMotion = true))
    }

    @Test
    fun `full motion keeps positive intro timings`() {
        assertTrue(SplashIntroPolicy.sceneRevealMs(false) > 0)
        assertTrue(SplashIntroPolicy.wordFadeInMs(false) > 0)
        assertTrue(SplashIntroPolicy.wordStartDelayMs(false) >= 0)
    }

    // ── Полоса загрузки ──────────────────────────────────────────────────────

    @Test
    fun `progress is hidden for a ready target or reduce motion`() {
        assertFalse(SplashIntroPolicy.progressVisible(0L, targetReady = true, reducedMotion = false))
        assertFalse(SplashIntroPolicy.progressVisible(1_000L, targetReady = true, reducedMotion = false))
        assertFalse(SplashIntroPolicy.progressVisible(1_000L, targetReady = false, reducedMotion = true))
        assertFalse(SplashIntroPolicy.progressVisible(1_000L, targetReady = true, reducedMotion = true))
    }

    @Test
    fun `progress appears only after the delay while waiting`() {
        assertFalse(SplashIntroPolicy.progressVisible(0L, targetReady = false, reducedMotion = false))
        assertFalse(SplashIntroPolicy.progressVisible(
            SplashIntroPolicy.PROGRESS_DELAY_MS - 1L, targetReady = false, reducedMotion = false))
        assertTrue(SplashIntroPolicy.progressVisible(
            SplashIntroPolicy.PROGRESS_DELAY_MS.toLong(), targetReady = false, reducedMotion = false))
        assertTrue(SplashIntroPolicy.progressVisible(600L, targetReady = false, reducedMotion = false))
        assertTrue(SplashIntroPolicy.progressVisible(
            SplashPolicy.MAX_VISIBLE_MS.toLong(), targetReady = false, reducedMotion = false))
    }

    @Test
    fun `progress handles negative and huge elapsed values`() {
        assertFalse(SplashIntroPolicy.progressVisible(-500L, targetReady = false, reducedMotion = false))
        assertTrue(SplashIntroPolicy.progressVisible(Long.MAX_VALUE, targetReady = false, reducedMotion = false))
        assertEquals(0f, SplashIntroPolicy.progressFraction(-500L, reducedMotion = false), 0.0001f)
        assertEquals(1f, SplashIntroPolicy.progressFraction(Long.MAX_VALUE, reducedMotion = false), 0.0001f)
    }

    @Test
    fun `progress fraction starts at zero and reaches one at the wait cap`() {
        assertEquals(0f, SplashIntroPolicy.progressFraction(0L, reducedMotion = false), 0.0001f)
        assertEquals(0f, SplashIntroPolicy.progressFraction(
            SplashIntroPolicy.PROGRESS_DELAY_MS.toLong(), reducedMotion = false), 0.0001f)
        assertEquals(1f, SplashIntroPolicy.progressFraction(
            SplashPolicy.MAX_VISIBLE_MS.toLong(), reducedMotion = false), 0.0001f)
        assertEquals(1f, SplashIntroPolicy.progressFraction(
            (SplashPolicy.MAX_VISIBLE_MS + 5000L), reducedMotion = false), 0.0001f)
        assertEquals(0f, SplashIntroPolicy.progressFraction(1000L, reducedMotion = true), 0.0001f)
    }

    @Test
    fun `progress fraction is monotonic over the wait window`() {
        var prev = -1f
        for (elapsed in 0L..(SplashPolicy.MAX_VISIBLE_MS + 300L)) {
            val f = SplashIntroPolicy.progressFraction(elapsed, reducedMotion = false)
            assertTrue("fraction out of range на $elapsed: $f", f in 0f..1f)
            assertTrue("fraction упала на $elapsed: $f < $prev", f >= prev)
            prev = f
        }
    }

    @Test
    fun `progress fraction is half way at the middle of the wait window`() {
        val span = SplashPolicy.MAX_VISIBLE_MS - SplashIntroPolicy.PROGRESS_DELAY_MS
        val mid = SplashIntroPolicy.PROGRESS_DELAY_MS + span / 2
        assertEquals(0.5f, SplashIntroPolicy.progressFraction(mid.toLong(), reducedMotion = false), 0.01f)
    }

    // ── Пульс ореола ─────────────────────────────────────────────────────────

    @Test
    fun `halo pulse starts at the peak and reaches the dark bottom half a period later`() {
        // Раньше цикл начинался с самого тёмного конца: за 0.6–0.86 с жизни
        // заставки «дыхание» успевало показать лишь тусклую четверть. Теперь
        // старт — пик, а период — общий ритм онлайн-точки (один клиент, один ритм).
        val period = SplashPolicy.PULSE_PERIOD_MS
        assertTrue("период обязан лежать в коридоре мягкости пульса",
            period in MarsPulsePolicy.MIN_PERIOD_MS..MarsPulsePolicy.MAX_PERIOD_MS)
        assertEquals(0.5f, SplashIntroPolicy.haloPulsePhase(0L), 0.0001f)
        assertEquals(0f, SplashIntroPolicy.haloPulsePhase((period / 2).toLong()), 0.0001f)
        assertEquals(0.5f, SplashIntroPolicy.haloPulsePhase(period.toLong()), 0.0001f)
    }

    @Test
    fun `halo pulse phase wraps and tolerates negative or huge elapsed`() {
        val period = SplashPolicy.PULSE_PERIOD_MS
        for (elapsed in listOf(-500L, -1L, 0L, 1L, (period * 3 + 7).toLong(), Long.MAX_VALUE)) {
            val p = SplashIntroPolicy.haloPulsePhase(elapsed)
            assertTrue("фаза вне [0,1) на $elapsed: $p", p >= 0f && p < 1f)
        }
        // Отрицательное время — та же фаза: (0.5 − (−500)/3000) mod 1 = 0.6667.
        assertEquals(0.5f + 500f / period, SplashIntroPolicy.haloPulsePhase(-500L), 0.0001f)
    }

    @Test
    fun `halo pulse is visibly brighter than the old dark start`() {
        // alphaByteAt(фаза пика 0.5) при потолке онлайн-точки = 0.5 → 128;
        // прежний старт с фазы 0 давал лишь 0.25 → 64.
        val peak = MarsPulsePolicy.alphaByteAt(
            SplashIntroPolicy.haloPulsePhase(0L), MarsPulsePolicy.ONLINE_MAX_ALPHA)
        val oldStart = MarsPulsePolicy.alphaByteAt(0f, MarsPulsePolicy.ONLINE_MAX_ALPHA)
        assertTrue("новый старт обязан быть ярче прежнего: $peak против $oldStart", peak > oldStart)
        assertEquals(128, peak)
    }

    // ── Константы ────────────────────────────────────────────────────────────

    @Test
    fun `progress track matches the agreed shape`() {
        assertEquals(2, SplashIntroPolicy.PROGRESS_THICKNESS_DP)
        assertEquals(96, SplashIntroPolicy.PROGRESS_WIDTH_DP)
        assertEquals(250, SplashIntroPolicy.PROGRESS_DELAY_MS)
        assertTrue("порог появления полосы обязан быть внутри окна ожидания",
            SplashIntroPolicy.PROGRESS_DELAY_MS in 1 until SplashPolicy.MAX_VISIBLE_MS)
    }

    @Test
    fun `splash icon pulse fits the platform recommendation`() {
        assertTrue("рекомендация платформы — не длиннее 1000 мс",
            SplashIntroPolicy.SPLASH_ICON_PULSE_MS in 300..1000)
        assertEquals(700, SplashIntroPolicy.SPLASH_ICON_PULSE_MS)
    }
}
