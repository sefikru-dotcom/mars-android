package ru.mars.network.server

/**
 * Маршрут до сервера Марса — выбор владельца, а не автоопределение.
 *
 * Зачем: при ограничениях мобильного интернета часть адресов не пропускается фильтром,
 * но пропускается белый узел. Приложение должно уметь ходить через него, а на обычном
 * Wi-Fi — напрямую, без ввода адресов руками.
 *
 * - [DIRECT] — продовый домен напрямую (обычный режим).
 * - [VIA_NODE] — белый узел VDSina, который проксирует запросы к Марсу.
 */
enum class ServerRoute {
    DIRECT,
    VIA_NODE,
}

/**
 * Порт хранения выбранного маршрута.
 *
 * Домен зависит только от этого интерфейса, поэтому вся логика выбора покрыта
 * JVM-тестами, а Android-кодом остаётся тонкий адаптер над SharedPreferences.
 */
interface ServerRouteStore {
    /** Текущий выбор; при отсутствии/порче значения — [ServerRoute.DIRECT]. */
    fun load(): ServerRoute

    /** Сохраняет выбор владельца. */
    fun save(route: ServerRoute)
}

/**
 * Чистые правила выбора и разбора маршрута.
 *
 * Формат хранения — имя константы enum, а не порядковый номер: перестановка значений
 * в [ServerRoute] не должна менять смысл сохранённой настройки.
 */
object ServerRoutePolicy {

    /**
     * Разбирает сохранённое значение.
     *
     * Битое, пустое или неизвестное значение — [ServerRoute.DIRECT]: сломанная настройка
     * не должна запирать приложение в маршруте, которого может не быть в сети.
     */
    fun parse(raw: String?): ServerRoute {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty()) return ServerRoute.DIRECT
        return ServerRoute.entries.firstOrNull { it.name.equals(value, ignoreCase = true) }
            ?: ServerRoute.DIRECT
    }

    /** Сериализует выбор для хранения. */
    fun serialize(route: ServerRoute): String = route.name
}

/**
 * Адреса сервера для конкретного маршрута.
 *
 * [origin] — корень сайта без хвостового слэша (от него строятся обложки и абсолютные
 * ссылки), [musicBase] — база музыкального API (origin + `/music`), [api] — склейка
 * пути с проверкой входных данных.
 */
data class ServerEndpoint(
    val origin: String,
    val musicBase: String,
) {
    /**
     * Абсолютный адрес API: [path] без ведущего слэша приклеивается к [origin].
     *
     * Пустой путь — null: пустой URL не должен уходить в сеть.
     */
    fun api(path: String): String? {
        val trimmed = path.trim().removePrefix("/")
        if (trimmed.isEmpty()) return null
        return "$origin/$trimmed"
    }
}

/**
 * Таблица адресов по маршрутам.
 *
 * Адреса живут в одном месте на весь клиент: раньше домен был продублирован константами
 * в восьми файлах, и правка одного из них расходилась с остальными молча.
 */
object ServerRoutes {

    /** Продовый домен (маршрут [ServerRoute.DIRECT]). */
    const val DIRECT_ORIGIN: String = "https://marscore.ru"

    /**
     * Белый узел: тот же домен, что уже терминирует TLS на узле VDSina, но отдельный порт.
     * Порт нестандартный намеренно — 443/80/8443 на узле заняты VPN-подпиской.
     */
    const val NODE_ORIGIN: String = "https://sub.kvartalpro.ru:8444"

    /** Адреса для маршрута [route]. */
    fun of(route: ServerRoute): ServerEndpoint = when (route) {
        ServerRoute.DIRECT -> endpoint(DIRECT_ORIGIN)
        ServerRoute.VIA_NODE -> endpoint(NODE_ORIGIN)
    }

    private fun endpoint(origin: String): ServerEndpoint =
        ServerEndpoint(origin = origin, musicBase = "$origin/music")
}

/**
 * Текущий маршрут процесса.
 *
 * Читают экраны и репозитории, пишет только экран настроек. Значение держится в памяти
 * как снимок, а источник истины — [ServerRouteStore]: при холодном старте маршрут
 * восстанавливается в [MarsApplication] через [attach].
 */
object ServerTarget {

    @Volatile
    private var store: ServerRouteStore? = null

    @Volatile
    private var current: ServerRoute = ServerRoute.DIRECT

    /**
     * Привязывает хранилище и восстанавливает выбор. Вызывается один раз на процесс;
     * ошибка чтения не фатальна — остаётся [ServerRoute.DIRECT].
     */
    fun attach(routeStore: ServerRouteStore) {
        store = routeStore
        current = runCatching { routeStore.load() }.getOrElse { ServerRoute.DIRECT }
    }

    /** Текущий маршрут. */
    fun route(): ServerRoute = current

    /** Адреса текущего маршрута. */
    fun endpoint(): ServerEndpoint = ServerRoutes.of(current)

    /** Корень сайта текущего маршрута. */
    fun origin(): String = endpoint().origin

    /** База музыкального API текущего маршрута. */
    fun musicBase(): String = endpoint().musicBase

    /**
     * Переключает маршрут и сохраняет выбор.
     *
     * Смена применяется в памяти сразу, до записи на диск: следующий же экран должен
     * ходить по новому адресу, даже если запись окажется медленной.
     */
    fun select(route: ServerRoute, routeStore: ServerRouteStore? = store) {
        if (current == route) {
            routeStore?.let { runCatching { it.save(route) } }
            return
        }
        current = route
        routeStore?.let { runCatching { it.save(route) } }
    }
}
