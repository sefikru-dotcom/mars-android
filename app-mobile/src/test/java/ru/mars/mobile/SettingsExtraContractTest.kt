package ru.mars.mobile

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Source-контракт новых секций экрана «Настройки» (волна 41).
 *
 * Зачем source-контракт: экран — Android-обвязка (`SharedPreferences`, `Switch`,
 * `Dialog`), Robolectric в проекте нет. Решения (что за пункты, какие тексты,
 * какие prefs-ключи) вынесены в чистую [SettingsExtraPolicy] и покрыты JVM-тестами
 * `SettingsExtraPolicyTest`; здесь закреплена ПРОВОДКА — что экран действительно
 * показывает эти пункты и пишет в те же prefs-файлы, которые читает чат.
 *
 * Главная ловушка, которую этот тест ловит: настройка, записанная в ДРУГОЙ файл
 * prefs, чем читает чат, выглядит рабочей, но не действует. Ключи файлов здесь
 * сверяются с реальными читателями ([ChatInitSection] для режима хода и автосжатия,
 * [VoiceProsodyPrefs] для темпа речи).
 */
class SettingsExtraContractTest {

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

    /**
     * Экран настроек + его секции-расширения читаются ОДНИМ набором: после выноса
     * секций в [SettingsExtraSections] проверка «секция на экране» обязана видеть
     * оба файла, иначе она краснеет от самого факта выноса, а не от дефекта.
     */
    private val settings by lazy {
        listOf(
            "src/main/java/ru/mars/mobile/SettingsActivity.kt",
            "src/main/java/ru/mars/mobile/SettingsExtraSections.kt",
            "src/main/java/ru/mars/mobile/SettingsExtraPolicy.kt",
        ).joinToString("\n") { source(it) }
    }

    /** Только экран — для проверок порядка секций (порядок задаётся в buildView). */
    private val settingsScreen by lazy { source("src/main/java/ru/mars/mobile/SettingsActivity.kt") }
    private val chatInit by lazy { source("src/main/java/ru/mars/mobile/ChatInitSection.kt") }
    private val prosodyPrefs by lazy { source("src/main/java/ru/mars/mobile/VoiceProsodyPrefs.kt") }

    @Test
    fun `chat section exists and renders the activity mode`() {
        assertTrue(
            "экран настроек обязан показывать режим отображения хода — он уже работает в чате",
            settings.contains("SettingsExtraPolicy.ACTIVITY_MODE_SECTION"),
        )
        assertTrue(
            "режим читается из того же файла prefs, что и чат",
            settings.contains("mars-activity-mode"),
        )
        assertTrue(
            "файл режима в настройках — именно тот, что читает чат",
            chatInit.contains("mars-activity-mode"),
        )
    }

    @Test
    fun `chat section renders auto compression`() {
        assertTrue(
            "автосжатие контекста обязано настраиваться из настроек",
            settings.contains("SettingsExtraPolicy.AUTO_COMPRESSION_SECTION"),
        )
        assertTrue(
            "автосжатие пишется в тот же файл, что читает чат",
            settings.contains("mars-auto-compression"),
        )
        assertTrue(chatInit.contains("mars-auto-compression"))
    }

    @Test
    fun `voice section renders speech rate`() {
        assertTrue(
            "темп речи обязан быть в настройках: он уже применяется в чате",
            settings.contains("SettingsExtraPolicy.VOICE_RATE_SECTION"),
        )
        assertTrue(
            "темп пишется в файл тембра, который читает голосовой слой",
            settings.contains("VoiceProsodyPrefs"),
        )
        assertTrue(
            "файл тембра — единый с голосовым слоем",
            prosodyPrefs.contains("mars-voice-prosody"),
        )
    }

    @Test
    fun `chat section sits before voice section and both before data`() {
        val chatAt = settingsScreen.indexOf("SettingsExtraPolicy.CHAT_SECTION")
        val voiceAt = settingsScreen.indexOf("SettingsExtraPolicy.VOICE_SECTION")
        val dataAt = settingsScreen.indexOf("SettingsExtraPolicy.DATA_SECTION")
        assertTrue("секция «Чат» обязана быть на экране", chatAt >= 0)
        assertTrue("секция «Голос» обязана быть на экране", voiceAt >= 0)
        assertTrue("секция данных обязана быть на экране", dataAt >= 0)
        assertTrue("«Чат» идёт выше «Голоса»: его меняют чаще", chatAt < voiceAt)
        assertTrue(
            "настройки общения идут выше служебных данных: их меняют чаще",
            voiceAt < dataAt,
        )
    }

    @Test
    fun `the settings screen does not hardcode machine specific or fake labels`() {
        for (fake in listOf("Stef", "POCO", "HyperOS")) {
            assertFalse(
                "захардкоженная подпись «$fake» ложно показывается на другом устройстве",
                settings.contains(fake),
            )
        }
    }

    @Test
    fun `music settings dialog keeps all four sections`() {
        val audio = source("src/main/java/ru/mars/mobile/MusicAudioSettingsSection.kt")
        val body = audio.substringAfter("private fun MusicActivity.renderSettingsBody(")
            .substringBefore("private fun MusicActivity.renderPlayerBody(")
        listOf("renderPlayerBody", "renderSoundBody", "renderPlaybackBody", "renderQualityBody").forEach {
            assertTrue("секция настроек музыки «$it» пропала из диалога", body.contains("$it("))
        }
    }

    @Test
    fun `auto compression hint reads as a consequence not a mechanism`() {
        // Подсказка обязана объяснять, что произойдёт, а не называть механизм:
        // «автосжатие включено» ничего не говорит о последствиях.
        val enabled = SettingsExtraPolicy.autoCompressionHint(true, 80)
        assertTrue("подсказка содержит порог", enabled.contains("80"))
        assertTrue("подсказка объясняет последствие", enabled.contains("сожмётся"))
        assertTrue(
            "выключенное состояние объясняет, что автосжатия нет",
            SettingsExtraPolicy.autoCompressionHint(false, 80).contains("не сжимается"),
        )
    }

    @Test
    fun `voice rates are inside supported range and steps are distinct`() {
        val rates = SettingsExtraPolicy.VOICE_RATES
        assertTrue("ступеней темпа не меньше четырёх", rates.size >= 4)
        assertTrue("в ступенях есть обычный темп", rates.contains(1.0f))
        rates.forEach { rate ->
            assertTrue(
                "ступень $rate вне поддерживаемого диапазона — голосовой слой её зажмёт молча",
                rate in VoiceProsody.MIN_SPEED..VoiceProsody.MAX_SPEED,
            )
        }
        assertTrue("ступени не повторяются", rates.toSet().size == rates.size)
    }

    @Test
    fun `nearest rate degrades to normal tempo on garbage`() {
        assertTrue("NaN не должен давать край шкалы", SettingsExtraPolicy.nearestRate(Float.NaN) == 1.0f)
        assertTrue(
            "значение вне диапазона не должно давать край шкалы",
            SettingsExtraPolicy.nearestRate(9.0f) == 1.0f,
        )
        assertTrue(
            "1,12 притягивается к ближайшей ступени",
            SettingsExtraPolicy.nearestRate(1.12f) == 1.15f,
        )
    }

    @Test
    fun `threshold snaps to five percent steps inside the band`() {
        assertTrue("порог не уходит ниже 50", SettingsExtraPolicy.sanitizeThreshold(10) == 50)
        assertTrue("порог не уходит выше 95", SettingsExtraPolicy.sanitizeThreshold(200) == 95)
        assertTrue("87 притягивается к 85", SettingsExtraPolicy.snapThreshold(87) == 85)
        assertTrue("93 притягивается к 95", SettingsExtraPolicy.snapThreshold(93) == 95)
    }
}
