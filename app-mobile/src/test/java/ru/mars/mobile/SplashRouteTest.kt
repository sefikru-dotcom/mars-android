package ru.mars.mobile

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Маршрут заставки — единственное решение, которое экран принимает о навигации.
 *
 * Тест держит контракт «токен есть -> главная, токена нет -> логин» отдельно от
 * Android: если кто-то захочет «на всякий случай» показать логин при битом
 * keystore или наоборот открыть приложение без токена, падает здесь, а не в
 * проде на холодном старте.
 *
 * Продуктовое правило (владелец, волна 37): приложение открывается на ГЛАВНОЙ.
 * Чат — не экран запуска; он открывается только по тапу на уведомление либо
 * осознанным переходом в раздел «Чат». Возврат сюда `CHAT`/`ChatSessionsActivity`
 * — регресс, который ловится этим тестом.
 */
class SplashRouteTest {

    @Test
    fun `stored credential goes straight to the home hub`() {
        assertEquals(
            "С сохранённым токеном заставка обязана вести на главную, минуя логин",
            SplashRoute.Destination.HOME,
            SplashRoute.destinationFor(hasStoredCredential = true)
        )
    }

    @Test
    fun `missing credential goes to login`() {
        assertEquals(
            "Без токена заставка обязана вести на экран авторизации",
            SplashRoute.Destination.LOGIN,
            SplashRoute.destinationFor(hasStoredCredential = false)
        )
    }

    @Test
    fun `route is a pure function of credential presence`() {
        // Повторный вызов не зависит от состояния: маршрут не кешируется и не
        // «залипает» после logout внутри того же процесса.
        assertEquals(SplashRoute.Destination.HOME, SplashRoute.destinationFor(true))
        assertEquals(SplashRoute.Destination.LOGIN, SplashRoute.destinationFor(false))
        assertEquals(SplashRoute.Destination.HOME, SplashRoute.destinationFor(true))
    }

    @Test
    fun `chat is never the launch destination`() {
        // Явный запрет возврата к старому поведению: перечисление не должно
        // содержать значения, ведущего сразу в чат.
        val names = SplashRoute.Destination.entries.map { it.name }
        assertEquals(
            "Экраном запуска не может быть чат — только главная или логин",
            listOf("HOME", "LOGIN"),
            names
        )
    }
}
