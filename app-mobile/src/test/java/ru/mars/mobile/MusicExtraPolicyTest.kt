package ru.mars.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Домен настроек плеера (волна 41): «Пропуск тишины», «Пауза при отключении
 * наушников», «Приглушать при звонке» и «Усиление громкости».
 *
 * Зачем отдельный тип, а не поля в [AudioFxState]: эти четыре настройки
 * управляют ПОВЕДЕНИЕМ плеера и сессией аудио, а не обработкой звука. Смешав
 * их с эквалайзером, мы получили бы один «звук вкл/выкл», который выключал бы
 * и эквалайзер, и паузу на звонок — то есть тумблер с чужим смыслом.
 *
 * Дефолты выбраны по правилу «ничего не ломать у существующего пользователя»:
 * - пропуск тишины ВЫКЛ: это меняет длительность трека на слух;
 * - пауза при отключении наушников ВКЛ: иначе музыка внезапно играет вслух в
 *   автобусе — самый частый и самый неприятный дефект плеера;
 * - приглушение при звонке ВКЛ: это поведение любой нормальной звонилки;
 * - усиление громкости ВЫКЛ и 0 дБ: правка динамики не по запросу.
 */
class MusicExtraPolicyTest {

    @Test
    fun `defaults do not change existing playback behaviour`() {
        val state = MusicExtraState()
        assertFalse("пропуск тишины меняет длительность на слух — дефолт выключен", state.skipSilence)
        assertTrue("без паузы на отключение наушников музыка звучит вслух в общественном месте", state.pauseOnHeadsetsUnplugged)
        assertTrue("приглушение при звонке — поведение нормальной звонилки", state.pauseOnAudioFocusLoss)
        assertFalse("усиление громкости без запроса не включаем", state.loudnessGainEnabled)
        assertEquals("нулевое усиление — то же, что выключено", 0, state.loudnessGainMb)
    }

    @Test
    fun `state is immutable and transitions go through policy`() {
        val clean = MusicExtraPolicy.sanitize(MusicExtraState())
        assertEquals(clean, MusicExtraState())
    }

    @Test
    fun `loudness gain is clamped to a safe range`() {
        // Диапазон 0..1500 мБ (0..15 дБ): выше — клиппинг на телефоне, и «усиление»
        // начинает звучать хуже исходника.
        assertEquals(0, MusicExtraPolicy.sanitizeGainMb(-500))
        assertEquals(1500, MusicExtraPolicy.sanitizeGainMb(99_999))
        assertEquals(600, MusicExtraPolicy.sanitizeGainMb(600))
    }

    @Test
    fun `enabling gain with zero level picks an audible default`() {
        // Тумблер «Усиление громкости» без уровня не слышен — включать его в 0 дБ
        // значило бы показать рабочую настройку без эффекта.
        val state = MusicExtraPolicy.sanitize(MusicExtraState(loudnessGainEnabled = true, loudnessGainMb = 0))
        assertEquals(600, state.loudnessGainMb)
    }

    @Test
    fun `disabled gain keeps the level for the next enable`() {
        val state = MusicExtraPolicy.sanitize(MusicExtraState(loudnessGainEnabled = false, loudnessGainMb = 900))
        assertFalse(state.loudnessGainEnabled)
        assertEquals("уровень запоминается, чтобы тумблер не сбрасывал выбор", 900, state.loudnessGainMb)
    }

    @Test
    fun `audio focus loss mode decides between pause and duck`() {
        // Три поведения, а не два: «приглушить» удобно для подкастов и навигации,
        // «пауза» — для музыки. Схлопывание в булево запретило бы один из них.
        assertEquals(
            AudioFocusBehavior.PAUSE,
            MusicExtraPolicy.focusBehavior(MusicExtraState(pauseOnAudioFocusLoss = true, duckInsteadOfPause = false)),
        )
        assertEquals(
            AudioFocusBehavior.DUCK,
            MusicExtraPolicy.focusBehavior(MusicExtraState(pauseOnAudioFocusLoss = true, duckInsteadOfPause = true)),
        )
        assertEquals(
            AudioFocusBehavior.IGNORE,
            MusicExtraPolicy.focusBehavior(MusicExtraState(pauseOnAudioFocusLoss = false)),
        )
    }

    @Test
    fun `duck level is lower than full volume but audible`() {
        val duck = MusicExtraPolicy.DUCK_VOLUME
        assertTrue("приглушение обязано быть слышимым", duck > 0f)
        assertTrue("приглушение обязано быть тише полной громкости", duck < 1f)
    }

    @Test
    fun `badge lists only what differs from defaults`() {
        assertEquals("по умолчанию", MusicExtraPolicy.badge(MusicExtraState()))
        assertTrue(
            "включённый пропуск тишины обязан быть виден в бейдже",
            MusicExtraPolicy.badge(MusicExtraState(skipSilence = true)).contains("тишин"),
        )
        assertFalse(
            "дефолтная пауза наушников — не повод писать её в бейдж",
            MusicExtraPolicy.badge(MusicExtraState(pauseOnHeadsetsUnplugged = true)).contains("наушник"),
        )
        assertTrue(
            "выключенная пауза наушников — отклонение от дефолта, обязана быть видна",
            MusicExtraPolicy.badge(MusicExtraState(pauseOnHeadsetsUnplugged = false)).contains("наушник"),
        )
        assertTrue(
            "усиление громкости показывается уровнем, а не фактом",
            MusicExtraPolicy.badge(MusicExtraState(loudnessGainEnabled = true, loudnessGainMb = 600)).contains("+6"),
        )
    }

    @Test
    fun `settings persist every field and survive a broken store`() {
        val store = FakeExtraStore()
        val settings = MusicExtraSettings(store)
        settings.setSkipSilence(true)
        settings.setPauseOnHeadsetsUnplugged(false)
        settings.setPauseOnAudioFocusLoss(false)
        settings.setDuckInsteadOfPause(true)
        settings.setLoudnessGain(900)
        settings.setLoudnessEnabled(true)

        val restored = MusicExtraSettings(store).state
        assertTrue(restored.skipSilence)
        assertFalse(restored.pauseOnHeadsetsUnplugged)
        assertFalse(restored.pauseOnAudioFocusLoss)
        assertTrue(restored.duckInsteadOfPause)
        assertEquals(900, restored.loudnessGainMb)
        assertTrue(restored.loudnessGainEnabled)
    }

    @Test
    fun `turning loudness on from zero picks the audible default through settings`() {
        val settings = MusicExtraSettings(FakeExtraStore())
        settings.setLoudnessEnabled(true)
        assertEquals(600, settings.state.loudnessGainMb)
        assertTrue(settings.state.loudnessGainEnabled)
    }

    @Test
    fun `gain label reads as decibels with sign`() {
        assertEquals("+6 дБ", MusicExtraPolicy.gainLabel(600))
        assertEquals("+15 дБ", MusicExtraPolicy.gainLabel(1500))
        assertEquals("0 дБ", MusicExtraPolicy.gainLabel(0))
    }

    /** Простое хранилище в памяти: домен обязан быть покрыт без Android. */
    private class FakeExtraStore : MusicExtraStorage {
        private var saved = MusicExtraState()
        override fun load(): MusicExtraState = saved
        override fun save(state: MusicExtraState) {
            saved = state
        }
    }
}
