package ru.mars.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mars.tv.chat.TvActivityDisplayMode

/**
 * Гейт экрана настроек ТВ.
 *
 * Проверяет то, что легко «поправить» незаметно: состав экрана (пропавший пункт никто
 * не заметит, пока он не понадобится), порядок секций (начинается с того, что человек
 * ищет с дивана первым) и формулировки состояний (три разных ответа про связь, а не
 * «онлайн/офлайн»).
 */
class TvSettingsPolicyTest {

    private fun rows(
        mode: TvActivityDisplayMode = TvActivityDisplayMode.STREAM_WINDOW,
        modelLabel: String? = null,
        profileName: String? = null,
        cacheSize: String = "",
        versionLabel: String = "1.5.13 (37)",
        serverReachable: Boolean? = null,
    ) = TvSettingsPolicy.sections(mode, modelLabel, profileName, cacheSize, versionLabel, serverReachable)
        .flatMap { section -> section.rows.map { section.title to it } }

    // ── Состав ─────────────────────────────────────────────────────────────────

    @Test
    fun `screen has the four sections in the order a person looks for them`() {
        val sections = TvSettingsPolicy.sections(
            TvActivityDisplayMode.STREAM_WINDOW, null, null, "", "1.5.13 (37)", null,
        )
        assertEquals(
            listOf("СЕРВЕР И СВЯЗЬ", "ЧАТ", "ДАННЫЕ И КЭШ", "О ПРИЛОЖЕНИИ"),
            sections.map { it.title },
        )
    }

    @Test
    fun `every setting the TV needs is present exactly once`() {
        val keys = rows().map { it.second.key }
        val required = listOf(
            TvSettingsPolicy.KEY_SERVER,
            TvSettingsPolicy.KEY_CONNECTION,
            TvSettingsPolicy.KEY_PROFILES,
            TvSettingsPolicy.KEY_MODEL,
            TvSettingsPolicy.KEY_MODE,
            TvSettingsPolicy.KEY_CACHE,
            TvSettingsPolicy.KEY_CLEAR_CACHE,
            TvSettingsPolicy.KEY_VERSION,
            TvSettingsPolicy.KEY_LOGOUT,
        )
        required.forEach { key ->
            assertEquals("пункт «$key» должен встречаться ровно один раз", 1, keys.count { it == key })
        }
    }

    @Test
    fun `logout is not the only action and lives on a settings screen`() {
        // До этой волны кнопка «Выход» стояла в сетке дашборда вместо настроек:
        // выйти можно было, а посмотреть настройки — нет.
        val logout = rows().first { it.second.key == TvSettingsPolicy.KEY_LOGOUT }.second
        assertEquals(TvSettingsPolicy.Row.Kind.ACTION, logout.kind)
        assertTrue(
            "выход с подтверждением: подпись обязана предупредить, что понадобится вход",
            logout.hint.isNotBlank(),
        )
    }

    // ── Значения ───────────────────────────────────────────────────────────────

    @Test
    fun `unset values are described, not left blank`() {
        val map = rows().associate { it.second.key to it.second.value }
        assertEquals("по умолчанию сервера", map[TvSettingsPolicy.KEY_MODEL])
        assertEquals("не выбран", map[TvSettingsPolicy.KEY_PROFILES])
        // Кэш ещё не посчитан — многоточие, а не ноль байт: ноль выглядел бы как «кэша нет».
        assertEquals("…", map[TvSettingsPolicy.KEY_CACHE])
    }

    @Test
    fun `set values are shown as given`() {
        val map = rows(modelLabel = "mistral-large-4", profileName = "Стеф", cacheSize = "12.4 МБ")
            .associate { it.second.key to it.second.value }
        assertEquals("mistral-large-4", map[TvSettingsPolicy.KEY_MODEL])
        assertEquals("Стеф", map[TvSettingsPolicy.KEY_PROFILES])
        assertEquals("12.4 МБ", map[TvSettingsPolicy.KEY_CACHE])
    }

    @Test
    fun `mode row shows the current mode and explains it`() {
        val row = rows(mode = TvActivityDisplayMode.STREAM_QUIET)
            .first { it.second.key == TvSettingsPolicy.KEY_MODE }.second
        assertEquals("Тишина", row.value)
        assertEquals(TvActivityDisplayMode.STREAM_QUIET.description, row.hint)
        assertEquals(TvSettingsPolicy.Row.Kind.CHOICE, row.kind)
    }

    @Test
    fun `mode cycling reuses the shared enum order`() {
        // Второй реализации цикла быть не должно: экран не заводит свой порядок.
        assertEquals(
            TvActivityDisplayMode.STREAM_WINDOW,
            TvSettingsPolicy.cycleMode(TvActivityDisplayMode.STREAM_FULL),
        )
        assertEquals(
            TvActivityDisplayMode.STREAM_QUIET,
            TvSettingsPolicy.cycleMode(TvActivityDisplayMode.STREAM_WINDOW),
        )
        assertEquals(
            TvActivityDisplayMode.STREAM_FULL,
            TvSettingsPolicy.cycleMode(TvActivityDisplayMode.STREAM_QUIET),
        )
    }

    @Test
    fun `connection has three answers, not two`() {
        // «Не проверено» — отдельное состояние: показывать «не отвечает» до первой
        // проверки значит пугать без причины.
        assertEquals("не проверено", TvSettingsPolicy.connectionLabel(null))
        assertEquals("отвечает", TvSettingsPolicy.connectionLabel(true))
        assertEquals("не отвечает", TvSettingsPolicy.connectionLabel(false))
    }

    // ── Размер кэша ────────────────────────────────────────────────────────────

    @Test
    fun `cache size uses binary units with sane rounding`() {
        assertEquals("0 Б", TvSettingsPolicy.formatSize(0))
        assertEquals("512 Б", TvSettingsPolicy.formatSize(512))
        assertEquals("1.0 КБ", TvSettingsPolicy.formatSize(1024))
        assertEquals("1.5 КБ", TvSettingsPolicy.formatSize(1536))
        assertEquals("12 МБ", TvSettingsPolicy.formatSize(12L * 1024 * 1024))
        assertEquals("9.8 МБ", TvSettingsPolicy.formatSize((9.8 * 1024 * 1024).toLong()))
    }

    @Test
    fun `negative size is unknown rather than a negative number`() {
        // Битый расчёт не должен выводить «-1 Б»: неизвестное — пустая строка.
        assertEquals("", TvSettingsPolicy.formatSize(-1))
        assertEquals("", TvSettingsPolicy.formatSize(Long.MIN_VALUE))
    }

    @Test
    fun `version label pairs name and build number`() {
        assertEquals("1.5.13 (37)", TvSettingsPolicy.versionLabel("1.5.13", 37))
        assertEquals("", TvSettingsPolicy.versionLabel(null, 37))
        assertEquals("", TvSettingsPolicy.versionLabel("  ", 37))
    }

    // ── Связь с источником ─────────────────────────────────────────────────────

    @Test
    fun `server url is the one the rest of the client uses`() {
        val url = rows().first { it.second.key == TvSettingsPolicy.KEY_SERVER }.second.value
        assertEquals("https://marscore.ru", url)
    }
}
