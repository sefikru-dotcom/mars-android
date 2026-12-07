package ru.mars.mobile

/** Откуда взялся список проектов на экране. */
enum class ProjectsListSource {
    /** Свежий ответ `/dashboard/api/metrics` (в том числе валидный пустой список). */
    SERVER,

    /** Последний успешный снимок из офлайн-кэша. */
    CACHE,

    /** Окончательный фолбэк — список, вшитый в приложение ([MarsProjects.all]). */
    STATIC,
}

/**
 * Тон бейджа секции: экран переводит его в цвет темы
 * ([MarsTheme.STATUS_ONLINE]/[MarsTheme.TEXT_MUTED]/[MarsTheme.STATUS_WARNING]),
 * сама политика от Android не зависит.
 */
enum class ProjectsListTone { OK, NEUTRAL, WARNING }

/**
 * Готовое к рендеру решение [ProjectsListPolicy.decide]: источник, карточки
 * проектов, текст бейджа секции, тон бейджа и стабильный машиночитаемый
 * [reason] для тестов.
 */
data class ProjectsListDecision(
    val source: ProjectsListSource,
    val cards: List<ProjectStatus>,
    val badgeText: String,
    val tone: ProjectsListTone,
    val reason: String,
)

/**
 * Чистая политика выбора источника для секции «Проекты» экрана [ProjectsActivity]
 * (без Android и I/O — JVM-тесты: `ProjectsListPolicyTest`).
 *
 * Источник данных — ТОТ ЖЕ дашборд, что рисует вкладку «Проекты» в веб-версии:
 * `prod.services[]` и `nfc[]` из `/dashboard/api/metrics`. Поэтому список
 * приложения совпадает с веб-версией по составу, именам и статусам.
 * `/api/projects` (реестр рабочих каталогов агента) для этой секции не
 * используется: на сервере он пуст, и приложение показывало пустой список там,
 * где в вебе пять живых проектов.
 *
 * Правила (продуктовый контракт экрана):
 * - живой ответ сервера — [ProjectsListSource.SERVER], даже если список пуст:
 *   пустой ответ — это факт «проектов нет», а не повод показать вшитый список;
 * - сбой сети при пригодном снимке — [ProjectsListSource.CACHE] с бейджем
 *   возраста ([OfflineCacheUiPolicy.cacheBadgeText]);
 * - показывать нечего — [ProjectsListSource.STATIC]: вшитый список остаётся
 *   ОКОНЧАТЕЛЬНЫМ фолбэком и помечается предупреждающим бейджем, чтобы
 *   устаревшие данные не выглядели живыми.
 */
object ProjectsListPolicy {

    /** Бейдж секции при живом ответе сервера. */
    const val BADGE_LIVE = "Сервер"

    /** Бейдж секции при валидном пустом ответе сервера. */
    const val BADGE_EMPTY = "Пусто"

    /** Бейдж секции на окончательном фолбэке. */
    const val BADGE_STATIC = "Из приложения"

    /** Подпись статуса работающего проекта (совпадает с [DashboardProjectsParser]). */
    const val ACTIVE_BADGE = "Работает"

    /** Бейджи, означающие активный проект. */
    val ACTIVE_STATUSES = setOf(ACTIVE_BADGE, "Активен", "OK")

    /**
     * Решение по фактическому источнику.
     *
     * @param projects разобранные проекты свежего ответа; `null` — ответа нет
     *   (сбой сети/битое тело), и политике решать «кэш или фолбэк».
     * @param savedAtMs момент сохранения снимка для подписи возраста.
     */
    fun decide(
        projects: List<DashboardProject>?,
        savedAtMs: Long?,
        nowMs: Long,
        staticProjects: List<ProjectStatus>,
        cachedProjects: List<DashboardProject>? = null,
    ): ProjectsListDecision {
        if (projects != null) {
            val cards = projects.map(::toCard)
            return ProjectsListDecision(
                source = ProjectsListSource.SERVER,
                cards = cards,
                badgeText = if (cards.isEmpty()) BADGE_EMPTY else BADGE_LIVE,
                tone = if (cards.isEmpty()) ProjectsListTone.NEUTRAL else ProjectsListTone.OK,
                reason = if (cards.isEmpty()) "live_empty" else "live_data",
            )
        }
        if (cachedProjects != null && savedAtMs != null) {
            return ProjectsListDecision(
                source = ProjectsListSource.CACHE,
                cards = cachedProjects.map(::toCard),
                badgeText = OfflineCacheUiPolicy.cacheBadgeText(savedAtMs, nowMs),
                tone = ProjectsListTone.NEUTRAL,
                reason = "cached_snapshot",
            )
        }
        return ProjectsListDecision(
            source = ProjectsListSource.STATIC,
            cards = staticProjects,
            badgeText = BADGE_STATIC,
            tone = ProjectsListTone.WARNING,
            reason = "static_fallback",
        )
    }

    /**
     * Проект дашборда -> строка экрана.
     *
     * Бейдж — готовая подпись состояния проекта ([DashboardProject.stateLabel]);
     * детали строки — то, что человек читает в веб-версии (аптайм, рестарты,
     * счётчики NFC); адреса переносятся как есть.
     */
    fun toCard(entry: DashboardProject): ProjectStatus = ProjectStatus(
        name = entry.title,
        url = entry.clientUrl,
        description = entry.description,
        status = entry.stateLabel,
        adminUrl = entry.adminUrl,
        details = entry.details,
    )
}
