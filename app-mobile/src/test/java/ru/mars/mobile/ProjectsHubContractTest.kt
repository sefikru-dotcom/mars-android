package ru.mars.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Контракт хаба «Проекты» (волна 26) по реальному production-исходнику.
 *
 * Проверяет ровно то, что нельзя доказать unit-тестом политики: экран собран из
 * ТРЁХ вкладок, вкладки перерисовываются без сети, а общий 3D-фон и шапка не
 * дублируются экраном. Любой возврат к «одной ленте» или к своему фону ломает
 * тест.
 */
class ProjectsHubContractTest {

    private fun source(relative: String): String {
        var dir: File? = File(".").absoluteFile
        while (dir != null) {
            val current: File = dir
            val candidate = File(current, relative)
            if (candidate.isFile) return candidate.readText()
            val nested = File(current, "app-mobile/$relative")
            if (nested.isFile) return nested.readText()
            dir = current.parentFile
        }
        throw AssertionError("Не найден исходник: $relative")
    }

    private val activity by lazy { source("src/main/java/ru/mars/mobile/ProjectsActivity.kt") }
    private val overview by lazy { source("src/main/java/ru/mars/mobile/ProjectsOverviewSection.kt") }
    private val catalog by lazy { source("src/main/java/ru/mars/mobile/ProjectsCatalogSection.kt") }
    private val infra by lazy { source("src/main/java/ru/mars/mobile/ProjectsInfraSection.kt") }
    private val detail by lazy { source("src/main/java/ru/mars/mobile/ProjectsDetailActivity.kt") }
    private val ui by lazy { source("src/main/java/ru/mars/mobile/ProjectsUi.kt") }

    @Test
    fun `hub keeps the shared shell so the 3d background stays unified`() {
        assertTrue(
            "Хаб обязан жить на SectionScaffold — он же оборачивает экран в MarsSpaceBackgroundView",
            activity.contains("SectionScaffold.create(")
        )
        assertFalse(
            "Свой фон в хабе запрещён: 3D-обои принадлежат оболочке, а не экрану",
            activity.contains("MarsSpaceBackgroundView(") || activity.contains("setBackgroundDrawable")
        )
        // Карточки полупрозрачны (SURFACE_CARD), т.е. обои видны сквозь них.
        assertTrue(
            "Карточки — стекло на живом фоне, а не непрозрачная заливка",
            ui.contains("MarsTheme.SURFACE_CARD")
        )
    }

    @Test
    fun `hub renders exactly three tabs`() {
        assertTrue(
            "Полоса вкладок строится из политики, а не из хардкода списка",
            activity.contains("ProjectsHubPolicy.tabs.forEach")
        )
        assertTrue("Вкладка «Обзор» рисуется своей секцией", activity.contains("ProjectsTab.OVERVIEW -> buildOverviewTab()"))
        assertTrue("Вкладка «Проекты» рисуется своей секцией", activity.contains("ProjectsTab.PROJECTS -> buildCatalogTab()"))
        assertTrue("Вкладка «Инфраструктура» рисуется своей секцией", activity.contains("ProjectsTab.INFRA -> buildInfraTab()"))
        assertEquals(
            "Контракт вкладок — Обзор, Проекты, Инфраструктура",
            listOf("Обзор", "Проекты", "Инфраструктура"),
            ProjectsHubPolicy.tabs.map { it.label },
        )
    }

    @Test
    fun `switching tabs never hits the network`() {
        val select = activity.substringAfter("private fun selectTab").substringBefore("private fun renderActiveTab")
        assertFalse("Переключение вкладки не должно грузить данные заново", select.contains("loadMetrics()"))
        assertTrue("Переключение перерисовывает вкладку из текущих данных", select.contains("renderActiveTab()"))
    }

    @Test
    fun `catalog filtering is local to already fetched data`() {
        val applyCatalog = activity.substringAfter("internal fun applyCatalog").substringBefore("internal fun openProjectUrl")
        assertFalse(
            "Фильтр и поиск работают по полученным данным, а не дёргают сервер",
            applyCatalog.contains("loadMetrics()") || applyCatalog.contains("fetch()")
        )
        assertTrue("Фильтр перерисовывает вкладку", applyCatalog.contains("renderActiveTab()"))
        assertTrue("Состояние каталога сохраняется между запусками", applyCatalog.contains("saveCatalogState"))
    }

    @Test
    fun `catalog screen offers search filters actions and pinning`() {
        assertTrue("Поиск проекта на экране", catalog.contains("ProjectsUi.searchField("))
        assertTrue("Полоса фильтров", catalog.contains("ProjectsUi.chipRow("))
        assertTrue("Видимое действие «Сайт»", catalog.contains("\"Сайт\""))
        assertTrue("Видимое действие «Админка»", catalog.contains("\"Админка\""))
        assertTrue("Закрепление проекта", catalog.contains("togglePinned"))
        assertTrue("Переход в карточку проекта", catalog.contains("openProjectDetail("))
    }

    @Test
    fun `detail screen shows only server-provided data`() {
        assertTrue("Карточка собирается из extras", detail.contains("putExtra(\"title\""))
        assertTrue("Детали проекта читаются из extras", detail.contains("getStringArrayList(\"details\")"))
        assertTrue("Открытие сайта", detail.contains("\"Открыть сайт\""))
        assertTrue("Пустые адреса не превращаются в выдуманную кнопку", detail.contains("takeIf { it.isNotBlank() }"))
        assertFalse("Детальный экран не придумывает собственный фон", detail.contains("MarsSpaceBackgroundView("))
    }

    @Test
    fun `overview leads with attention and never fakes a healthy state`() {
        assertTrue("Сводка внимания из политики", overview.contains("ProjectsHubPolicy.attentionItems("))
        assertTrue("Последняя сводка здоровья", overview.contains("ProjectsHubPolicy.summary("))
        assertTrue(
            "Пустой список внимания показывается честной плашкой «штатно», а не пустой секцией",
            overview.contains("Все проекты и серверы отвечают нормально.")
        )
    }

    @Test
    fun `infra tab carries the technical sections`() {
        assertTrue("Хосты", infra.contains("metrics.hosts.forEach"))
        assertTrue("VPN-узел", infra.contains("VPN-узел STV"))
        assertTrue("Туннели связи", infra.contains("Туннели связи"))
        assertTrue("Службы хоста", infra.contains("Службы хоста"))
        assertTrue("Бэкапы", infra.contains("Бэкапы (прод)"))
        assertTrue("Журнал рестартов", infra.contains("Журнал рестартов (прод)"))
    }

    @Test
    fun `touch targets are at least 44dp`() {
        // Порог ПОДНЯТ до 48 dp: 44 dp — ниже рекомендации платформы, и палец
        // по чипам фильтров промахивался. Требование стало строже, не слабее.
        assertEquals(
            "Все интерактивные элементы — 48 dp",
            3,
            Regex("minimumHeight = dp\\(context, MarsTheme\\.TOUCH_TARGET_DP\\)").findAll(ui).count(),
        )
        assertTrue("Порог доступности объявлен в теме", MarsTheme.TOUCH_TARGET_DP >= 48)
        assertTrue("Карточка проекта кликабельна целиком", catalog.contains("card.isClickable = true"))
    }
}
