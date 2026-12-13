package ru.mars.mobile

import android.content.SharedPreferences

/**
 * Что плеер делает, когда звук перебивает кто-то другой (звонок, навигатор,
 * уведомление с озвучкой).
 *
 * Три значения, а не флаг «пауза вкл/выкл»: приглушение — самостоятельное
 * поведение, нужное для подкастов и голосовой навигации, где пауза разрывает
 * смысл. Схлопнув его в булево, мы запретили бы один из двух сценариев.
 */
enum class AudioFocusBehavior {
    /** Остановить воспроизведение до конца чужого звука. */
    PAUSE,

    /** Уронить громкость до [MusicExtraPolicy.DUCK_VOLUME], не останавливая трек. */
    DUCK,

    /** Не реагировать (плеер — фоновый, перебивание нежелательно). */
    IGNORE,
}

/**
 * Снимок настроек ПОВЕДЕНИЯ плеера (волна 41).
 *
 * Почему отдельно от [AudioFxState]: эквалайзер, Bass Boost и Virtualizer —
 * это обработка звука, а пропуск тишины, пауза на наушниках, реакция на звонок
 * и усиление громкости — поведение плеера и аудиосессии. Общий тумблер
 * «Звук включён» выключал бы заодно и паузу на звонок, что бессмысленно.
 *
 * Дефолты:
 * - [skipSilence] выкл — меняет длительность трека на слух;
 * - [pauseOnHeadsetsUnplugged] вкл — иначе музыка играет вслух в общественном месте;
 * - [pauseOnAudioFocusLoss] вкл и [duckInsteadOfPause] выкл — как у нормальной звонилки;
 * - [loudnessGainEnabled] выкл и [loudnessGainMb] 0 — динамику без запроса не правим.
 */
data class MusicExtraState(
    val skipSilence: Boolean = false,
    val pauseOnHeadsetsUnplugged: Boolean = true,
    val pauseOnAudioFocusLoss: Boolean = true,
    val duckInsteadOfPause: Boolean = false,
    val loudnessGainEnabled: Boolean = false,
    /** Усиление в миллибелах (100 мБ = 1 дБ), 0..[MusicExtraPolicy.MAX_GAIN_MB]. */
    val loudnessGainMb: Int = 0,
)

/** Порт persistence настроек поведения плеера; приложение реализует через SharedPreferences. */
interface MusicExtraStorage {
    fun load(): MusicExtraState
    fun save(state: MusicExtraState)
}

/**
 * SharedPreferences-реализация [MusicExtraStorage] для приватного файла
 * `mars-music-extra`. Битые значения деградируют к дефолтам, а не падают:
 * файл настроек может остаться от другой сборки или быть испорчен.
 */
class PrefsMusicExtraStorage(private val prefs: SharedPreferences) : MusicExtraStorage {
    override fun load(): MusicExtraState = MusicExtraPolicy.sanitize(
        MusicExtraState(
            skipSilence = prefs.getBoolean(KEY_SKIP_SILENCE, false),
            pauseOnHeadsetsUnplugged = prefs.getBoolean(KEY_PAUSE_HEADSETS, true),
            pauseOnAudioFocusLoss = prefs.getBoolean(KEY_FOCUS_PAUSE, true),
            duckInsteadOfPause = prefs.getBoolean(KEY_FOCUS_DUCK, false),
            loudnessGainEnabled = prefs.getBoolean(KEY_GAIN_ENABLED, false),
            loudnessGainMb = prefs.getInt(KEY_GAIN_MB, 0),
        ),
    )

    override fun save(state: MusicExtraState) {
        val clean = MusicExtraPolicy.sanitize(state)
        prefs.edit()
            .putBoolean(KEY_SKIP_SILENCE, clean.skipSilence)
            .putBoolean(KEY_PAUSE_HEADSETS, clean.pauseOnHeadsetsUnplugged)
            .putBoolean(KEY_FOCUS_PAUSE, clean.pauseOnAudioFocusLoss)
            .putBoolean(KEY_FOCUS_DUCK, clean.duckInsteadOfPause)
            .putBoolean(KEY_GAIN_ENABLED, clean.loudnessGainEnabled)
            .putInt(KEY_GAIN_MB, clean.loudnessGainMb)
            .apply()
    }

    private companion object {
        const val KEY_SKIP_SILENCE = "skip_silence"
        const val KEY_PAUSE_HEADSETS = "pause_on_headsets_unplugged"
        const val KEY_FOCUS_PAUSE = "pause_on_audio_focus_loss"
        const val KEY_FOCUS_DUCK = "duck_instead_of_pause"
        const val KEY_GAIN_ENABLED = "loudness_gain_enabled"
        const val KEY_GAIN_MB = "loudness_gain_mb"
    }
}

/**
 * Чистая доменная логика настроек поведения плеера (Android-free, JVM-тесты).
 *
 * Здесь же — единственное место, где решается, что считать «усиление включено
 * без уровня»: тумблер в 0 дБ не слышен, поэтому включение поднимает уровень до
 * [AUDIBLE_GAIN_MB]. Без этого правила пользователь видел бы включённую
 * настройку без эффекта.
 */
object MusicExtraPolicy {

    /** 1 дБ = 100 миллибел (единица LoudnessEnhancer.setTargetGain). */
    const val DB_TO_MILLIBELS = 100

    /** Верхняя граница усиления: 15 дБ. Выше на телефоне слышен клиппинг. */
    const val MAX_GAIN_MB = 1500

    /** Усиление, которое включается вместе с тумблером: +6 дБ слышно, но не клиппит. */
    const val AUDIBLE_GAIN_MB = 600

    /** Громкость при приглушении: слышно, но не перебивает звонок. */
    const val DUCK_VOLUME = 0.25f

    /** Приводит уровень усиления в допустимый диапазон. */
    fun sanitizeGainMb(raw: Int): Int = raw.coerceIn(0, MAX_GAIN_MB)

    /**
     * Приводит снимок к валидному состоянию: уровень в диапазоне, а включённое
     * усиление не остаётся нулевым (иначе тумблер без эффекта).
     */
    fun sanitize(state: MusicExtraState): MusicExtraState {
        val gain = sanitizeGainMb(state.loudnessGainMb)
        val enabled = state.loudnessGainEnabled
        return state.copy(
            loudnessGainMb = if (enabled && gain == 0) AUDIBLE_GAIN_MB else gain,
        )
    }

    /** Как реагировать на потерю аудиофокуса. */
    fun focusBehavior(state: MusicExtraState): AudioFocusBehavior = when {
        !state.pauseOnAudioFocusLoss -> AudioFocusBehavior.IGNORE
        state.duckInsteadOfPause -> AudioFocusBehavior.DUCK
        else -> AudioFocusBehavior.PAUSE
    }

    /**
     * Подпись бейджа в шапке диалога: только отклонения от дефолтов.
     *
     * Дефолтная пауза наушников намеренно НЕ пишется: это норма, а не настройка.
     * А вот её ВЫКЛЮЧЕНИЕ — отклонение, и оно обязано быть видно, иначе человек
     * не поймёт, почему музыка играет вслух.
     */
    fun badge(state: MusicExtraState): String {
        val parts = mutableListOf<String>()
        if (state.skipSilence) parts.add("пропуск тишин")
        if (!state.pauseOnHeadsetsUnplugged) parts.add("без паузы на наушниках")
        when (focusBehavior(state)) {
            AudioFocusBehavior.IGNORE -> parts.add("звонок не глушит")
            AudioFocusBehavior.DUCK -> parts.add("звонок приглушает")
            AudioFocusBehavior.PAUSE -> Unit
        }
        if (state.loudnessGainEnabled) parts.add(gainLabel(state.loudnessGainMb))
        return if (parts.isEmpty()) "по умолчанию" else parts.joinToString(" · ")
    }

    /** «+6 дБ»: подпись уровня усиления без глифов-множителей. */
    fun gainLabel(gainMb: Int): String {
        val db = sanitizeGainMb(gainMb) / DB_TO_MILLIBELS
        return if (db == 0) "0 дБ" else "+$db дБ"
    }
}

/**
 * Настройки поведения поверх [storage]: каждая мутация проходит через
 * [MusicExtraPolicy.sanitize] и сразу сохраняется, поэтому [state] всегда
 * валиден и переживает перезапуск процесса.
 */
class MusicExtraSettings(private val storage: MusicExtraStorage) {
    var state: MusicExtraState = MusicExtraPolicy.sanitize(storage.load())
        private set

    fun setSkipSilence(enabled: Boolean): MusicExtraState = update { it.copy(skipSilence = enabled) }

    fun setPauseOnHeadsetsUnplugged(enabled: Boolean): MusicExtraState =
        update { it.copy(pauseOnHeadsetsUnplugged = enabled) }

    fun setPauseOnAudioFocusLoss(enabled: Boolean): MusicExtraState =
        update { it.copy(pauseOnAudioFocusLoss = enabled) }

    fun setDuckInsteadOfPause(enabled: Boolean): MusicExtraState =
        update { it.copy(duckInsteadOfPause = enabled) }

    fun setLoudnessGain(gainMb: Int): MusicExtraState =
        update { it.copy(loudnessGainMb = MusicExtraPolicy.sanitizeGainMb(gainMb)) }

    fun setLoudnessEnabled(enabled: Boolean): MusicExtraState =
        update { it.copy(loudnessGainEnabled = enabled) }

    private fun update(transform: (MusicExtraState) -> MusicExtraState): MusicExtraState {
        state = MusicExtraPolicy.sanitize(transform(state))
        storage.save(state)
        return state
    }
}
