package ru.mars.mobile

import org.json.JSONArray
import org.json.JSONObject

/**
 * Проект, который видит человек в левом баре веб-версии Марса.
 *
 * Источник — тот же дашборд, что и веб-вкладка «Проекты» (`/dashboard/api/metrics`):
 * так список в приложении совпадает с веб-версией по составу, именам и статусам.
 * `/api/projects` для этого не годится — это реестр агентских рабочих каталогов,
 * а не список проектов владельца (на сервере он сейчас пуст).
 *
 * @param key машинный ключ (`nfc.key`, `prod.services[].name`) — стабильный id строки.
 * @param title человеческое имя проекта.
 * @param description назначение («Браузерная гео-игра на Leaflet/Node.js»).
 * @param clientUrl адрес для гостя; "" — сервер не отдал.
 * @param adminUrl адрес админки; "" — админки нет.
 * @param state состояние службы (`active`, `inactive`, …); "" — не отдано.
 * @param healthy проект работает: служба активна и страницы отвечают.
 * @param stateLabel готовая подпись статуса для строки.
 * @param details детали (порт, аптайм, рестарты, счётчики) — то, что читают в вебе.
 * @param group группа проекта: «Сервис» (прод) или «NFC-метка».
 */
data class DashboardProject(
    val key: String,
    val title: String,
    val description: String,
    val clientUrl: String,
    val adminUrl: String,
    val state: String,
    val healthy: Boolean,
    val stateLabel: String,
    val details: List<String>,
    val group: ProjectGroup,
) {
    /** Есть что открыть у гостя. */
    val hasClient: Boolean get() = clientUrl.isNotBlank()

    /** Есть что открыть в админке. */
    val hasAdmin: Boolean get() = adminUrl.isNotBlank()
}

/** Группа проекта — совпадает с секциями веб-дашборда. */
enum class ProjectGroup(val label: String) {
    SERVICE("Сервисы"),
    NFC("NFC-метки"),
}

/**
 * Чистый разбор проектов из ответа `/dashboard/api/metrics` (без Android —
 * JVM-тесты `DashboardProjectsParserTest`).
 *
 * Схема ответа (сверено с живым ответом 02.12.2026):
 * - `prod.services[]` — `{name, title, desc, url, state, sub, uptime, restarts, http}`;
 * - `nfc[]` — `{key, title, desc, client_url, admin_url, unit, port, counters, state,
 *   client_http, admin_http, ok}`.
 *
 * Правила:
 * - битые/отсутствующие секции дают пустой список, а не вымышленные строки;
 * - `healthy` — по фактическим признакам: служба `active` (для NFC ещё `ok`),
 *   HTTP-код проверки начинается с 2/3 (пустой код не считается сбоем);
 * - адреса берутся как есть; выдумывать ссылку из пути нельзя.
 */
object DashboardProjectsParser {

    /** Состояния службы, означающие «работает». */
    private val ACTIVE_STATES = setOf("active", "ok", "online", "running")

    fun parse(data: JSONObject): List<DashboardProject> {
        val services = parseServices(data.optJSONObject("prod")?.optJSONArray("services"))
        val nfc = parseNfc(data.optJSONArray("nfc"))
        return services + nfc
    }

    private fun parseServices(array: JSONArray?): List<DashboardProject> {
        if (array == null) return emptyList()
        return (0 until array.length()).mapNotNull { i ->
            val item = array.optJSONObject(i) ?: return@mapNotNull null
            // Тело проекта без человеческого имени не рисуем: `name` — машинный ключ
            // (`kvartal`), показывать его вместо названия значит выдумывать подпись.
            val title = text(item, "title") ?: return@mapNotNull null
            val state = text(item, "state").orEmpty()
            val http = text(item, "http").orEmpty()
            val details = buildList {
                text(item, "desc")?.let { add(it) }
                text(item, "uptime")?.let { add("аптайм: $it") }
                text(item, "restarts")?.let { if (it != "0") add("рестартов: $it") }
                if (http.isNotBlank()) add("HTTP $http")
            }
            DashboardProject(
                key = text(item, "name") ?: title,
                title = title,
                description = text(item, "desc").orEmpty(),
                clientUrl = text(item, "url").orEmpty(),
                adminUrl = "",
                state = state,
                healthy = isActive(state) && httpLooksHealthy(http),
                stateLabel = stateLabel(state),
                details = details,
                group = ProjectGroup.SERVICE,
            )
        }
    }

    private fun parseNfc(array: JSONArray?): List<DashboardProject> {
        if (array == null) return emptyList()
        return (0 until array.length()).mapNotNull { i ->
            val item = array.optJSONObject(i) ?: return@mapNotNull null
            val title = text(item, "title") ?: text(item, "key") ?: return@mapNotNull null
            val state = text(item, "state").orEmpty()
            val ok = item.optBoolean("ok", false)
            val clientHttp = text(item, "client_http").orEmpty()
            val adminHttp = text(item, "admin_http").orEmpty()
            val details = buildList {
                text(item, "desc")?.let { add(it) }
                counters(item.optJSONArray("counters")).takeIf { it.isNotEmpty() }
                    ?.let { add(it.joinToString(" · ")) }
                text(item, "unit")?.let { add(it) }
                if (clientHttp.isNotBlank()) add("HTTP $clientHttp")
            }
            DashboardProject(
                key = text(item, "key") ?: title,
                title = title,
                description = text(item, "desc").orEmpty(),
                clientUrl = text(item, "client_url").orEmpty(),
                adminUrl = text(item, "admin_url").orEmpty(),
                state = state,
                healthy = ok && isActive(state) &&
                    httpLooksHealthy(clientHttp) && httpLooksHealthy(adminHttp),
                stateLabel = stateLabel(state),
                details = details,
                group = ProjectGroup.NFC,
            )
        }
    }

    /** «Пожеланий: 1», «Новостей: 2» — пары `[название, число]` из `counters`. */
    private fun counters(array: JSONArray?): List<String> {
        if (array == null) return emptyList()
        return (0 until array.length()).mapNotNull { i ->
            val pair = array.optJSONArray(i) ?: return@mapNotNull null
            val label = when (val raw = pair.opt(0)) {
                null, JSONObject.NULL -> null
                is String -> raw.trim().ifEmpty { null }
                else -> raw.toString()
            } ?: return@mapNotNull null
            val value = when (val raw = pair.opt(1)) {
                null, JSONObject.NULL -> null
                is Number -> raw.toInt().toString()
                else -> raw.toString().trim().ifEmpty { null }
            }
            if (value == null) label else "$label: $value"
        }
    }

    /** Код проверки: пустой — «не проверяли», это не сбой. */
    private fun httpLooksHealthy(code: String): Boolean {
        if (code.isBlank()) return true
        val first = code.trim().firstOrNull() ?: return true
        return first == '2' || first == '3'
    }

    private fun isActive(state: String): Boolean = state.trim().lowercase() in ACTIVE_STATES

    private fun stateLabel(state: String): String = when {
        state.isBlank() -> "Нет данных"
        isActive(state) -> "Работает"
        else -> "Остановлен"
    }

    /** Строковое поле: пустое/NULL → null (в UI не выводим пустоту как значение). */
    private fun text(json: JSONObject, key: String): String? =
        when (val value = json.opt(key)) {
            null, JSONObject.NULL -> null
            is String -> value.trim().ifEmpty { null }
            is Number, is Boolean -> value.toString()
            else -> null
        }
}
