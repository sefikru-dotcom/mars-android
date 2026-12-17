package ru.mars.ui

/**
 * Политика «всплытия» живой сцены при запуске экрана [MarsSpaceBackgroundView.playSceneReveal].
 *
 * Зачем: GL-слой поднимается отложенно — после attach, на первом кадре после раскладки
 * ([MarsSpaceBackgroundView.ensureGlSurface]), и первый кадр шейдера приходит через
 * десятки-сотни миллисекунд (создание EGL-контекста + компиляция программы). Без
 * завесы человек видит обсидиан, затем — сразу готовую сцену рывком.
 *
 * Как маскируем: поверх GL-слоя лежит непрозрачная «вуаль» цвета фона окна; когда
 * приходит первый кадр сцены, вуаль гаснет 1 → 0, а сама сцена слегка наезжает
 * 0.96 → 1.0 вокруг диска планеты. Оба свойства ведёт одна кривая (ease-out):
 * вуаль = 1 − progress, масштаб = SCALE_FROM + (1 − SCALE_FROM) · progress.
 *
 * Почему не анимируем alpha самого SurfaceView: на Android до API 34 alpha
 * SurfaceView игнорируется (поддерживается только с UPSIDE_DOWN_CAKE), а minSdk
 * клиента — 28. translate/scale работают с API 24, поэтому масштаб — на GL-view,
 * а «прозрачность» — на обычном View-вуали поверх.
 *
 * Геометрия пивота/вуали привязана к центру планеты шейдера
 * ([MarsSpaceShaderPolicy.PLANET_CENTER_X]/[MarsSpaceShaderPolicy.PLANET_CENTER_Y]):
 * сцена «наезжает» на диск, а не на произвольную точку экрана.
 *
 * Чистые функции без Android — покрыты JVM-тестом [MarsSceneRevealPolicyTest].
 */
object MarsSceneRevealPolicy {

    /** Длительность всплытия сцены, мс. Заметно, но короче минимального показа заставки (600). */
    const val REVEAL_MS: Int = 350

    /** Стартовый масштаб сцены (лёгкий наезд, не «ужим»). */
    const val SCALE_FROM: Float = 0.96f

    /**
     * Прогресс кривой на доле времени [t] ∈ [0,1]: cubic ease-out `1 − (1 − t)^3`.
     * Первая половина времени даёт 87.5 % пути — сцена «садится» и успокаивается,
     * а не долетает рывком в последний момент.
     */
    fun progress(t: Float): Float {
        val x = if (t.isNaN()) 0f else t.coerceIn(0f, 1f)
        val inv = 1f - x
        return 1f - inv * inv * inv
    }

    /** Масштаб сцены для прогресса [t]: [SCALE_FROM] → 1.0. */
    fun scaleFor(t: Float): Float = SCALE_FROM + (1f - SCALE_FROM) * progress(t)

    /** Альфа вуали для прогресса [t]: 1 (непрозрачна) → 0 (сцена открыта). */
    fun veilAlphaFor(t: Float): Float = 1f - progress(t)

    /** Экранный X центра планеты шейдера для [width] × [height]: центр + смещение × minDim. */
    fun pivotX(width: Float, height: Float): Float {
        if (width <= 0f || height <= 0f) return 0f
        return width * 0.5f + MarsSpaceShaderPolicy.PLANET_CENTER_X * minOf(width, height)
    }

    /** Экранный Y центра планеты шейдера (ось Y вниз): центр − смещение × minDim. */
    fun pivotY(width: Float, height: Float): Float {
        if (width <= 0f || height <= 0f) return 0f
        return height * 0.5f - MarsSpaceShaderPolicy.PLANET_CENTER_Y * minOf(width, height)
    }
}
