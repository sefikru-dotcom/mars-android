package ru.mars.tv

import ru.mars.tv.chat.TvActivityDisplayMode

/**
 * Экран настроек ТВ: состав, порядок и подписи пунктов — чистые данные.
 *
 * До этой волны настроек на ТВ не было вовсе: кнопка в правом нижнем углу сетки
 * называлась «Выход» и просто разлогинивала. Ни режима показа хода, ни модели для
 * чата, ни размера кэша, ни версии — ничего, что на телефоне есть в «Настройках».
 * Владелец не мог с телевизора ни узнать, какая модель отвечает, ни очистить кэш.
 *
 * Здесь только РЕШЕНИЯ (что показывать и как называть), без Android: состав экрана,
 * порядок секций и формулировки проверяются на JVM-тестах. Экран лишь размечает.
 *
 * Порядок секций не произвольный, а по частоте обращения с дивана: связь и сервер
 * первым (там видно, живой ли Марс), затем вид чата, затем данные, затем «о
 * приложении» последним.
 */
object TvSettingsPolicy {

    /** Секция настроек: заголовок и её строки. */
    data class Section(val title: String, val rows: List<Row>)

    /**
     * Строка настроек. [kind] определяет, что экран нарисует: информационную строку,
     * переключатель или переход. Формулировки значений собираются функциями ниже,
     * а не на месте — так их можно проверить без Android.
     */
    data class Row(
        val key: String,
        val label: String,
        val value: String,
        val hint: String = "",
        val kind: Kind = Kind.INFO,
    ) {
        enum class Kind {
            /** Только чтение: версия, адрес сервера, размер кэша. */
            INFO,

            /** Переключатель/цикл: режим показа хода. */
            CHOICE,

            /** Переход на другой экран: профили, модели. */
            NAV,

            /** Действие с подтверждением: очистка кэша, выход. */
            ACTION,
        }
    }

    const val SERVER_URL = "https://marscore.ru"

    /**
     * Полный состав экрана.
     *
     * @param mode текущий режим показа хода
     * @param modelLabel выбранная модель или null, если выбор не сделан
     * @param profileName активный профиль или null
     * @param cacheSize подпись размера кэша («12.4 МБ») или пустая, пока не посчитан
     * @param versionLabel версия приложения («1.5.13 (37)»)
     * @param serverReachable результат последней проверки связи; null — ещё не проверяли
     */
    fun sections(
        mode: TvActivityDisplayMode,
        modelLabel: String?,
        profileName: String?,
        cacheSize: String,
        versionLabel: String,
        serverReachable: Boolean?,
    ): List<Section> = listOf(
        Section(
            "СЕРВЕР И СВЯЗЬ",
            listOf(
                Row(
                    key = KEY_SERVER,
                    label = "Сервер",
                    value = SERVER_URL,
                    kind = Row.Kind.INFO,
                ),
                Row(
                    key = KEY_CONNECTION,
                    label = "Связь",
                    value = connectionLabel(serverReachable),
                    hint = "Нажмите, чтобы проверить",
                    kind = Row.Kind.ACTION,
                ),
                Row(
                    key = KEY_PROFILES,
                    label = "Профили",
                    value = profileName?.takeIf { it.isNotBlank() } ?: "не выбран",
                    kind = Row.Kind.NAV,
                ),
            ),
        ),
        Section(
            "ЧАТ",
            listOf(
                Row(
                    key = KEY_MODEL,
                    label = "Модель",
                    value = modelLabel?.takeIf { it.isNotBlank() } ?: "по умолчанию сервера",
                    hint = "Выбор модели для нового хода",
                    kind = Row.Kind.NAV,
                ),
                Row(
                    key = KEY_MODE,
                    label = "Показ хода",
                    value = mode.label,
                    hint = mode.description,
                    kind = Row.Kind.CHOICE,
                ),
            ),
        ),
        Section(
            "ДАННЫЕ И КЭШ",
            listOf(
                Row(
                    key = KEY_CACHE,
                    label = "Кэш",
                    value = cacheSize.ifBlank { "…" },
                    hint = "Снимки списков и обложки",
                    kind = Row.Kind.INFO,
                ),
                Row(
                    key = KEY_CLEAR_CACHE,
                    label = "Очистить кэш",
                    value = "",
                    hint = "Списки и обложки загрузятся заново",
                    kind = Row.Kind.ACTION,
                ),
            ),
        ),
        Section(
            "О ПРИЛОЖЕНИИ",
            listOf(
                Row(
                    key = KEY_VERSION,
                    label = "Марс для ТВ",
                    value = versionLabel,
                    kind = Row.Kind.INFO,
                ),
                Row(
                    key = KEY_LOGOUT,
                    label = "Выйти из аккаунта",
                    value = "",
                    hint = "Понадобится токен или пароль",
                    kind = Row.Kind.ACTION,
                ),
            ),
        ),
    )

    /**
     * Подпись состояния связи.
     *
     * Три РАЗНЫХ ответа, а не «онлайн/офлайн»: ещё не проверяли — это не «нет связи»,
     * и показывать «не отвечает» до первой проверки значит пугать без причины.
     */
    fun connectionLabel(reachable: Boolean?): String = when (reachable) {
        null -> "не проверено"
        true -> "отвечает"
        false -> "не отвечает"
    }

    /**
     * Размер кэша в человекочитаемом виде.
     *
     * Единицы — двоичные (1024), как в остальных экранах клиента. Отрицательный или
     * битый размер не должен превращаться в «-1 Б»: неизвестное — пустая строка, и
     * экран подставит «…».
     */
    fun formatSize(bytes: Long): String {
        if (bytes < 0) return ""
        if (bytes < 1024) return "$bytes Б"
        val units = listOf("КБ", "МБ", "ГБ")
        var value = bytes.toDouble() / 1024.0
        var unit = 0
        while (value >= 1024.0 && unit < units.lastIndex) {
            value /= 1024.0
            unit++
        }
        // Один знак после запятой до 10 единиц, дальше — целое: «9.8 МБ», «12 МБ».
        return if (value < 10.0) {
            String.format(java.util.Locale.US, "%.1f %s", value, units[unit])
        } else {
            String.format(java.util.Locale.US, "%.0f %s", value, units[unit])
        }
    }

    /** Подпись версии: «1.5.13 (37)» из versionName и versionCode. */
    fun versionLabel(name: String?, code: Int): String {
        val n = name?.takeIf { it.isNotBlank() } ?: return ""
        return "$n ($code)"
    }

    /**
     * Следующий режим показа хода — для кнопки «выбрать» без модального списка.
     * Логика цикла живёт в [TvActivityDisplayMode.next]; здесь только вызов, чтобы
     * экран не заводил вторую реализацию цикла.
     */
    fun cycleMode(current: TvActivityDisplayMode): TvActivityDisplayMode = current.next()

    const val KEY_SERVER = "server"
    const val KEY_CONNECTION = "connection"
    const val KEY_PROFILES = "profiles"
    const val KEY_MODEL = "model"
    const val KEY_MODE = "mode"
    const val KEY_CACHE = "cache"
    const val KEY_CLEAR_CACHE = "clear_cache"
    const val KEY_VERSION = "version"
    const val KEY_LOGOUT = "logout"
}
