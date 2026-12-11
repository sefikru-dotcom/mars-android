package ru.mars.mobile

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Контракт покрытия нижним баром (волна 38): требование владельца — бар
 * виден на КАЖДОЙ странице, он быстрый доступ вместо прежнего правого бара.
 *
 * Instrumentation-слоя в проекте нет, поэтому состав закреплён по РЕАЛЬНЫМ
 * production-исходникам (тот же паттерн, что у `ProjectsShellContractTest`):
 * удаление вызова [NavBarNavigation.attach] или `bottomBar` на экране ломает тест.
 *
 * Исключения — только экраны, где бар физически перекрыл бы главное действие
 * (композер диалога, мини-плеер музыки) либо это вход/голос/сплэш.
 */
class NavBarCoverageContractTest {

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

    private fun screen(name: String): String =
        // Музыкальный экран разрезан на секции: поле `root` и бар живут в
        // MusicShellSection.kt, поэтому контракт читает оба файла — иначе
        // проверка «бар стоит в корне» смотрела бы в файл без корня.
        if (name == "MusicActivity") {
            source("src/main/java/ru/mars/mobile/MusicActivity.kt") + "\n" +
                source("src/main/java/ru/mars/mobile/MusicShellSection.kt")
        } else {
            source("src/main/java/ru/mars/mobile/$name.kt")
        }

    private fun scaffoldBar(destination: AppDestination): String =
        "bottomBar = { root -> NavBarNavigation.attach(this, root, AppDestination.${destination.name}) }"

    private fun attachCall(destination: AppDestination): String =
        "NavBarNavigation.attach(this, root, AppDestination.${destination.name})"

    /**
     * Экраны на общем shell: бар приходит через `bottomBar` — оболочка сама
     * кладёт его под контентом и перестаёт отдавать нижний safe-area корню.
     */
    private val scaffolded: Map<String, AppDestination> = mapOf(
        "CronActivity" to AppDestination.SCHEDULER,
        "InsightsActivity" to AppDestination.ANALYTICS,
        "KanbanActivity" to AppDestination.KANBAN,
        "MemoryActivity" to AppDestination.MEMORY,
        "ProfilesActivity" to AppDestination.SPACES,
        "ProjectsActivity" to AppDestination.PROJECTS,
        "ProjectsDetailActivity" to AppDestination.PROJECTS,
        "SkillsActivity" to AppDestination.SKILLS,
        "SpacesActivity" to AppDestination.SPACES,
        "TodosActivity" to AppDestination.TASKS,
    )

    /** Экраны со своим layout: бар вставляется в корень напрямую. */
    private val handAttached: Map<String, AppDestination> = mapOf(
        "ChatSessionsActivity" to AppDestination.CHAT,
        "SettingsActivity" to AppDestination.SETTINGS,
        "MusicActivity" to AppDestination.MUSIC,
    )

    // --- Бар есть ----------------------------------------------------------------------

    @Test
    fun `every scaffold section screen passes the bar for its own section`() {
        scaffolded.forEach { (name, destination) ->
            val text = screen(name)
            assertTrue(
                "$name обязан передать bottomBar с разделом $destination — иначе нижнего бара на экране нет",
                text.contains(scaffoldBar(destination)),
            )
            assertTrue(
                "$name обязан строиться на общем shell разделов",
                text.contains("SectionScaffold.create("),
            )
        }
    }

    @Test
    fun `own-layout screens attach the bar to their root directly`() {
        handAttached.forEach { (name, destination) ->
            val text = screen(name)
            assertTrue(
                "$name обязан вставить бар в корень разделом $destination",
                text.contains(attachCall(destination)),
            )
        }
    }

    @Test
    fun `bar destination follows NavBarPolicy for every covered screen`() {
        (scaffolded + handAttached).forEach { (name, destination) ->
            val text = screen(name)
            val declared = Regex("NavBarNavigation\\.attach\\(this, root, AppDestination\\.(\\w+)\\)")
                .findAll(text).map { it.groupValues[1] }.toSet()
            assertTrue("$name обязан объявить ровно один раздел бара, найдено: $declared", declared.size == 1)
            val section = AppDestination.valueOf(declared.first())
            assertTrue(
                "раздел бара на $name должен совпадать с объявленным ($destination)",
                section == destination,
            )
            // Активная вкладка — не «догадка экрана»: её считает политика.
            assertTrue(
                "вкладка для $section обязана вычисляться NavBarPolicy.activeTabFor (одна на весь клиент)",
                NavBarPolicy.activeTabFor(section) ==
                    when (section) {
                        AppDestination.CHAT -> NavBarTab.CHAT
                        AppDestination.MUSIC -> NavBarTab.MUSIC
                        else -> NavBarTab.MORE
                    },
            )
        }
    }

    // --- Нижний safe-area не считается дважды -------------------------------------------

    @Test
    fun `screens with the bar never take the bottom safe area themselves`() {
        (scaffolded.keys + handAttached.keys).forEach { name ->
            val text = screen(name)
            assertFalse(
                "$name не должен отдавать нижний safe-area корню: его забирает бар (иначе двойной отступ)",
                text.contains("systemBars.bottom") || text.contains("bars.bottom"),
            )
            assertFalse(
                "$name не должен держать ВТОРОЙ insets-слушатель — нижний inset выставляет только бар",
                text.split("ViewCompat.setOnApplyWindowInsetsListener").size > 2,
            )
        }
    }

    /**
     * Волна 39: бар обязан идти ВО ВСЮ ширину экрана. Раньше на части экранов он
     * лежал внутри корня с боковыми полями GUTTER — полоса была на 32dp уже
     * контента, что читалось как «обрезанный бар». Проверка ловит возврат бара в
     * отступленный контейнер: бар добавляется только в `root`, а поля живут на
     * промежуточной колонке.
     */
    @Test
    fun `the bar is attached to an unpadded root so it spans the full width`() {
        val scaffold = source("src/main/java/ru/mars/mobile/SectionScaffold.kt")
        // Корень оболочки не должен задавать боковые поля.
        val rootBlock = scaffold.substringAfter("val root = LinearLayout(activity).apply {")
            .substringBefore("}")
        assertFalse(
            "корень оболочки не задаёт padding — иначе бар станет уже экрана",
            rootBlock.contains("setPadding"),
        )
        assertTrue(
            "поля контента обязаны жить на промежуточной колонке",
            scaffold.contains("val column = LinearLayout(activity).apply {"),
        )
        // Бар ставится в root, не в колонку с полями.
        assertTrue(
            "бар вставляется в корень без полей",
            scaffold.contains("if (bottomBar != null) bottomBar(root)"),
        )
    }

    @Test
    fun `own-layout screens keep an unpadded root above the bar`() {
        // Экраны со своим layout дублируют каркас вручную: там, где корень раньше
        // сам отдавал боковые поля, бар был уже контента.
        listOf("HomeActivity", "SettingsActivity", "ChatSessionsActivity").forEach { name ->
            val text = screen(name)
            assertTrue(
                "$name обязан держать контент в промежуточной колонке — бар идёт в корень во всю ширину",
                text.contains("column.addView(") || text.contains("root.addView(buildListContent"),
            )
        }
    }

    // --- Бар НЕ ставится и не ставится дважды -------------------------------------------

    @Test
    fun `dialog composer and entry screens stay without the bar`() {
        // Композер диалога: бар лёг бы на поле ввода и кнопку отправки.
        val chat = screen("ChatActivity")
        assertFalse("ChatActivity с композером не должен получать бар", chat.contains("NavBarNavigation.attach"))
        assertFalse("ChatActivity не должен строить бар", chat.contains("BottomNavBar("))
        // Вход, голос и сплэш — вне разделов.
        listOf("MainActivity", "VoiceModeActivity", "SplashActivity").forEach { name ->
            val text = screen(name)
            assertFalse("$name — экран вне разделов, бар не ставится", text.contains("NavBarNavigation.attach"))
            assertFalse("$name — экран вне разделов, бар не ставится", text.contains("BottomNavBar("))
        }
    }

    @Test
    fun `music keeps the mini player and no longer builds its own tab bar`() {
        // Волна 39: владелец потребовал УБРАТЬ бар вкладок музыки (он наезжал на
        // мини-плеер и дублировал быстрый доступ) и поставить общий бар Марса.
        // Проверяем обе половины требования, чтобы «убрали лишнее» не превратилось
        // в «убрали и нужное».
        val music = screen("MusicActivity")
        assertTrue("мини-плеер музыки обязан остаться на месте", music.contains("buildPlayerBar()"))
        assertTrue(
            "общий бар Марса обязан стоять на экране музыки",
            music.contains("NavBarNavigation.attach(this, root, AppDestination.MUSIC)"),
        )
        assertFalse(
            "своего бара вкладок у музыки больше нет — он перекрывал мини-плеер",
            music.contains("buildBottomNav()"),
        )
    }

    @Test
    fun `local chat screens keep their own context and no bar`() {
        // NavBarPolicy.isBarVisible(LOCAL) == false: у локального чата свой контекст
        // (свой провайдер, свои настройки), вкладки Марса к нему не относятся.
        listOf(
            "LocalChatActivity",
            "LocalMemoryActivity",
            "LocalProviderSettingsActivity",
            "LocalSessionsActivity",
        ).forEach { name ->
            val text = screen(name)
            assertFalse("$name — локальный контекст, бар не ставится", text.contains("NavBarNavigation.attach"))
            assertFalse("$name — локальный контекст, бар не ставится", text.contains("bottomBar ="))
        }
    }

    @Test
    fun `home and more screens already carry the bar and keep their own instance`() {
        // Главная и «Ещё» идут ОДНИМ путём с остальными экранами —
        // NavBarNavigation.attach, а не собственным BottomNavBar: расхождение
        // дало бы разное поведение одной и той же иконки.
        val home = screen("HomeActivity")
        assertTrue(
            "главная обязана иметь бар через NavBarNavigation.attach",
            home.contains("NavBarNavigation.attach("),
        )
        assertTrue(
            "главная передаёт раздел null (это HOME) и reselect SCROLL_TOP",
            home.contains("section = null") &&
                home.contains("NavBarNavigation.Reselect.SCROLL_TOP"),
        )
        assertTrue(
            "тап по активной «Главной» прокручивает наверх — через resume-колбэк, а не переоткрытием",
            home.contains("onScrollTop = {"),
        )
        // «Ещё» — общий экран разделов, тоже с баром.
        val more = screen("MoreActivity")
        assertTrue(
            "экран «Ещё» обязан передать bottomBar оболочке разделов",
            more.contains("bottomBar = { root ->"),
        )
        assertTrue(
            "«Ещё» подсвечивает вкладку MORE",
            more.contains("AppDestination.SETTINGS"),
        )
    }

    // --- Переходы не создают второй экземпляр -------------------------------------------

    @Test
    fun `tab intents reuse screens instead of stacking duplicates`() {
        val nav = source("src/main/java/ru/mars/mobile/NavBarNavigation.kt")
        assertTrue(
            "главная переиспользуется через CLEAR_TOP|SINGLE_TOP — иначе тап плодил бы экземпляры хаба",
            nav.contains("FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP"),
        )
        assertTrue(
            "список диалогов открывается корнем раздела CHAT (тоже CLEAR_TOP|SINGLE_TOP внутри)",
            nav.contains("AppNavIntents.sessionListIntent(activity)"),
        )
        // Гвард «тап по активной вкладке не запускает Activity» сохранён, и с волны 40
        // переход обязан идти через ОБЩИЙ ритм клиента ([ScreenTransitions]): системная
        // анимация окна даёт каждому экрану свой тайминг, и на стыке двух Activity с
        // новым GL-фоном это читается как подвисание. Проверка стала строже: нужен и
        // гвард, и общий helper, и Intent из [NavBarNavigation.intentFor].
        assertTrue(
            "тап по активной вкладке не запускает Activity",
            nav.contains("tab != active -> ScreenTransitions.start(activity, intentFor(activity, tab))"),
        )
        assertTrue(
            "музыка открывается разделом, а не самодельным Intent",
            nav.contains("AppNavIntents.sectionIntent(activity, AppDestination.MUSIC)"),
        )
        assertTrue(
            "«Ещё» ведёт на экран разделов MoreActivity",
            nav.contains("NavBarTab.MORE -> Intent(activity, MoreActivity::class.java)"),
        )
    }
}
