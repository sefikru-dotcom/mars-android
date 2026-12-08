package ru.mars.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Контракт перевода экрана «Проекты» на общий shell разделов ([SectionScaffold]):
 * shell используется и НЕ дублируется экраном, а офлайн-кэш и retry/статусная
 * семантика сохранены при миграции.
 *
 * Instrumented-слоя для телефона в проекте нет, поэтому проводка закреплена как
 * контракт по РЕАЛЬНОМУ production-исходнику (паттерн [ChatClickPathContractTest]):
 * любое удаление shell-вызова, возврат самодельной шапки/insets или затирание
 * кэша на сбое сети ломает тест. Поведенческая часть (что именно решает политика
 * свежести) проверяется на чистом [OfflineCacheUiPolicy] в последнем тесте.
 */
class ProjectsShellContractTest {

    private fun source(relative: String): String {
        // Unit-тесты Gradle работают из каталога модуля app-mobile; подстраховка —
        // подъём вверх до корня репозитория (worktree/CI могут ставить другой cwd).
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
     * Экран собран из секций-файлов (волна 26): контракт читает хост вместе с
     * секциями, а не один файл. Проверки при этом не ослабляются — набор
     * исходников расширяется ровно на те файлы, где живёт проверяемая проводка.
     */
    private val projects by lazy {
        listOf(
            "src/main/java/ru/mars/mobile/ProjectsActivity.kt",
            "src/main/java/ru/mars/mobile/ProjectsHubPolicy.kt",
            "src/main/java/ru/mars/mobile/ProjectsUi.kt",
            "src/main/java/ru/mars/mobile/ProjectsOverviewSection.kt",
            "src/main/java/ru/mars/mobile/ProjectsCatalogSection.kt",
            "src/main/java/ru/mars/mobile/ProjectsInfraSection.kt",
        ).filter { relative -> exists(relative) }.joinToString("\n") { source(it) }
    }

    /** Есть ли исходник в рабочем дереве (worktree/CI могут ставить другой cwd). */
    private fun exists(relative: String): Boolean {
        var dir: File? = File(".").absoluteFile
        while (dir != null) {
            val current: File = dir
            if (File(current, relative).isFile || File(current, "app-mobile/$relative").isFile) return true
            dir = current.parentFile
        }
        return false
    }
    private val onCreate by lazy {
        projects.substringAfter("override fun onCreate").substringBefore("override fun onDestroy")
    }
    private val onFailure by lazy {
        projects.substringAfter("private fun onFetchFailure").substringBefore("private fun showCachedMetrics")
    }

    // --- Общий shell ---------------------------------------------------------------------

    @Test
    fun `projects screen is built on the shared shell`() {
        val buildView = projects.substringAfter("private fun buildView").substringBefore("private fun loadMetrics")
        assertTrue(
            "Экран обязан создаваться через SectionScaffold с заголовком «Проекты» и refresh-колбэком",
            buildView.contains("SectionScaffold.create(") &&
                buildView.contains("\"Проекты\"") &&
                buildView.contains("onRefresh = {")
        )
        assertTrue(
            "«Обновить» обязан перезагружать метрики, а проекты приходят в том же ответе",
            buildView.contains("loadMetrics()")
        )
        assertTrue("Контент обязан добавляться в scaffold.content", projects.contains("scaffold.content.addView"))
        assertTrue("Корень экрана — scaffold.root", projects.contains("return scaffold.root"))
    }

    @Test
    fun `projects screen no longer hand-rolls header, insets or spinner`() {
        assertFalse(
            "Своя обработка insets запрещена — её делает shell",
            projects.contains("ViewCompat.setOnApplyWindowInsetsListener")
        )
        assertFalse(
            "Свои кнопки шапки запрещены — «Назад»/«Обновить» даёт shell",
            projects.contains("MarsTheme.circleIconButton") || projects.contains("R.drawable.ic_arrow_back")
        )
        assertFalse(
            "Свой ProgressBar запрещён — спиннер даёт shell",
            projects.contains("ProgressBar(this)")
        )
        assertTrue(
            "Статус-строка и спиннер shell обязаны использоваться экраном",
            projects.contains("scaffold.statusLine") && projects.contains("scaffold.progress")
        )
    }

    @Test
    fun `shell status line is made visible for the always-on metrics status`() {
        // В общем shell статус-строка по умолчанию скрыта (Cron/Spaces прячут её),
        // а экран метрик показывает статус всегда — контракт фиксирует раскрытие.
        val buildView = projects.substringAfter("private fun buildView").substringBefore("private fun loadMetrics")
        assertTrue("buildView обязан раскрывать статус-строку shell", buildView.contains("updated.visibility = View.VISIBLE"))
        assertTrue("Стартовый статус сохранён", buildView.contains("Загрузка метрик…"))
    }

    // --- Офлайн-кэш ----------------------------------------------------------------------

    @Test
    fun `cache-first start is preserved before the network call`() {
        assertTrue("onCreate обязан показывать кэш", onCreate.contains("showCachedMetrics()"))
        assertTrue("onCreate обязан запускать загрузку", onCreate.contains("loadMetrics()"))
        assertTrue(
            "Кэш показывается ДО сети (мгновенный старт)",
            onCreate.indexOf("showCachedMetrics()") < onCreate.indexOf("loadMetrics()")
        )
        assertTrue(
            "Автообновление раз в 25 с сохранено",
            onCreate.contains("delay(25_000)") && onCreate.contains("refreshJob")
        )
    }

    @Test
    fun `network failure never wipes the shown cache`() {
        assertTrue(
            "Сбой решается чистой политикой OfflineCacheUiPolicy",
            onFailure.contains("decisionFor(OfflineFetchState.FAILURE)")
        )
        assertTrue(
            "При годном снимке кэш остаётся на экране с бейджем и баннером",
            onFailure.contains("decision.showCachedContent") &&
                onFailure.contains("decision.badgeText") &&
                onFailure.contains("decision.bannerText")
        )
        assertTrue("Без годного снимка — честный фолбэк", onFailure.contains("renderFallback()"))
        // Ключевое правило волны: экран нигде не затирает prefs-снимок.
        val cacheCalls = Regex("offlineCache\\.(\\w+)").findAll(projects).map { it.groupValues[1] }.toSet()
        assertEquals(
            "Допустимы только чтение/запись снимка; никаких clear/reset",
            setOf("saveProjectsJson", "loadProjectsJson", "getSavedTimestamp"),
            cacheCalls
        )
    }

    @Test
    fun `status line keeps cache badge and warning colors semantics`() {
        val render = projects.substringAfter("private fun render(").substringBefore("private fun renderFallback")
        assertTrue(
            "LIVE-рендер строит статус-строку из ts ОТВЕТА (момент снятия метрик), а не из времени запроса",
            render.contains("ProjectsSummary.statusLine(summary, freshnessOf(parsed.timestamp))")
        )
        assertTrue(
            "Давность «N мин назад» считается от ts ответа через MetricsTimestamp",
            projects.contains("MetricsTimestamp.ageText(ts, System.currentTimeMillis())")
        )
        assertFalse(
            "Время запроса — только фолбэк внутри freshnessOf, когда в ответе нет ts",
            render.contains("statusLine(summary, clock())")
        )
        assertTrue(
            "Offline/сбой подсвечиваются STATUS_WARNING",
            onFailure.contains("MarsTheme.STATUS_WARNING") &&
                projects.substringAfter("private fun renderFallback").substringBefore("private fun addService")
                    .contains("MarsTheme.STATUS_WARNING")
        )
        assertTrue(
            "Кэш-бейдж на старте — TEXT_MUTED",
            projects.substringAfter("private fun showCachedMetrics").substringBefore("private fun renderCachedContent")
                .contains("MarsTheme.TEXT_MUTED")
        )
    }

    // --- P0-4: честные хосты и никаких мёртвых полей ---------------------------------------

    @Test
    fun `host cards are titled from parsed blocks, not a hardcoded mislabel`() {
        assertFalse(
            "Прод-данные запрещено подписывать именем Aeza",
            projects.contains("Хост Aeza Mars")
        )
        assertTrue(
            "Вкладка инфраструктуры рендерит все распарсенные хосты: Aeza из local, прод из prod.host",
            projects.contains("metrics.hosts.forEach { server ->")
        )
        assertTrue(
            "Заголовок карточки — честное имя хоста из парсера",
            projects.contains("text = server.title")
        )
    }

    @Test
    fun `service card has no dead ping branch`() {
        assertFalse(
            "Сервер не отдаёт latency — ветка «Пинг: N ms» мертва и запрещена",
            projects.contains("Пинг:") || projects.contains(".latency")
        )
        assertTrue(
            "Полезные данные карточки (аптайм/рестарты/HTTP-код) берутся из разобранных деталей проекта, а не из выдуманных полей",
            projects.contains("project.details")
        )
    }

    // --- Retry ----------------------------------------------------------------------------

    @Test
    fun `retry entry points are wired to loadMetrics with a re-entry guard`() {
        val buildView = projects.substringAfter("private fun buildView").substringBefore("private fun loadMetrics")
        assertTrue(
            "«Обновить» shell обязан запускать загрузку метрик",
            buildView.contains("onRefresh = {") && buildView.contains("loadMetrics()")
        )
        assertTrue(
            "Параллельные загрузки отсечены guard'ом",
            projects.contains("if (loading || isFinishing) return")
        )
        assertTrue(
            "Секция проектов перерисовывается из того же ответа дашборда (без второго запроса)",
            projects.contains("DashboardProjectsParser.parse(data)")
        )
    }

    // --- Живой список проектов ------------------------------------------------------------

    @Test
    fun `bundled project list is only the final fallback of the live section`() {
        assertTrue(
            "Источник секции выбирает чистая политика",
            projects.contains("ProjectsListPolicy.decide(")
        )
        assertTrue(
            "Проекты приходят из того же дашборда, что и веб-вкладка «Проекты»",
            projects.contains("DashboardProjectsParser.parse(data)")
        )
        assertTrue(
            "Сбой сети рисует пригодный снимок, а не пустую секцию",
            projects.contains("cached = DashboardProjectsParser.parse(data)")
        )
        val fallback = projects.substringAfter("private fun renderFallback").substringBefore("private fun addService")
        assertFalse(
            "Вшитый MarsProjects.all нельзя рисовать мимо политики (он — окончательный фолбэк)",
            fallback.contains("MarsProjects.all.forEach")
        )
        assertTrue(
            "Offline-строка сохранена и считает реально показанные проекты",
            fallback.contains("ProjectsSummary.offlineLine(")
        )
        assertFalse(
            "Реестр агентских каталогов больше не источник секции — он пуст на сервере",
            projects.contains("GET /api/projects через общий репозиторий") ||
                projects.contains("projectsFeedLoader.load(MarsApi.BASE_URL, credential)")
        )
    }

    // --- Поведенческая часть: что именно решает политика для экрана -----------------------

    @Test
    fun `policy decisions consumed by the screen keep their semantics`() {
        val now = 1_000_000L
        val fresh = now - 5 * 60_000L

        val pendingFresh = OfflineCacheUiPolicy.evaluate(
            MobileOfflineSurface.PROJECTS, OfflineFetchState.PENDING, false, fresh, now
        )
        assertTrue(pendingFresh.showCachedContent)
        assertEquals("Кэш (5 мин назад)", pendingFresh.badgeText)
        assertEquals("snapshot_prefetch", pendingFresh.reason)

        val failureFresh = OfflineCacheUiPolicy.evaluate(
            MobileOfflineSurface.PROJECTS, OfflineFetchState.FAILURE, false, fresh, now
        )
        assertTrue(failureFresh.showCachedContent)
        assertNotNull(failureFresh.bannerText)
        assertEquals("snapshot_after_failure", failureFresh.reason)
        // Экран склеивает бейдж и баннер в одну статус-строку — обе части обязаны быть.
        assertEquals(
            "Кэш (5 мин назад)  ·  ${OfflineCacheUiPolicy.FAILURE_BANNER}",
            listOfNotNull(failureFresh.badgeText, failureFresh.bannerText).joinToString("  ·  ")
        )

        val failureExpired = OfflineCacheUiPolicy.evaluate(
            MobileOfflineSurface.PROJECTS, OfflineFetchState.FAILURE, false,
            now - OfflineCacheUiPolicy.PROJECTS_MAX_AGE_MS - 1, now
        )
        assertFalse(failureExpired.showCachedContent)
        assertEquals(OfflineDataStatus.ERROR, failureExpired.status)
    }
}
