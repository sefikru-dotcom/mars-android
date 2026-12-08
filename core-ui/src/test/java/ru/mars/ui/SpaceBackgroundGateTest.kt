package ru.mars.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Гейт «когда живой фон выключается».
 *
 * Дефект, который этот тест не даёт повторить, уже был: после переезда фонового слоя
 * из модуля приложения в библиотеку проверка читала флаг по имени старого класса,
 * флаг «не находился», и GL включался на тестовом варианте. Эмулятор не успевал
 * рисовать кадр, окно теряло фокус, 12 инструментальных тестов падали не на своём
 * предмете — при полностью зелёном unit-наборе.
 */
class SpaceBackgroundGateTest {

    @Test
    fun `UI test variant runs without the GL layer`() {
        // applicationIdSuffix = ".uitest" — константа сборки, а не догадка.
        assertFalse(SpaceBackgroundGate.shouldRender("ru.mars.mobile.uitest"))
        assertFalse(SpaceBackgroundGate.shouldRender("ru.mars.tv.uitest"))
    }

    @Test
    fun `production builds keep the live background`() {
        assertTrue(SpaceBackgroundGate.shouldRender("ru.mars.mobile"))
        assertTrue(SpaceBackgroundGate.shouldRender("ru.mars.tv"))
    }

    @Test
    fun `unknown or empty package name keeps the background`() {
        // Боевая сборка обязана получать фон по умолчанию: пропажа фона на устройстве
        // из-за ошибки в имени пакета хуже, чем лишний GL в тестовом раннере.
        assertTrue(SpaceBackgroundGate.shouldRender(null))
        assertTrue(SpaceBackgroundGate.shouldRender(""))
        assertTrue(SpaceBackgroundGate.shouldRender("   "))
        assertTrue(SpaceBackgroundGate.shouldRender("ru.other.app"))
    }

    @Test
    fun `suffix match is exact, not a substring`() {
        // «uitest» в СЕРЕДИНЕ имени не делает сборку тестовой: иначе приложение с
        // пакетом ru.mars.uitestclient осталось бы без фона на устройстве.
        assertTrue(SpaceBackgroundGate.shouldRender("ru.mars.uitestclient"))
        assertTrue(SpaceBackgroundGate.shouldRender("uitest.ru.mars.mobile"))
    }
}
