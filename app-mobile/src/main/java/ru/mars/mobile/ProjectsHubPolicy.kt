package ru.mars.mobile

/**
 * Чистая логика хаба «Проекты» (без Android — JVM-тесты `ProjectsHubPolicyTest`).
 *
 * Хаб — полноценный экран из трёх рабочих вкладок, как веб-дашборд, но
 * спроектированный под телефон: [ProjectsTab.OVERVIEW] отвечает «что требует
 * внимания», [ProjectsTab.PROJECTS] — каталог сервисов и NFC-меток с поиском и
 * фильтром, [ProjectsTab.INFRA] — серверы, VPN, туннели, бэкапы и журнал
 * рестартов. Источник данных — тот же `/dashboard/api/metrics`, что рисует
 * веб-страницу, поэтому состав и статусы совпадают.
 *
 * Всё, что здесь считается, тестируется на JVM: экран только рисует результат.
 */
object ProjectsHubPolicy {

    /** Вкладки хаба в порядке показа. */
    val tabs: List<ProjectsTab> = ProjectsTab.entries

    /** Фильтры каталога в порядке показа. */
    val filters: List<ProjectsFilter> = ProjectsFilter.entries

    /** Кеш-бейдж и офлайн-строка остаются в [ProjectsSummary]; здесь — состав экрана. */

    /**
     * Видимый каталог: фильтр по состоянию → поиск → сортировка.
     *
     * Сортировка стабильна и предсказуема: закреплённые первыми, затем
     * требующие внимания, затем по названию (без учёта регистра). Благодаря
     * полному порядку список не прыгает от перерисовки к перерисовке, а
     * закрепление не теряется при обновлении.
     */
    fun visibleProjects(
        projects: List<DashboardProject>,
        state: ProjectsCatalogState,
    ): List<DashboardProject> {
        val query = state.query.trim()
        return projects
            .asSequence()
            .filter { matchesFilter(it, state.filter) }
            .filter { matchesQuery(it, query) }
            .sortedWith(compareBy(
                { it.key !in state.pinned },
                { it.healthy },
                { it.title.lowercase() },
            ))
            .toList()
    }

    /** Проект проходит выбранный фильтр состояния. */
    fun matchesFilter(project: DashboardProject, filter: ProjectsFilter): Boolean = when (filter) {
        ProjectsFilter.ALL -> true
        ProjectsFilter.ATTENTION -> !project.healthy
        ProjectsFilter.SERVICES -> project.group == ProjectGroup.SERVICE
        ProjectsFilter.NFC -> project.group == ProjectGroup.NFC
    }

    /**
     * Поиск по каталогу: пустой запрос пропускает всё; иначе ищем по названию,
     * описанию, машинному ключу и группе. Регистр не важен; несколько слов —
     * все должны встретиться (запрос «квартал игра» находит карточку, где эти
     * слова в разных полях).
     */
    fun matchesQuery(project: DashboardProject, query: String): Boolean {
        val needle = query.trim()
        if (needle.isEmpty()) return true
        val haystack = listOf(project.title, project.description, project.key, project.group.label)
            .joinToString(" ")
            .lowercase()
        return needle.lowercase().split(' ').filter { it.isNotEmpty() }.all { haystack.contains(it) }
    }

    /**
     * Сводка «Обзора»: сколько проектов работает, сколько требует внимания и
     * сколько алертов сервера. Проблемным считается проект без признаков
     * здоровья (`healthy=false`) — это ровно та же семантика, что у каталога.
     */
    fun summary(projects: List<DashboardProject>, alerts: List<String>): ProjectsHealthSummary {
        val attention = projects.count { !it.healthy }
        return ProjectsHealthSummary(
            healthy = projects.size - attention,
            total = projects.size,
            attention = attention,
            alerts = alerts.size,
        )
    }

    /**
     * Список «требует внимания» для обзора: сначала проекты, затем серверные
     * алерты. Пустой список означает «всё штатно» — экран не рисует пустую
     * секцию и не пугает зелёной плашкой там, где нечего проверять.
     */
    fun attentionItems(
        projects: List<DashboardProject>,
        alerts: List<String>,
    ): List<AttentionItem> {
        val projectItems = projects.filter { !it.healthy }.map { project ->
            AttentionItem(
                kind = AttentionKind.PROJECT,
                title = project.title,
                detail = attentionDetail(project),
                projectKey = project.key,
            )
        }
        val alertItems = alerts.map { alert ->
            AttentionItem(
                kind = AttentionKind.ALERT,
                title = alert,
                detail = "",
                projectKey = null,
            )
        }
        return projectItems + alertItems
    }

    /** Короткая причина: статус службы и код проверки, если сервер их отдал. */
    private fun attentionDetail(project: DashboardProject): String {
        val statePart = when {
            project.state.isBlank() -> ""
            project.healthy -> project.stateLabel
            else -> project.stateLabel
        }
        val details = project.details.firstOrNull { it.startsWith("HTTP ") }
        return listOfNotNull(statePart.ifBlank { null }, details).joinToString(" · ")
    }

    /**
     * Счётчик на вкладке «Проекты»: сколько проектов требует внимания.
     * Ноль — подпись не рисуется (вкладка не кричит пустым бейджем).
     */
    fun projectsTabBadge(projects: List<DashboardProject>): Int = projects.count { !it.healthy }

    /** Есть ли у проекта доступные действия (иначе карточка — только просмотр). */
    fun hasActions(project: DashboardProject): Boolean = project.hasClient || project.hasAdmin

    /**
     * Приводит сохранённый набор закреплённых ключей к актуальному каталогу:
     * мёртвые ключи (проект убран с сервера) вычищаются, чтобы хранилище не
     * росло монотонно. Возвращает null, если менять нечего — экран не пишет
     * prefs без реального изменения.
     */
    fun reconcilePinned(pinned: Set<String>, projects: List<DashboardProject>): Set<String>? {
        val alive = projects.mapTo(mutableSetOf()) { it.key }
        val cleaned = pinned.filter { it in alive }.toSet()
        return if (cleaned == pinned) null else cleaned
    }

    /** Переключает закрепление; результат — новый набор для сохранения. */
    fun togglePinned(pinned: Set<String>, key: String): Set<String> =
        if (key in pinned) pinned - key else pinned + key

    /**
     * Итог резолва каталога для вкладок хаба: источник, бейдж, тон и сами проекты
     * в модели [DashboardProject] (вкладкам нужны группа, ключ и `healthy`).
     *
     * Решение об источнике принимает [ProjectsListPolicy] — единственное место, где
     * живёт лестница «сеть → снимок → вшитый фолбэк»; здесь только приведение к
     * модели экрана. Вшитый фолбэк ([ProjectStatus]) конвертируется без выдумок:
     * адреса, описание и детали как есть, состояние — по подписи статуса.
     */
    fun resolveProjects(
        live: List<DashboardProject>?,
        cached: List<DashboardProject>?,
        savedAtMs: Long?,
        nowMs: Long,
        staticProjects: List<ProjectStatus>,
    ): ProjectsResolution {
        val decision = ProjectsListPolicy.decide(
            projects = live,
            savedAtMs = savedAtMs,
            nowMs = nowMs,
            staticProjects = staticProjects,
            cachedProjects = if (live != null && live.isEmpty()) null else cached,
        )
        val projects = when (decision.source) {
            ProjectsListSource.SERVER -> live.orEmpty()
            ProjectsListSource.CACHE -> cached.orEmpty()
            ProjectsListSource.STATIC -> staticProjects.map(::staticToProject)
        }
        return ProjectsResolution(
            source = decision.source,
            badgeText = decision.badgeText,
            tone = decision.tone,
            projects = projects,
        )
    }

    /** Строка вшитого фолбэка → проект экрана (ключ — название, оно стабильно). */
    fun staticToProject(card: ProjectStatus): DashboardProject = DashboardProject(
        key = "static:${card.name}",
        title = card.name,
        description = card.description,
        clientUrl = card.url,
        adminUrl = card.adminUrl,
        state = "",
        healthy = card.status in ProjectsListPolicy.ACTIVE_STATUSES,
        stateLabel = card.status,
        details = card.details,
        group = ProjectGroup.SERVICE,
    )
}

/** Результат [ProjectsHubPolicy.resolveProjects] для отрисовки вкладок. */
data class ProjectsResolution(
    val source: ProjectsListSource,
    val badgeText: String,
    val tone: ProjectsListTone,
    val projects: List<DashboardProject>,
)

/** Вкладка хаба «Проекты». */
enum class ProjectsTab(val label: String) {
    OVERVIEW("Обзор"),
    PROJECTS("Проекты"),
    INFRA("Инфраструктура"),
}

/** Фильтр каталога проектов. */
enum class ProjectsFilter(val label: String) {
    ALL("Все"),
    ATTENTION("Внимание"),
    SERVICES("Сервисы"),
    NFC("NFC"),
}

/** Состояние каталога: запрос, фильтр и закреплённые проекты (persist в prefs). */
data class ProjectsCatalogState(
    val query: String = "",
    val filter: ProjectsFilter = ProjectsFilter.ALL,
    val pinned: Set<String> = emptySet(),
)

/** Сводка здоровья проектов для «Обзора». */
data class ProjectsHealthSummary(
    val healthy: Int,
    val total: Int,
    val attention: Int,
    val alerts: Int,
) {
    /** Тон сводки: экран переводит его в цвет темы. */
    val tone: Tone
        get() = when {
            attention > 0 || alerts > 0 -> Tone.WARNING
            total == 0 -> Tone.EMPTY
            else -> Tone.OK
        }

    /** Строка сводки: «Работают: 5 из 6 · Внимание: 1». */
    fun statusText(): String = when {
        total == 0 && alerts == 0 -> "Данных о проектах нет"
        else -> {
            val base = "Работают: $healthy из $total"
            when {
                attention == 0 && alerts == 0 -> base
                alerts == 0 -> "$base · Внимание: $attention"
                attention == 0 -> "$base · Алертов: $alerts"
                else -> "$base · Внимание: $attention · Алертов: $alerts"
            }
        }
    }

    enum class Tone { OK, WARNING, EMPTY }
}

/** Вид записи «требует внимания». */
enum class AttentionKind { PROJECT, ALERT }

/**
 * Строка блока «Требует внимания»: проект или серверный алерт.
 * [projectKey] непуст только у проектов — по нему обзор открывает карточку.
 */
data class AttentionItem(
    val kind: AttentionKind,
    val title: String,
    val detail: String,
    val projectKey: String?,
)
