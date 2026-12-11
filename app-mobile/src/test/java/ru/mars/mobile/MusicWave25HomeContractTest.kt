package ru.mars.mobile

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Source-контракт редизайна вкладки «Музыка» (wave 25): нижняя навигация из
 * трёх экранов, поиск сверху, прежние разделы — внутри медиатеки, главная
 * грузится через [repository.getHomePage] и строится каруселью подборок.
 * Как и остальные source-контракты экрана, читает РЕАЛЬНЫЕ исходники.
 */
class MusicWave25HomeContractTest {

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

    private val sourceDir: File by lazy {
        var dir: File? = File(".").absoluteFile
        while (dir != null) {
            val candidate = File(dir, "app-mobile/src/main/java/ru/mars/mobile")
            if (candidate.isDirectory) return@lazy candidate
            dir = dir.parentFile
        }
        throw AssertionError("Не найден каталог исходников app-mobile")
    }

    private val musicSources: String by lazy {
        val parts = mutableListOf(source("src/main/java/ru/mars/mobile/MusicActivity.kt"))
        sourceDir.listFiles { f -> f.isFile && f.name.startsWith("Music") && f.name.endsWith(".kt") }
            ?.sortedBy { it.name }
            ?.forEach { parts += it.readText() }
        parts.joinToString("\n")
    }

    @Test
    fun `music navigation lives in the header after wave 39`() {
        // Волна 39: нижний бар вкладок музыки УБРАН (он наезжал на мини-плеер), а
        // переход в медиатеку переехал в шапку. Прежняя проверка требовала
        // "ровно три экрана в баре" — требование отменено владельцем, поэтому
        // проверка переписана по существу: бар не строится, а вход в медиатеку
        // и настройки есть в шапке.
        assertFalse(
            "бара вкладок музыки больше нет",
            musicSources.contains("fun MusicActivity.buildBottomNav()"),
        )
        val header = musicSources.substringAfter("fun MusicActivity.buildHeader()")
            .substringBefore("fun MusicActivity.tabButton(")
        assertTrue(
            "шестерёнка настроек обязана быть в шапке",
            header.contains("onMusicSettingsClicked()"),
        )
        assertTrue(
            "кнопка медиатеки обязана стоять в шапке на месте прежнего динамика",
            header.contains("openLibraryScreen()"),
        )
        assertFalse(
            "кнопки «назад» в шапке больше нет — навигацию даёт общий нижний бар",
            header.contains("R.drawable.ic_ui_arrow_back") ||
                header.contains("R.drawable.ic_arrow_back"),
        )
        assertFalse(
            "прежнего ряда из семи пилюль нет в каркасе",
            musicSources.substringAfter("fun MusicActivity.buildView()")
                .substringBefore("fun MusicActivity.buildHeader()")
                .contains("tabButton(\"Чарт\")"),
        )
    }

    @Test
    fun `home tab loads through getHomePage not raw transport`() {
        val load = musicSources.substringAfter("fun MusicActivity.loadHomeTab()")
        assertTrue(load.contains("repository.getHomePage()"))
        assertFalse(load.contains("HttpURLConnection") || load.contains("openConnection"))
    }

    @Test
    fun `carousel cards have explicit play and open actions`() {
        val card = musicSources.substringAfter("fun MusicActivity.folderCard(")
        assertTrue(card.contains("\"Играть\""))
        assertTrue(card.contains("playFolder(folder)"))
        assertTrue(card.contains("\"Открыть\""))
        assertTrue(card.contains("openFolder(folder)"))
    }

    @Test
    fun `swipe selects card but never starts playback`() {
        val carousel = source("src/main/java/ru/mars/mobile/MusicFolderCarousel.kt")
        assertTrue(carousel.contains("onIndexChanged?.invoke(idx)") || carousel.contains("onIndexChanged?.invoke(next)"))
        assertFalse(
            "Свайп карусели не должен дёргать плеер",
            carousel.contains("playTrack") || carousel.contains("MarsMusicPlayer.play") || carousel.contains("togglePlay"),
        )
    }

    @Test
    fun `library keeps all previous sections`() {
        val row = musicSources.substringAfter("fun MusicActivity.buildLibrarySectionRow()")
        listOf("Избранное", "Плейлисты", "История", "Волна", "Очередь", "Чарт").forEach { label ->
            assertTrue("В медиатеке остался раздел $label", row.contains("\"$label\""))
        }
    }
}
