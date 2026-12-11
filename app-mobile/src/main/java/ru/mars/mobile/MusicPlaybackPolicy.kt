package ru.mars.mobile

import kotlin.math.roundToInt

/**
 * Чистая доменная логика воспроизведения музыки (Android-free, для JVM-тестов):
 * скорость воспроизведения, фейд при старте/паузе, таймер сна и ручная кривая
 * 5-полосного эквалайзера. View-слой здесь ничего не решает — только применяет
 * результаты этих функций.
 */
object MusicPlaybackPolicy {

    // --- Скорость воспроизведения ---

    /** Доступные скорости (множитель темпа); 1.0 — обычное воспроизведение. */
    val SPEED_OPTIONS: List<Float> = listOf(0.75f, 1.0f, 1.25f, 1.5f)

    /** Ближайшая допустимая скорость; мусор деградирует в 1.0. */
    fun sanitizeSpeed(raw: Float): Float =
        if (raw.isNaN()) 1.0f
        else SPEED_OPTIONS.minByOrNull { kotlin.math.abs(it - raw) } ?: 1.0f

    /** Сохраняемое строковое представление скорости (для SharedPreferences). */
    fun speedToString(speed: Float): String = sanitizeSpeed(speed).toString()

    /** Восстанавливает скорость из строки; «мусор» → 1.0. */
    fun speedFromString(raw: String?): Float = sanitizeSpeed(raw?.toFloatOrNull() ?: 1.0f)

    // --- Фейд при старте/паузе ---

    /**
     * Длительность фейда громкости в мс при старте и паузе (ramp 0→V и V→0).
     * ExoPlayer не имеет встроенного кроссфейда между треками, поэтому честная
     * альтернатива — короткий фейд на границах play/pause, без слышимых щелчков.
     */
    const val FADE_MS = 250

    /**
     * Громкость в момент [elapsedMs] фейда длительностью [fadeMs]:
     * линейный ramp от 0 до 1 (fade-in) — для fade-out вызывай 1 - fadeVolume.
     * Результат зажат в 0..1, отрицательное/просроченное время даёт крайнее значение.
     */
    fun fadeVolume(elapsedMs: Int, fadeMs: Int = FADE_MS): Float {
        if (fadeMs <= 0) return 1f
        return (elapsedMs.toFloat() / fadeMs).coerceIn(0f, 1f)
    }

    // --- Таймер сна ---

    /** Варианты таймера сна: минуты до автопаузы; 0 = выключен. */
    val SLEEP_TIMER_MINUTES: List<Int> = listOf(0, 30, 60, 90)

    /** Момент (System.currentTimeMillis) автопаузы для таймера [minutes]; null = выключен. */
    fun sleepDeadlineMillis(minutes: Int, nowMs: Long): Long? =
        if (minutes <= 0) null else nowMs + minutes * 60_000L

    /** Сколько осталось до автопаузы; null = таймер не задан. */
    fun sleepRemainingMs(deadlineMs: Long?, nowMs: Long): Long? =
        deadlineMs?.let { (it - nowMs).coerceAtLeast(0L) }

    // --- Ручная кривая 5-полосного эквалайзера ---

    /** Число полос ручного эквалайзера поверх пресетов. */
    const val EQ_BANDS = 5

    /**
     * Центральные частоты полос в Гц (стандартный набор Android Equalizer
     * для телефонов: 60 / 230 / 910 / 3.6k / 14k).
     */
    val EQ_BAND_HZ: IntArray = intArrayOf(60, 230, 910, 3600, 14000)

    /** Допустимый диапазон усиления одной полосы в дБ (потолок — типичный bandLevelRange). */
    const val EQ_MIN_DB = -15
    const val EQ_MAX_DB = 15

    /** Зажимает ручную кривую в допустимый диапазон; длина всегда [EQ_BANDS]. */
    fun sanitizeEqCurve(raw: IntArray?): IntArray {
        if (raw == null) return IntArray(EQ_BANDS)
        return IntArray(EQ_BANDS) { i ->
            (if (i < raw.size) raw[i] else 0).coerceIn(EQ_MIN_DB, EQ_MAX_DB)
        }
    }

    /**
     * Ручная кривая переводит пресет в «Свой» (см. [AudioFxPolicy.isCustomCurve]):
     * сравниваем с кривой пресета побайтово. null/дефолтная кривая = пресет не тронут.
     */
    fun isCustomCurve(curve: IntArray?, preset: AudioFxPreset): Boolean {
        val clean = sanitizeEqCurve(curve)
        return !clean.contentEquals(preset.curveDb.copyOf(EQ_BANDS))
    }

    /**
     * Уровни полос в миллибелах для ПРОИЗВОЛЬНОЙ кривой [curveDb] под [numBands]
     * аппаратных полос — та же интерполяция, что и для пресетов, но без жёсткой
     * привязки к пресету: ручная правка любого ползунка сразу даёт честные уровни.
     */
    fun customBandLevelsMb(curveDb: IntArray, numBands: Int, minMb: Int, maxMb: Int): ShortArray {
        if (numBands <= 0) return ShortArray(0)
        val curve = sanitizeEqCurve(curveDb)
        val lo = minOf(minMb, maxMb)
        val hi = maxOf(minMb, maxMb)
        return ShortArray(numBands) { band ->
            val pos = if (numBands == 1) {
                (EQ_BANDS - 1) / 2.0
            } else {
                band.toDouble() * (EQ_BANDS - 1) / (numBands - 1)
            }
            val db = interpolate(curve, pos)
            (db * AudioFxPolicy.DB_TO_MILLIBELS).roundToInt().coerceIn(lo, hi).toShort()
        }
    }

    /** Линейная интерполяция кривой из [EQ_BANDS] точек в позиции [pos]. */
    private fun interpolate(curve: IntArray, pos: Double): Double {
        val index = pos.toInt().coerceIn(0, curve.size - 2)
        val fraction = pos - index
        return curve[index] + (curve[index + 1] - curve[index]) * fraction
    }

    /** Приводит произвольное состояние воспроизведения к валидному. */
    fun sanitizePlaybackState(state: MusicPlaybackState): MusicPlaybackState =
        state.copy(
            speed = sanitizeSpeed(state.speed),
            eqCurveDb = state.eqCurveDb?.let { sanitizeEqCurve(it) },
            virtualizerStrength = AudioFxPolicy.sanitizeStrength(state.virtualizerStrength),
            sleepTimerMinutes = state.sleepTimerMinutes.coerceAtLeast(0),
        )
}
