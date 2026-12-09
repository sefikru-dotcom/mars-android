package ru.mars.mobile

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Контракт мини-плеера чата для remote-сессии (wave31, часть B).
 *
 * Инструментального слоя на чистой JVM нет, поэтому проводка закреплена как
 * source-контракт — тем же приёмом, что [ChatAccessibilityContractTest] и
 * [MusicWidgetContractTest]: тест читает РЕАЛЬНЫЙ production-исходник и проверяет, что
 * требование не описано, а выполнено.
 *
 * Что ловится при регрессии (главный дефект волны был именно здесь — полоса жила
 * только по локальному треку и о ноутбуке не знала ничего):
 * - полоса подписана на [MusicSession] (addObserver) и снимает подписку в onStop;
 * - отрисовка решается ПРЕЗЕНТЕРОМ ([MiniPlayerPresenter.resolveFor]), а не view-слоем;
 * - play/pause проходит по решению `isRemote`: локально — плеер, чужое — пульт
 *   [MusicSession.sendRemoteCommand], «Слушать здесь» — [MusicSession.requestTransferHere];
 * - громкость во второй строке и через [MusicSession.setVolume];
 * - дизайн-система: ни одного hex-цвета, ни глифов «·»/«•» в полосе.
 */
class ChatMiniPlayerRemoteContractTest {

    private fun source(relative: String): String {
        // Unit-тесты Gradle работают из каталога модуля app-mobile; подъём вверх — подстраховка.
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

    private val activity by lazy { source("src/main/java/ru/mars/mobile/ChatActivity.kt") }
    private val shell by lazy { source("src/main/java/ru/mars/mobile/ChatShellSection.kt") }
    private val scaffold by lazy { source("src/main/java/ru/mars/mobile/ChatScreenScaffold.kt") }
    private val presenter by lazy { source("src/main/java/ru/mars/mobile/MiniPlayerPresenter.kt") }

    /** Полоса живёт в Activity + секции-расширении + каркасе: проверки не зависят от файла. */
    private val stripSources by lazy { activity + "\n" + shell + "\n" + scaffold }

    @Test
    fun stripSubscribesToTheProcessWideSessionInOnStartAndLeavesInOnStop() {
        assertTrue(
            "Полоса обязана подписываться на MusicSession: без этого музыка с ноутбука не видна",
            activity.contains("MusicSession.addObserver(miniPlayerSessionObserver)"),
        )
        assertTrue(
            "Подписку нужно снимать — иначе экран течёт после закрытия",
            activity.contains("MusicSession.removeObserver(miniPlayerSessionObserver)"),
        )
        val onStop = activity.substringAfter("override fun onStop()", "")
        assertTrue(
            "Снятие подписки обязано быть в onStop",
            onStop.substringBefore("super.onStop()").contains("removeObserver"),
        )
        assertTrue(
            "Наблюдатель обязан обновлять полосу (updateMiniPlayerForSession)",
            activity.contains("updateMiniPlayerForSession(view)"),
        )
    }

    @Test
    fun stripRenderingIsDecidedByThePresenterNotByTheViewLayer() {
        assertTrue(
            "Полоса обязана рисоваться через MiniPlayerPresenter.resolveFor — иначе remote-вид не появится",
            shell.contains("MiniPlayerPresenter.resolveFor("),
        )
        assertTrue(
            "Презентер обязан знать про чужую сессию (remoteLabel/showListenHere/isRemote)",
            presenter.contains("fun resolveFor(") &&
                presenter.contains("remoteLabel = RemoteSessionPolicy.remoteChipLabel(view)") &&
                presenter.contains("showListenHere = view.canTransferHere"),
        )
    }

    @Test
    fun playButtonSendsRemoteCommandWhenAnotherDeviceOwnsPlayback() {
        assertTrue(
            "Play/pause при чужой сессии обязан идти пультом",
            shell.contains("MusicSession.sendRemoteCommand(if (state.showPauseIcon) \"pause\" else \"play\")"),
        )
        assertTrue(
            "Next/prev тоже пультом, когда воспроизведение чужое",
            shell.contains("MusicSession.sendRemoteCommand(\"next\")") &&
                shell.contains("MusicSession.sendRemoteCommand(\"prev\")"),
        )
        assertTrue(
            "Локальное воспроизведение остаётся прямым управлением плеером",
            shell.contains("MarsMusicPlayer.togglePlay()"),
        )
    }

    @Test
    fun listenHereButtonCallsTransferAndReportsErrors() {
        assertTrue(
            "«Слушать здесь» обязана звать MusicSession.requestTransferHere",
            shell.contains("MusicSession.requestTransferHere {"),
        )
        assertTrue(
            "Ошибка переноса показывается в статусной строке, а не теряется",
            shell.contains("statusView.text = message"),
        )
        assertTrue(
            "Кнопка «Слушать здесь» уходит в хост каркаса",
            scaffold.contains("host.onMiniPlayerListenHere()"),
        )
    }

    @Test
    fun volumeSliderIsASecondRowAndGoesThroughMusicSession() {
        val volumeRow = scaffold.substringAfter("val miniVolumeRow = LinearLayout(context)").substringBefore("miniPlayerBox.addView(miniVolumeRow")
        assertTrue("Слайдер живёт во второй строке полосы", volumeRow.contains("SeekBar(context)"))
        assertTrue("Диапазон слайдера 0..100", volumeRow.contains("max = 100"))
        assertTrue(
            "Слайдер сообщает значение в хост (решение локально/пульт — в Activity)",
            volumeRow.contains("host.onMiniPlayerVolume(value)"),
        )
        assertTrue(
            "Слайдер обязан проходить через MusicSession.setVolume с onLocal",
            shell.contains("MusicSession.setVolume(target, onLocal = !miniPlayerState.isRemote)"),
        )
    }

    @Test
    fun stripCarriesNoHexColorsAndNoTypographicGlyphs() {
        // Полоса строится только из MarsTheme.*: литеральных hex-цветов в её коде нет.
        val miniBlock = scaffold
            .substringAfter("// Полоса мини-плеера (wave31)")
            .substringBefore("// Статусная строка")
        listOf('\u00B7', '\u2022').forEach { glyph ->
            assertFalse(
                "Полоса не должна содержать глиф U+%04X".format(glyph.code),
                miniBlock.contains(glyph),
            )
        }
        assertFalse(
            "Цвета полосы обязаны приходить из MarsTheme, а не из hex-литералов",
            miniBlock.contains("0x"),
        )
        assertTrue("Иконка громкости — из темы", miniBlock.contains("MarsTheme.TEXT_MUTED"))
    }

    @Test
    fun remoteChipLabelComesFromTheSharedRemotePolicy() {
        assertTrue(
            "Строка «Играет на X»/«Пауза на X» обязана приходить из RemoteSessionPolicy",
            presenter.contains("RemoteSessionPolicy.remoteChipLabel(view)"),
        )
        assertFalse(
            "Презентер не дублирует текст remote-подписи своими литералами",
            presenter.contains("\"Играет на ") || presenter.contains("\"Пауза на "),
        )
    }
}
