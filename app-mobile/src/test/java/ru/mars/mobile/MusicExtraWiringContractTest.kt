package ru.mars.mobile

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Source-контракт проводки настроек поведения плеера (волна 41).
 *
 * Почему source-контракт, а не поведенческий тест: [MarsMusicPlayer] — Android-обвязка
 * над ExoPlayer и аудиоэффектами, а Robolectric в проекте нет (конвенция проекта — не
 * добавлять его ради одной проверки). Поэтому решения покрыты JVM-тестами
 * ([MusicExtraPolicyTest]), а ПРОВОДКА — чтением реального production-исходника,
 * как это уже сделано для SettingsActivity и музыкальных экранов.
 *
 * Что здесь важно и легко потерять при рефакторинге:
 *  - плеер обязан ПРИНИМАТЬ снимок настроек поведения (иначе тумблеры — декорация);
 *  - `skipSilence` применяется и к живому движку, и к каждому новому (это свойство
 *    ExoPlayer, а движок пересоздаётся на каждом треке);
 *  - `LoudnessEnhancer` — тоже аудиоэффект сессии, значит создаётся в `attachAudioFx`
 *    и освобождается в `releaseAudioFx`, иначе утечка на каждой смене трека;
 *  - приёмник `ACTION_AUDIO_BECOMING_NOISY` регистрируется ОДИН раз на процесс: вторая
 *    регистрация в Activity оставила бы паузу работающей после смерти экрана.
 */
class MusicExtraWiringContractTest {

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

    private val player by lazy { source("src/main/java/ru/mars/mobile/MarsMusicPlayer.kt") }
    private val activity by lazy { source("src/main/java/ru/mars/mobile/MusicActivity.kt") }
    private val shell by lazy { source("src/main/java/ru/mars/mobile/MusicShellSection.kt") }
    private val settings by lazy { source("src/main/java/ru/mars/mobile/MusicAudioSettingsSection.kt") }

    @Test
    fun `player accepts the behaviour snapshot`() {
        assertTrue(
            "плеер обязан принимать снимок настроек поведения — иначе тумблеры декоративны",
            player.contains("fun setMusicExtra("),
        )
        assertTrue(
            "снимок хранится в процессном состоянии с дефолтом [MusicExtraState]",
            player.contains("var musicExtra: MusicExtraState = MusicExtraState()"),
        )
    }

    @Test
    fun `skip silence is applied to the live engine and to every fresh one`() {
        val setter = player.substringAfter("fun applySkipSilence(")
            .substringBefore("fun ")
        assertTrue(
            "пропуск тишины применяется к живому движку",
            setter.contains("setSkipSilenceEnabled"),
        )
        // Движок пересоздаётся на каждом треке (startCurrentTrack) — без применения
        // в момент сборки настройка терялась бы после первого же перехода.
        val start = player.substringAfter("private fun startCurrentTrack(")
            .substringBefore("private val engineListener")
        assertTrue(
            "свежий движок обязан получить пропуск тишины при сборке",
            start.contains("applySkipSilence(") || start.contains("setSkipSilenceEnabled"),
        )
    }

    @Test
    fun `loudness enhancer lives with the other session effects`() {
        assertTrue(
            "LoudnessEnhancer — эффект аудиосессии, создаётся вместе с остальными",
            player.contains("LoudnessEnhancer("),
        )
        val attach = player.substringAfter("private fun attachAudioFx(")
            .substringBefore("fun ")
        assertTrue("усиление создаётся при подключении эффектов", attach.contains("LoudnessEnhancer"))

        // Освобождение обязательно: иначе на каждой смене трека остаётся живой эффект.
        // Граница участка — до следующей объявленной функции, а не до первой `}`:
        // первая скобка принадлежит лямбде runCatching и обрезала бы тело.
        val release = player.substringAfter("private fun releaseAudioFx(")
            .substringBefore("fun togglePlay(")
        assertTrue("усиление освобождается вместе с сессией", release.contains("loudness"))
        assertTrue(
            "усиление обнуляется, иначе release снова дёргал бы освобождённый эффект",
            release.contains("loudness = null"),
        )
    }

    @Test
    fun `headset unplug is handled once per process not per screen`() {
        assertTrue(
            "ACTION_AUDIO_BECOMING_NOISY обрабатывается в плеере (один на процесс)",
            player.contains("ACTION_AUDIO_BECOMING_NOISY"),
        )
        assertFalse(
            "экран музыки не должен регистрировать приёмник сам — иначе пауза умирает вместе с экраном",
            activity.contains("ACTION_AUDIO_BECOMING_NOISY"),
        )
    }

    @Test
    fun `audio focus request honours the configured behaviour`() {
        assertTrue(
            "плеер обязан запрашивать аудиофокус, иначе звонок не приглушает музыку",
            player.contains("requestAudioFocus"),
        )
        assertTrue(
            "поведение при потере фокуса считается чистой политикой",
            player.contains("MusicExtraPolicy.focusBehavior("),
        )
        assertTrue(
            "приглушение использует уровень из политики, а не литерал",
            player.contains("MusicExtraPolicy.DUCK_VOLUME"),
        )
    }

    @Test
    fun `settings screen renders the behaviour section from the same settings holder`() {
        assertTrue(
            "диалог музыки обязан перерисовывать секцию поведения",
            settings.contains("renderPlayerBody("),
        )
        assertTrue(
            "музыкальный экран создаёт MusicExtraSettings из тех же prefs",
            activity.contains("MusicExtraSettings("),
        )
        assertTrue(
            "снимок настроек поведения отправляется в плеер при старте экрана",
            activity.contains("MarsMusicPlayer.setMusicExtra("),
        )
    }

    @Test
    fun `settings icon reflects behaviour deviations too`() {
        val icon = settings.substringAfter("private fun MusicActivity.updateSettingsIcon()")
            .substringBefore("/** Opens the explicit")
        assertTrue(
            "отклонения поведения обязаны подсвечивать шестерёнку, иначе их не видно",
            icon.contains("MusicExtraPolicy.badge(") || icon.contains("musicExtra.state"),
        )
    }

    @Test
    fun `header keeps a single gear that opens music settings`() {
        assertTrue(
            "шестерёнка музыки обязана открывать диалог музыки, а не экран настроек Марса",
            shell.contains("onMusicSettingsClicked()"),
        )
        assertFalse(
            "переход в SettingsActivity из шапки музыки — это и есть жалоба владельца",
            shell.contains("SettingsActivity") || shell.contains("AppDestination.SETTINGS"),
        )
    }
}
