package ru.mars.network.server

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Контракт выбора маршрута до сервера Марса.
 *
 * Требование владельца: при ограничениях мобильного интернета приложение должно уметь
 * ходить через белый узел, а на обычном Wi-Fi — напрямую. Выбор ручной, переключение
 * не должно требовать ввода адресов.
 */
class ServerRoutePolicyTest {

    @Test
    fun `по умолчанию маршрут прямой`() {
        assertEquals(ServerRoute.DIRECT, ServerRoutePolicy.parse(null))
        assertEquals(ServerRoute.DIRECT, ServerRoutePolicy.parse(""))
        assertEquals(ServerRoute.DIRECT, ServerRoutePolicy.parse("мусор"))
    }

    @Test
    fun `сохранённый узел восстанавливается`() {
        val saved = ServerRoutePolicy.serialize(ServerRoute.VIA_NODE)
        assertEquals(ServerRoute.VIA_NODE, ServerRoutePolicy.parse(saved))
    }

    @Test
    fun `прямой маршрут даёт продовый адрес`() {
        val endpoint = ServerRoutes.of(ServerRoute.DIRECT)
        assertEquals("https://marscore.ru", endpoint.origin)
        assertEquals("https://marscore.ru/music", endpoint.musicBase)
    }

    @Test
    fun `маршрут через узел даёт адрес белого узла`() {
        val endpoint = ServerRoutes.of(ServerRoute.VIA_NODE)
        assertEquals("https://sub.kvartalpro.ru:8444", endpoint.origin)
        assertEquals("https://sub.kvartalpro.ru:8444/music", endpoint.musicBase)
    }

    @Test
    fun `origin не заканчивается слэшем`() {
        ServerRoute.entries.forEach { route ->
            val origin = ServerRoutes.of(route).origin
            assertEquals("хвостовой слэш в $origin", false, origin.endsWith("/"))
        }
    }

    @Test
    fun `музыкальный префикс считается от origin`() {
        ServerRoute.entries.forEach { route ->
            val endpoint = ServerRoutes.of(route)
            assertEquals(endpoint.origin + "/music", endpoint.musicBase)
        }
    }

    @Test
    fun `смена маршрута обновляет адреса процесса`() {
        val store = InMemoryServerRouteStore()
        ServerTarget.attach(store)
        try {
            assertEquals(ServerRoute.DIRECT, ServerTarget.route())
            assertEquals("https://marscore.ru", ServerTarget.origin())

            ServerTarget.select(ServerRoute.VIA_NODE, store)

            assertEquals(ServerRoute.VIA_NODE, ServerTarget.route())
            assertEquals("https://sub.kvartalpro.ru:8444", ServerTarget.origin())
            assertEquals("https://sub.kvartalpro.ru:8444/music", ServerTarget.musicBase())
            assertEquals(ServerRoute.VIA_NODE, store.load())
        } finally {
            ServerTarget.attach(InMemoryServerRouteStore())
        }
    }

    @Test
    fun `attach восстанавливает выбор из хранилища`() {
        val store = InMemoryServerRouteStore()
        store.save(ServerRoute.VIA_NODE)
        ServerTarget.attach(store)
        try {
            assertEquals(ServerRoute.VIA_NODE, ServerTarget.route())
        } finally {
            ServerTarget.attach(InMemoryServerRouteStore())
        }
    }

    @Test
    fun `битое значение в хранилище не роняет приложение`() {
        val broken = object : ServerRouteStore {
            override fun load(): ServerRoute = ServerRoutePolicy.parse("нечитаемое")
            override fun save(route: ServerRoute) = Unit
        }
        ServerTarget.attach(broken)
        try {
            assertEquals(ServerRoute.DIRECT, ServerTarget.route())
        } finally {
            ServerTarget.attach(InMemoryServerRouteStore())
        }
    }

    @Test
    fun `путь API склеивается без двойного слэша`() {
        assertEquals(
            "https://sub.kvartalpro.ru:8444/api/status",
            ServerRoutes.of(ServerRoute.VIA_NODE).api("api/status")
        )
        assertEquals(
            "https://marscore.ru/api/status",
            ServerRoutes.of(ServerRoute.DIRECT).api("/api/status")
        )
    }

    @Test
    fun `относительный путь отбрасывается`() {
        assertNull(ServerRoutes.of(ServerRoute.DIRECT).api(""))
    }
}

/** Тестовая реализация порта хранилища. */
internal class InMemoryServerRouteStore(
    private var value: ServerRoute = ServerRoute.DIRECT,
) : ServerRouteStore {
    override fun load(): ServerRoute = value

    override fun save(route: ServerRoute) {
        value = route
    }
}
