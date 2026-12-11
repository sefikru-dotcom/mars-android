package ru.mars.mobile

import android.content.SharedPreferences

/**
 * Снимок настроек воспроизведения (волна 40): скорость, ручная кривая эквалайзера,
 * Virtualizer и таймер сна. Неизменяемый; переходы валидирует [MusicPlaybackPolicy].
 */
data class MusicPlaybackState(
    val speed: Float = 1.0f,
    /** Ручная кривая 5 полос в дБ; null = используется пресет. */
    val eqCurveDb: IntArray? = null,
    val virtualizerStrength: Int = 0,
    /** Таймер сна в минутах; 0 = выключен (сбрасывается при смерти процесса). */
    val sleepTimerMinutes: Int = 0,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MusicPlaybackState) return false
        return speed == other.speed &&
            eqCurveDb.contentEquals(other.eqCurveDb) &&
            virtualizerStrength == other.virtualizerStrength &&
            sleepTimerMinutes == other.sleepTimerMinutes
    }

    override fun hashCode(): Int {
        var result = speed.hashCode()
        result = 31 * result + (eqCurveDb?.contentHashCode() ?: 0)
        result = 31 * result + virtualizerStrength
        result = 31 * result + sleepTimerMinutes
        return result
    }
}

/** Порт persistence настроек воспроизведения; приложение реализует через SharedPreferences. */
interface MusicPlaybackStorage {
    fun load(): MusicPlaybackState
    fun save(state: MusicPlaybackState)
}

/**
 * SharedPreferences-реализация [MusicPlaybackStorage] для приватного файла
 * `mars-music-playback`. Повреждённые значения деградируют через
 * [MusicPlaybackPolicy], а не падают.
 */
class PrefsMusicPlaybackStorage(private val prefs: SharedPreferences) : MusicPlaybackStorage {
    override fun load(): MusicPlaybackState = MusicPlaybackState(
        speed = MusicPlaybackPolicy.speedFromString(prefs.getString(KEY_SPEED, null)),
        eqCurveDb = loadCurve(prefs.getString(KEY_EQ_CURVE, null)),
        virtualizerStrength = AudioFxPolicy.sanitizeStrength(
            prefs.getInt(KEY_VIRTUALIZER, 0)
        ),
        sleepTimerMinutes = prefs.getInt(KEY_SLEEP_TIMER, 0).coerceIn(0, 24 * 60),
    )

    override fun save(state: MusicPlaybackState) {
        val clean = MusicPlaybackPolicy.sanitizePlaybackState(state)
        prefs.edit()
            .putString(KEY_SPEED, MusicPlaybackPolicy.speedToString(clean.speed))
            .putString(KEY_EQ_CURVE, saveCurve(clean.eqCurveDb))
            .putInt(KEY_VIRTUALIZER, clean.virtualizerStrength)
            .putInt(KEY_SLEEP_TIMER, clean.sleepTimerMinutes)
            .apply()
    }

    private fun loadCurve(raw: String?): IntArray? {
        if (raw.isNullOrBlank()) return null
        // Формат «dB,dB,dB,dB,dB»; битые части → 0. Пустая кривая = пресет.
        val parts = raw.split(',')
        if (parts.size != MusicPlaybackPolicy.EQ_BANDS) return null
        return IntArray(MusicPlaybackPolicy.EQ_BANDS) { i -> parts[i].trim().toIntOrNull() ?: 0 }
    }

    private fun saveCurve(curve: IntArray?): String? =
        curve?.joinToString(",") ?: ""

    private companion object {
        const val KEY_SPEED = "playback_speed"
        const val KEY_EQ_CURVE = "eq_curve_db"
        const val KEY_VIRTUALIZER = "virtualizer_strength"
        const val KEY_SLEEP_TIMER = "sleep_timer_minutes"
    }
}

/**
 * Настройки воспроизведения поверх [storage]: каждая мутация проходит через
 * [MusicPlaybackPolicy.sanitizePlaybackState] и сразу сохраняется, поэтому
 * [state] всегда валиден и переживает перезапуск процесса.
 */
class MusicPlaybackSettings(private val storage: MusicPlaybackStorage) {
    var state: MusicPlaybackState = MusicPlaybackPolicy.sanitizePlaybackState(storage.load())
        private set

    /** Скорость воспроизведения (ближайшая из доступных); возвращает новое состояние. */
    fun setSpeed(speed: Float): MusicPlaybackState =
        update { it.copy(speed = MusicPlaybackPolicy.sanitizeSpeed(speed)) }

    /**
     * Ручная кривая эквалайзера (зажимается в допустимый диапазон полос).
     * null — вернуться к пресету.
     */
    fun setEqCurve(curveDb: IntArray?): MusicPlaybackState =
        update { it.copy(eqCurveDb = curveDb?.let { MusicPlaybackPolicy.sanitizeEqCurve(it) }) }

    /** Сила Virtualizer 0..1000 (0 = выключен); возвращает новое состояние. */
    fun setVirtualizer(strength: Int): MusicPlaybackState =
        update { it.copy(virtualizerStrength = AudioFxPolicy.sanitizeStrength(strength)) }

    /** Таймер сна в минутах (0 = выключен); возвращает новое состояние. */
    fun setSleepTimer(minutes: Int): MusicPlaybackState =
        update { it.copy(sleepTimerMinutes = minutes.coerceAtLeast(0)) }

    private fun update(transform: (MusicPlaybackState) -> MusicPlaybackState): MusicPlaybackState {
        state = MusicPlaybackPolicy.sanitizePlaybackState(transform(state))
        storage.save(state)
        return state
    }
}
