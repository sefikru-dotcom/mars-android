package ru.mars.mobile

import ru.mars.ui.MarsSceneRevealPolicy
import ru.mars.ui.MarsSpaceShaderPolicy
import kotlin.math.floor

/**
 * Политика интро-анимации брендовой заставки [SplashActivity].
 *
 * Чистые числа и арифметика (без Android): экран лишь исполняет решения, а тесты
 * [SplashIntroPolicyTest] проверяют границы без эмулятора.
 *
 * Что здесь живёт и почему:
 *  - геометрия ореола — «дыхание» атмосферы вокруг диска планеты. Центр и размер
 *    выводятся из констант шейдера ([MarsSpaceShaderPolicy.PLANET_RADIUS],
 *    [MarsSpaceShaderPolicy.PLANET_CENTER_X] / [MarsSpaceShaderPolicy.PLANET_CENTER_Y]),
 *    а не из литералов: раньше ореол стоял в колонке с текстом, на 70 % высоты,
 *    и пульсировал в пустоте, не касаясь планеты;
 *  - компенсация трекинга слова «МАРС»: `letterSpacing` добавляет хвост после
 *    последней буквы, и при `Gravity.CENTER` слово визуально съезжает влево;
 *    левый padding на величину хвоста возвращает его в центр;
 *  - старт фазы пульса с пика ([haloPulsePhase]): прежний цикл начинался с самого
 *    тёмного конца, а заставка живёт 0.6–0.86 с при периоде 3 с — «дыхание»
 *    успевало показать только тусклую четверть. Фаза идёт К НАЗАД от пика
 *    (0.5 − t/период), поэтому в первом кадре ореол максимально ярок и плавно
 *    гаснет к половине периода;
 *  - тайминги интро: сцена всплывает по [MarsSceneRevealPolicy], слово проявляется
 *    с небольшой задержкой; при reduce motion всё это обнуляется;
 *  - полоса загрузки: тонкая (2 dp) полоска под словом, появляется только если
 *    ожидание credential тянется дольше [PROGRESS_DELAY_MS]; заполняется
 *    монотонно к верхней границе ожидания [SplashPolicy.MAX_VISIBLE_MS] и служит
 *    признаком жизни, когда ждём keystore.
 */
object SplashIntroPolicy {

    // ── Ореол вокруг планеты ────────────────────────────────────────────────

    /**
     * Период пульса ореола заставки: общий ритм онлайн-точки клиента
     * ([SplashPolicy.PULSE_PERIOD_MS] = 3000 мс). Свой период развёл бы два
     * индикатора на одном экране вразнобой.
     */
    const val PULSE_PERIOD_MS: Int = SplashPolicy.PULSE_PERIOD_MS

    /**
     * Радиус ореола как множитель радиуса диска: 1.45 — та же пена
     * атмосферного гало, что рисует Canvas-фоллбэк (`radius * 1.45f` в
     * `CanvasBackdrop.drawMars`). Внутренние точки кольца (0.66 / 0.80 от
     * радиуса ореола) тогда приходятся на 0.96R и 1.16R — снаружи лимба.
     */
    const val HALO_RADIUS_MULTIPLIER: Float = 1.45f

    /** Диаметр ореола в px для [minDim] — короткой стороны экрана. */
    fun haloDiameterPx(minDim: Float): Float =
        if (minDim <= 0f) 0f else 2f * MarsSpaceShaderPolicy.PLANET_RADIUS * minDim * HALO_RADIUS_MULTIPLIER

    /** Экранный X центра ореола: совпадает с центром диска планеты в шейдере. */
    fun haloCenterX(width: Float, height: Float): Float =
        MarsSceneRevealPolicy.pivotX(width, height)

    /** Экранный Y центра ореола (ось Y вниз): центр минус смещение диска вверх. */
    fun haloCenterY(width: Float, height: Float): Float =
        MarsSceneRevealPolicy.pivotY(width, height)

    /**
     * Фаза пульса ореола в [0,1) на отметке [elapsedMs] от старта заставки.
     *
     * Пик ([MarsPulsePolicy.alphaAt] берёт его на фазе 0.5) приходится на 0 мс,
     * дно — на половину периода. Отрицательное время даёт ту же фазу по модулю
     * периода; NaN/битое время не приходит, но и не ломает диапазон.
     */
    fun haloPulsePhase(elapsedMs: Long): Float {
        val period = SplashPolicy.PULSE_PERIOD_MS.toDouble()
        val raw = 0.5 - elapsedMs.toDouble() / period
        val wrapped = raw - floor(raw)
        val f = wrapped.toFloat()
        return if (!f.isFinite() || f >= 1f) 0f else f.coerceAtLeast(0f)
    }

    // ── Слово «МАРС» ────────────────────────────────────────────────────────

    /**
     * Компенсация трекинга слову в px: хвост после последней буквы равен
     * `letterSpacing × textSize` в px (textSizeSp × scaledDensity). Левый
     * padding на эту величину центрует видимые буквы по центру колонки.
     * Отрицательный трекинг не компенсируем.
     */
    fun trackingCompensationPx(textSizeSp: Float, letterSpacing: Float, scaledDensity: Float): Float {
        if (textSizeSp <= 0f || letterSpacing <= 0f || scaledDensity <= 0f) return 0f
        return letterSpacing * textSizeSp * scaledDensity
    }

    /** Длительность проявления слова, мс. */
    const val WORD_FADE_IN_MS: Int = 260

    /** Задержка проявления слова относительно старта, мс. */
    const val WORD_START_DELAY_MS: Int = 80

    /** На сколько dp слово поднимается при проявлении (снизу вверх, к месту). */
    const val WORD_RISE_DP: Int = 12

    // ── Тайминги интро (reduce motion уважается) ────────────────────────────

    /** Всплытие сцены: 350 мс или 0 при reduce motion. */
    fun sceneRevealMs(reducedMotion: Boolean): Int =
        if (reducedMotion) 0 else MarsSceneRevealPolicy.REVEAL_MS

    /** Проявление слова: 260 мс или 0 при reduce motion. */
    fun wordFadeInMs(reducedMotion: Boolean): Int =
        if (reducedMotion) 0 else WORD_FADE_IN_MS

    /** Задержка слова: 80 мс или 0 при reduce motion. */
    fun wordStartDelayMs(reducedMotion: Boolean): Int =
        if (reducedMotion) 0 else WORD_START_DELAY_MS

    // ── Полоса загрузки ────────────────────────────────────────────────────

    /** Толщина полосы, dp. */
    const val PROGRESS_THICKNESS_DP: Int = 2

    /** Ширина дорожки полосы, dp. */
    const val PROGRESS_WIDTH_DP: Int = 96

    /** Через сколько ожидания показывать полосу, мс. */
    const val PROGRESS_DELAY_MS: Int = 250

    /**
     * Показывать ли полосу загрузки: только пока ждём цель (credential) и только
     * после [PROGRESS_DELAY_MS]. Готовый таргет и reduce motion — скрыта.
     */
    fun progressVisible(elapsedMs: Long, targetReady: Boolean, reducedMotion: Boolean): Boolean =
        !reducedMotion && !targetReady && elapsedMs >= PROGRESS_DELAY_MS

    /**
     * Доля заполнения полосы 0..1 на отметке [elapsedMs]: 0 до [PROGRESS_DELAY_MS],
     * линейно 0→1 к [SplashPolicy.MAX_VISIBLE_MS], дальше 1. При reduce motion — 0.
     */
    fun progressFraction(elapsedMs: Long, reducedMotion: Boolean): Float {
        if (reducedMotion) return 0f
        val span = (SplashPolicy.MAX_VISIBLE_MS - PROGRESS_DELAY_MS).toFloat()
        if (span <= 0f) return 1f
        val done = (elapsedMs - PROGRESS_DELAY_MS).toFloat()
        return (done / span).coerceIn(0f, 1f)
    }

    // ── Системный сплэш (AVD-силуэт) ────────────────────────────────────────

    /**
     * Длительность пульса иконки системного сплэша, мс. Рекомендация платформы —
     * не длиннее 1000 мс; 700 мс укладывает один плавный цикл в окно запуска.
     */
    const val SPLASH_ICON_PULSE_MS: Int = 700
}
