package ru.mars.mobile

import android.content.SharedPreferences

/**
 * Streaming activity display modes — parity with the WebUI header switch
 * (`stream_full` / `stream_window` / `stream_quiet` from `api/settings`).
 *
 * Три РЕАЛЬНО разных режима чтения (волна 40-C), а не три копии одного
 * поведения — вся разница в [ChatModePolicy]:
 * - [STREAM_FULL] «Всё» — режим инженера: мысли и каждый инструмент развёрнуты
 *   с аргументами и результатом, статус подробный.
 * - [STREAM_WINDOW] «Окно» (дефолт) — видно «где сейчас модель»: бегущий
 *   инструмент раскрыт, прошлые свёрнуты в «Готово», в сводке группы — имя
 *   бегущего, мысли свёрнуты в чип.
 * - [STREAM_QUIET] «Тишина» — режим чтения: во время хода ни плашек
 *   инструментов, ни метрик, только «Марс работает…»; после хода — итог
 *   «12 шагов · 41с» одной строкой.
 *
 * Kept platform independent (pure enum + storage port) so the mode logic is
 * covered by JVM unit tests; only the SharedPreferences adapter is Android code.
 */
enum class ActivityDisplayMode(val wire: String, val label: String, val description: String) {
    STREAM_FULL(
        "stream_full",
        "Всё",
        "Мысли и каждый инструмент раскрыты с аргументами и результатом",
    ),
    STREAM_WINDOW(
        "stream_window",
        "Окно",
        "Раскрыт только бегущий шаг, в сводке видно имя инструмента",
    ),
    STREAM_QUIET(
        "stream_quiet",
        "Тишина",
        "Только ответ: «Марс работает…» в ходе и «12 шагов · 41с» в конце",
    );

    /** Next mode in the fixed cycle FULL -> WINDOW -> QUIET -> FULL. */
    fun next(): ActivityDisplayMode = when (this) {
        STREAM_FULL -> STREAM_WINDOW
        STREAM_WINDOW -> STREAM_QUIET
        STREAM_QUIET -> STREAM_FULL
    }

    companion object {
        /** WebUI default mode. */
        val DEFAULT: ActivityDisplayMode = STREAM_WINDOW

        /** Parses a wire value from settings/SharedPreferences; unknown or blank falls back to [DEFAULT]. */
        fun fromWire(value: String?): ActivityDisplayMode =
            values().firstOrNull { it.wire == value?.trim() } ?: DEFAULT
    }
}

/** Persistence port for [ActivityDisplayMode]; the app implements it with SharedPreferences. */
interface ActivityModeStorage {
    fun load(): ActivityDisplayMode
    fun save(mode: ActivityDisplayMode)
}

/** SharedPreferences-backed [ActivityModeStorage] keyed by the stable wire value. */
class PrefsActivityModeStorage(private val prefs: SharedPreferences) : ActivityModeStorage {
    override fun load(): ActivityDisplayMode = ActivityDisplayMode.fromWire(prefs.getString(KEY_MODE, null))

    override fun save(mode: ActivityDisplayMode) {
        prefs.edit().putString(KEY_MODE, mode.wire).apply()
    }

    private companion object {
        const val KEY_MODE = "activity_display_mode"
    }
}

/**
 * Domain holder for the effective mode (UI -> state -> persistence), mirroring
 * [ModelSelection]: restores the persisted pick, persists user changes and
 * exposes the header-chip label. Knows nothing about Android views.
 */
class ActivityModeSelection(private val storage: ActivityModeStorage) {

    /** Effective mode: persisted pick or [ActivityDisplayMode.DEFAULT]. */
    var current: ActivityDisplayMode = storage.load()
        private set

    /** Persists a user pick and returns it. */
    fun select(mode: ActivityDisplayMode): ActivityDisplayMode {
        current = mode
        storage.save(mode)
        return mode
    }

    /** Cycles to the next mode, persists it and returns the new mode. */
    fun cycle(): ActivityDisplayMode = select(current.next())

    /** Header-chip label for the current mode («Окно», «Всё», «Тишина»). */
    fun buttonLabel(): String = current.label

    /** One-line description of what the user will see in the current mode (for the mode dialog). */
    fun buttonDescription(): String = current.description
}
