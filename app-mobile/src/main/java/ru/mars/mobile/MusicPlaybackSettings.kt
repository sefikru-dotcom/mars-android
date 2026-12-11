package ru.mars.mobile

import android.content.SharedPreferences

/**
 * Снимок настроек воспроизведения (волна 40): скорость и ручная кривая эквалайзера.
 * Неизменяемый; переходы валидирует [MusicPlaybackPolicy].
 *
 * Таймера сна здесь нет намеренно: это разовое действие (одноразовый дедлайн
 * [MarsMusicPlayer.setSleepTimer]), а не настройка — восстанавливать отсчёт
 * после перезапуска было бы враньём. Virtualizer тоже не здесь: это аудиоэффект
 * и он живёт в [AudioFxState] рядом с Bass Boost.
 */
data class MusicPlaybackState(
    val speed: Float = 1.0f,
    /** Ручная кривая 5 полос в дБ; null = используется пресет. */
    val eqCurveDb: IntArray? = null,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MusicPlaybackState) return false
        return speed == other.speed && eqCurveDb.contentEquals(other.eqCurveDb)
    }

    override fun hashCode(): Int = 31 * speed.hashCode() + (eqCurveDb?.contentHashCode() ?: 0)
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
        eqCurveDb = parseCurve(prefs.getString(KEY_EQ_CURVE, null)),
    )

    override fun save(state: MusicPlaybackState) {
        val clean = MusicPlaybackPolicy.sanitizePlaybackState(state)
        prefs.edit()
            .putString(KEY_SPEED, MusicPlaybackPolicy.speedToString(clean.speed))
            .putString(KEY_EQ_CURVE, clean.eqCurveDb?.joinToString(",") ?: "")
            .apply()
    }

    /** Формат «dB,dB,dB,dB,dB»; битые части → 0, неверная длина → пресет (null). */
    private fun parseCurve(raw: String?): IntArray? {
        if (raw.isNullOrBlank()) return null
        val parts = raw.split(',')
        if (parts.size != MusicPlaybackPolicy.EQ_BANDS) return null
        return IntArray(MusicPlaybackPolicy.EQ_BANDS) { i -> parts[i].trim().toIntOrNull() ?: 0 }
    }

    private companion object {
        const val KEY_SPEED = "playback_speed"
        const val KEY_EQ_CURVE = "eq_curve_db"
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

    private fun update(transform: (MusicPlaybackState) -> MusicPlaybackState): MusicPlaybackState {
        state = MusicPlaybackPolicy.sanitizePlaybackState(transform(state))
        storage.save(state)
        return state
    }
}
