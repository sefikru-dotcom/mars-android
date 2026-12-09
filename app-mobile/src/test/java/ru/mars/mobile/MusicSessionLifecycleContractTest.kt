package ru.mars.mobile

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Подписка на процессную сессию музыки живёт РОВНО столько, сколько экран виден.
 *
 * Знающему правило проекта легко написать `addObserver` в `onCreate`, и это
 * компилируется, проходит все прочие тесты и даже работает — просто фоновая
 * Activity продолжает перерисовываться по каждому кадру Mars Connect, пока
 * пользователь уже в другом разделе. Такой дефект не видно на снимке экрана и не
 * ловит ни один функциональный тест: ловится только чтением места подписки.
 *
 * Контракт:
 * - `addObserver` — в `onStart` (снимок приходит сразу, экран не пустой);
 * - `removeObserver` — в `onStop` (фон не рисует);
 * - в `onCreate` подписки НЕТ (иначе onCreate+onStart дают двойную регистрацию
 *   и removeObserver в onStop гасит подписку насовсем).
 */
class MusicSessionLifecycleContractTest {

    private fun source(relative: String): String {
        var dir: File? = File(".").absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.isFile) return candidate.readText()
            val nested = File(dir, "app-mobile/$relative")
            if (nested.isFile) return nested.readText()
            dir = dir.parentFile
        }
        throw AssertionError("Не найден исходник: $relative")
    }

    private fun assertLifecycle(file: String, observer: String) {
        val src = source("src/main/java/ru/mars/mobile/$file")

        val onCreate = src.substringAfter("override fun onCreate(", "").substringBefore("override fun on")
        assertTrue(
            "$file: подписка на MusicSession не должна регистрироваться в onCreate — " +
                "иначе onCreate+onStart дают двойную регистрацию",
            !onCreate.contains("MusicSession.addObserver($observer)"),
        )

        val onStart = src.substringAfter("override fun onStart()", "")
        assertTrue("$file: нет onStart — экран не подпишется на музыку", onStart.isNotEmpty())
        assertTrue(
            "$file: подписка обязана жить в onStart",
            onStart.substringBefore("override fun").contains("MusicSession.addObserver($observer)"),
        )

        val onStop = src.substringAfter("override fun onStop()", "")
        assertTrue("$file: нет onStop — подписка не снимается", onStop.isNotEmpty())
        assertTrue(
            "$file: подписку нужно снимать в onStop, иначе фоновый экран перерисовывается",
            onStop.substringBefore("override fun").contains("MusicSession.removeObserver($observer)"),
        )
    }

    @Test
    fun `хаб подписан на музыку только пока виден`() {
        assertLifecycle("HomeActivity.kt", "sessionObserver")
    }

    @Test
    fun `экран музыки подписан на сессию только пока виден`() {
        assertLifecycle("MusicActivity.kt", "sessionObserver")
    }

    /**
     * Вторая подписка — на локальный плеер ([MarsMusicPlayer]): его колбэк прогресса
     * идёт с тикером ~500 мс, поэтому фоновый экран не должен оставаться подписанным.
     */
    @Test
    fun `экран музыки слушает плеер только пока виден`() {
        val src = source("src/main/java/ru/mars/mobile/MusicActivity.kt")
        val onCreate = src.substringAfter("override fun onCreate(", "").substringBefore("override fun on")
        assertTrue(
            "MusicActivity: registerListener не должен стоять в onCreate",
            !onCreate.contains("MarsMusicPlayer.registerListener(this)"),
        )
        val onStart = src.substringAfter("override fun onStart()", "").substringBefore("override fun on")
        assertTrue(
            "MusicActivity: registerListener обязан жить в onStart",
            onStart.contains("MarsMusicPlayer.registerListener(this)"),
        )
        val onStop = src.substringAfter("override fun onStop()", "").substringBefore("override fun on")
        assertTrue(
            "MusicActivity: unregisterListener обязан сниматься в onStop",
            onStop.contains("MarsMusicPlayer.unregisterListener(this)"),
        )
    }

    @Test
    fun `хаб слушает плеер только пока виден`() {
        val src = source("src/main/java/ru/mars/mobile/HomeActivity.kt")
        val onCreate = src.substringAfter("override fun onCreate(", "").substringBefore("override fun on")
        assertTrue(
            "HomeActivity: registerListener не должен стоять в onCreate",
            !onCreate.contains("MarsMusicPlayer.registerListener(musicListener)"),
        )
        val onStart = src.substringAfter("override fun onStart()", "").substringBefore("override fun on")
        assertTrue(
            "HomeActivity: registerListener обязан жить в onStart",
            onStart.contains("MarsMusicPlayer.registerListener(musicListener)"),
        )
        val onStop = src.substringAfter("override fun onStop()", "").substringBefore("override fun on")
        assertTrue(
            "HomeActivity: unregisterListener обязан сниматься в onStop",
            onStop.contains("MarsMusicPlayer.unregisterListener(musicListener)"),
        )
    }
}
