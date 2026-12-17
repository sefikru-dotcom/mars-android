package ru.mars.mobile

import android.content.Context
import android.content.SharedPreferences
import ru.mars.network.server.ServerRoute
import ru.mars.network.server.ServerRoutePolicy
import ru.mars.network.server.ServerRouteStore

/**
 * Хранилище выбранного маршрута до сервера Марса.
 *
 * Тонкий Android-адаптер: вся логика разбора и значений — в чистом
 * [ServerRoutePolicy] (JVM-тесты), здесь только SharedPreferences.
 *
 * Файл приватный и входит в logout-cleanup: выбор маршрута не относится к приватным
 * данным переписки, но чистка настроек при выходе из аккаунта должна быть полной.
 */
class SharedPreferencesServerRouteStore(private val prefs: SharedPreferences) : ServerRouteStore {

    override fun load(): ServerRoute = ServerRoutePolicy.parse(prefs.getString(KEY_ROUTE, null))

    override fun save(route: ServerRoute) {
        // Синхронно (commit, не apply): экран настроек сразу после выбора маршрута
        // перезапускает процесс, и асинхронная запись не успевала лечь на диск —
        // после перезапуска снова открывался прямой маршрут.
        prefs.edit().putString(KEY_ROUTE, ServerRoutePolicy.serialize(route)).commit()
    }

    companion object {
        /** Имя приватного prefs-файла настроек связи. */
        const val PREFS_NAME: String = "mars_server_route"

        /** Ключ выбранного маршрута. */
        const val KEY_ROUTE: String = "route"

        /** Фабрика адаптера от контекста. */
        fun of(context: Context): SharedPreferencesServerRouteStore =
            SharedPreferencesServerRouteStore(
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            )
    }
}
