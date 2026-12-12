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
    fun volumeSliderIsGoneFromTheStripAndProgressTakesItsPlace() {
        // Волна 41: в мини-полосе НЕТ шкалы громкости — на её месте ползунок трека.
        // Громкость осталась в раскрытом плеере, где для неё есть отдельная строка.
        val bar = source("src/main/java/ru/mars/mobile/MusicMiniBarView.kt")
        assertTrue("Полоса обязана иметь ползунок прогресса", bar.contains("progressSeek = SeekBar(context)"))
        assertTrue("Ползунок прогресса подписан для TalkBack", bar.contains("contentDescription = \"Позиция трека\""))
        assertFalse(
            "В мини-полосе не должно остаться слайдера громкости",
            bar.contains("contentDescription = \"Громкость\""),
        )
        assertTrue(
            "Перемотка идёт в хост (локально/пульт решает Activity)",
            bar.contains("if (fromUser) onSeek(value)"),
        )
        assertTrue(
            "Перемотка в чате: локально плеером, при чужой сессии — пультом",
            shell.contains("internal fun ChatActivity.miniPlayerSeekChanged(percent: Int)") &&
                shell.contains("MusicSession.sendRemoteCommand(\"seek\"") &&
                shell.contains("MarsMusicPlayer.seekTo(positionMs)"),
        )
    }

    @Test
    fun stripIsOneSharedComponentOnAllSurfaces() {
        // Главная причина волны 40: полоса была нарисована трижды и разошлась.
        // Теперь экран диалога и список диалогов строят ОДИН MusicMiniBarView.
        assertTrue(
            "Каркас чата обязан строить общий компонент полосы",
            scaffold.contains("val miniBar = MusicMiniBarView("),
        )
        val sessions = source("src/main/java/ru/mars/mobile/ChatSessionsActivity.kt")
        assertTrue(
            "Список диалогов обязан строить тот же компонент",
            sessions.contains("miniBar = MusicMiniBarView("),
        )
        assertFalse(
            "Третьей копии раскладки в каркасе чата быть не должно",
            scaffold.contains("val miniPlayerRow = LinearLayout(context)"),
        )
        assertTrue(
            "Activity держит ссылку на общий компонент",
            activity.contains("internal lateinit var chatMiniBar: MusicMiniBarView"),
        )
    }

    @Test
    fun heartStandsAfterNextAndNotBetweenPlayAndNext() {
        // Жалоба волны 40: сердечко стояло между паузой и «следующий».
        val bar = source("src/main/java/ru/mars/mobile/MusicMiniBarView.kt")
        val transport = bar.substringAfter("playBtn = MarsTheme.circleIconButton(")
            .substringBefore("root.addView(row,")
        val nextIndex = transport.indexOf("R.drawable.ic_skip_next")
        val heartIndex = transport.indexOf("R.drawable.ic_favorite_border")
        assertTrue("В полосе есть «следующий трек»", nextIndex >= 0)
        assertTrue("В полосе есть сердечко", heartIndex >= 0)
        assertTrue(
            "Сердечко обязано идти ПОСЛЕ «следующий», а не разрывать транспорт",
            heartIndex > nextIndex,
        )
    }

    @Test
    fun stripCarriesNoHexColorsAndNoTypographicGlyphs() {
        // Полоса строится только из MarsTheme.*: литеральных hex-цветов в её коде нет.
        val bar = source("src/main/java/ru/mars/mobile/MusicMiniBarView.kt")
        listOf('\u00B7', '\u2022').forEach { glyph ->
            assertFalse(
                "Полоса не должна содержать глиф U+%04X".format(glyph.code),
                bar.contains(glyph),
            )
        }
        assertFalse(
            "Цвета полосы обязаны приходить из MarsTheme, а не из hex-литералов",
            bar.contains("0x"),
        )
        assertTrue("Цвета полосы — из темы", bar.contains("MarsTheme.ACCENT"))
        assertFalse(
            "Третьей копии полосы в каркасе чата нет — там только вызов компонента",
            scaffold.contains("ColorStateList.valueOf(MarsTheme.ACCENT)\n                )\n            }\n        }\n        miniPlayerRow.addView"),
        )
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
