package ru.mars.mobile

import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Вкладка «Инфраструктура» хаба: железо и связь (волна 26).
 *
 * Здесь живут технические данные дашборда, которые раньше удлиняли общий экран
 * проектов: хосты (Марс/прод, VPN-узел), компоненты VPN, туннели связи, службы
 * хоста, алерты, бэкапы и журнал рестартов. Пустые секции не рисуются — экран
 * не показывает заголовок без содержимого.
 *
 * Разметка — примитивы [ProjectsUi], текст — чистые форматтеры [ProjectsSummary].
 */
internal fun ProjectsActivity.buildInfraTab(): View {
    val host = this
    val metrics = hubMetrics()
    val root = LinearLayout(host).apply { orientation = LinearLayout.VERTICAL }

    if (metrics == null) {
        root.addView(
            ProjectsUi.card(host).apply {
                addView(ProjectsUi.sectionHeader(host, "Инфраструктура"))
                addView(ProjectsUi.caption(host, "Метрики ещё не загружены. Нажмите «Обновить» в шапке."))
            },
            ProjectsUi.blockParams(host),
        )
        return root
    }

    // 1. Хосты: Aeza/прод и VPN-узел — каждый под своим именем.
    metrics.hosts.forEach { server ->
        val card = ProjectsUi.card(host)
        val head = LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(
            TextView(host).apply {
                text = server.title
                textSize = MarsTheme.TEXT_BODY_SP
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(MarsTheme.TEXT_STRONG)
                // Волна 36-A: имя хоста — одна строка с многоточием.
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        head.addView(ProjectsUi.statusBadge(host, "Онлайн", MarsTheme.STATUS_ONLINE))
        card.addView(head)
        addHostMetrics(host, card, server)
        root.addView(card, ProjectsUi.blockParams(host))
    }

    // 2. VPN-узел STV: компоненты и вердикт «в сети».
    metrics.vpn?.let { vpn ->
        if (vpn.states.isNotEmpty()) {
            val online = ProjectsSummary.vpnOnline(vpn.states)
            val card = ProjectsUi.card(host)
            card.addView(
                ProjectsUi.sectionHeader(
                    host,
                    "VPN-узел STV",
                    if (online) "В сети" else "Сбой",
                    if (online) MarsTheme.STATUS_ONLINE else MarsTheme.STATUS_ERROR,
                ),
            )
            vpn.states.forEach { state ->
                card.addView(ProjectsUi.metricRow(host, state.key, state.state, stateColor(state)))
            }
            root.addView(card, ProjectsUi.blockParams(host))
        }
    }

    // 3. Туннели связи.
    if (metrics.tunnels.isNotEmpty()) {
        val online = metrics.tunnels.count { it.online }
        val card = ProjectsUi.card(host)
        card.addView(
            ProjectsUi.sectionHeader(
                host,
                "Туннели связи",
                "$online из ${metrics.tunnels.size}",
                if (online == metrics.tunnels.size) MarsTheme.STATUS_ONLINE else MarsTheme.STATUS_WARNING,
            ),
        )
        metrics.tunnels.forEach { tunnel ->
            card.addView(ProjectsUi.divider(host))
            val line = LinearLayout(host).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            line.addView(
                TextView(host).apply {
                    text = tunnel.name
                    textSize = MarsTheme.TEXT_BODY_SP
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(MarsTheme.TEXT_STRONG)
                    // Волна 36-A: имя туннеля — одна строка с многоточием.
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            line.addView(
                ProjectsUi.statusBadge(
                    host,
                    if (tunnel.online) "Подключен" else "Ожидание",
                    if (tunnel.online) MarsTheme.STATUS_ONLINE else MarsTheme.STATUS_WARNING,
                ),
            )
            card.addView(line)
            val details = ProjectsSummary.tunnelDetails(tunnel)
            if (details.isNotBlank()) card.addView(ProjectsUi.caption(host, details, maxLines = 1))
        }
        root.addView(card, ProjectsUi.blockParams(host))
    }

    // 4. Службы хоста и прайс-радар.
    val radarLine = ProjectsSummary.radarLine(metrics.radarProducts).orEmpty()
    if (metrics.hostServices.isNotEmpty() || radarLine.isNotBlank()) {
        val card = ProjectsUi.card(host)
        val allActive = metrics.hostServices.isNotEmpty() && metrics.hostServices.all { it.active }
        card.addView(
            ProjectsUi.sectionHeader(
                host,
                "Службы хоста",
                when {
                    metrics.hostServices.isEmpty() -> null
                    allActive -> "Онлайн"
                    else -> "${metrics.hostServices.count { it.active }} из ${metrics.hostServices.size}"
                },
                if (allActive) MarsTheme.STATUS_ONLINE else MarsTheme.STATUS_WARNING,
            ),
        )
        metrics.hostServices.forEach { state ->
            card.addView(ProjectsUi.metricRow(host, state.key, state.state, stateColor(state)))
        }
        if (radarLine.isNotBlank()) card.addView(ProjectsUi.caption(host, radarLine, maxLines = 1))
        root.addView(card, ProjectsUi.blockParams(host))
    }

    // 5. Алерты: только при наличии.
    if (metrics.alerts.isNotEmpty()) {
        val card = ProjectsUi.card(host)
        card.addView(
            ProjectsUi.sectionHeader(host, "Алерты", metrics.alerts.size.toString(), MarsTheme.STATUS_WARNING),
        )
        metrics.alerts.forEach { alert ->
            card.addView(
                TextView(host).apply {
                    text = alert
                    textSize = MarsTheme.TEXT_LABEL_SP
                    setTextColor(MarsTheme.STATUS_WARNING)
                    setPadding(0, MarsTheme.dp(host, 6), 0, 0)
                },
            )
        }
        root.addView(card, ProjectsUi.blockParams(host))
    }

    // 6. Бэкапы прод-сервера.
    val backupBody = ProjectsSummary.backupLines(metrics.backups)
    if (backupBody.isNotBlank()) {
        val card = ProjectsUi.card(host)
        card.addView(ProjectsUi.sectionHeader(host, "Бэкапы (прод)"))
        card.addView(ProjectsUi.caption(host, backupBody, maxLines = 8))
        root.addView(card, ProjectsUi.blockParams(host))
    }

    // 7. Журнал рестартов.
    val restartBody = ProjectsSummary.restartLines(metrics.restartLog)
    if (restartBody.isNotBlank()) {
        val card = ProjectsUi.card(host)
        card.addView(ProjectsUi.sectionHeader(host, "Журнал рестартов (прод)"))
        card.addView(ProjectsUi.caption(host, restartBody, maxLines = 10))
        root.addView(card, ProjectsUi.blockParams(host))
    }

    if (root.childCount == 0) {
        root.addView(
            ProjectsUi.card(host).apply {
                addView(ProjectsUi.caption(host, "Сервер не отдал данных об инфраструктуре."))
            },
            ProjectsUi.blockParams(host),
        )
    }
    return root
}

/** Метрики хоста приборной панелью: подпись слева, значение справа. */
private fun ProjectsActivity.addHostMetrics(host: ProjectsActivity, card: LinearLayout, server: ParsedHost) {
    val missing = ProjectsMetricsParser.MISSING
    val rows = listOfNotNull(
        server.ram.takeIf { it.isNotBlank() && it != missing }?.let { "RAM" to it },
        server.cpu.takeIf { it.isNotBlank() && it != missing }?.let { "Нагрузка" to it },
        server.disk.takeIf { it.isNotBlank() && it != missing }?.let { "Диск" to it },
        server.uptime.takeIf { it.isNotBlank() && it != missing }?.let { "Аптайм" to it },
    )
    if (rows.isEmpty()) return
    card.addView(ProjectsUi.divider(host))
    rows.forEach { (label, value) -> card.addView(ProjectsUi.metricRow(host, label, value)) }
}

/** Цвет состояния компонента службы. */
private fun ProjectsActivity.stateColor(state: ParsedStateEntry): Int =
    if (state.active) MarsTheme.STATUS_ONLINE else MarsTheme.STATUS_ERROR
