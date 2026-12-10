package ru.mars.mobile

import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Вкладка «Обзор» хаба «Проекты» (волна 26).
 *
 * Отвечает на вопрос «что требует внимания прямо сейчас», а не показывает
 * каталог: сводка здоровья, блок «требует внимания» (проекты и серверные
 * алерты) и закреплённые проекты для быстрого перехода. Технические метрики
 * живут на вкладке «Инфраструктура», полный каталог — на «Проекты».
 *
 * Логика — только из [ProjectsHubPolicy]; этот файл исключительно рисует и
 * пробрасывает действия в [ProjectsActivity].
 */
internal fun ProjectsActivity.buildOverviewTab(): View {
    val host = this
    val metrics = hubMetrics()
    val projects = hubProjects()
    val alerts = metrics?.alerts.orEmpty()
    val summary = ProjectsHubPolicy.summary(projects, alerts)
    val attention = ProjectsHubPolicy.attentionItems(projects, alerts)

    val root = LinearLayout(host).apply { orientation = LinearLayout.VERTICAL }

    // 1. Сводка здоровья: крупное число внимания + строка состояния.
    val hero = ProjectsUi.heroCard(host)
    hero.addView(
        LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(
                TextView(host).apply {
                    text = attention.size.toString()
                    textSize = MarsTheme.TEXT_HERO_SP
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(ProjectsUi.toneFor(summary))
                },
            )
            addView(
                TextView(host).apply {
                    text = "требуют внимания"
                    textSize = MarsTheme.TEXT_LABEL_SP
                    setTextColor(MarsTheme.TEXT_MUTED)
                    // Волна 36-A: подпись рядом с крупным числом — одна строка с многоточием.
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = MarsTheme.dp(host, 10)
                },
            )
        },
    )
    hero.addView(
        TextView(host).apply {
            text = summary.statusText()
            textSize = MarsTheme.TEXT_LABEL_SP
            setTextColor(MarsTheme.TEXT_MUTED)
            setPadding(0, MarsTheme.dp(host, 6), 0, 0)
        },
    )
    root.addView(hero, ProjectsUi.blockParams(host, 12))

    // 2. «Требует внимания»: проекты и алерты. Пусто — тихая плашка «штатно».
    val attentionCard = ProjectsUi.card(host)
    attentionCard.addView(
        ProjectsUi.sectionHeader(
            host,
            "Требует внимания",
            if (attention.isEmpty()) "Штатно" else attention.size.toString(),
            if (attention.isEmpty()) MarsTheme.STATUS_ONLINE else MarsTheme.STATUS_WARNING,
        ),
    )
    if (attention.isEmpty()) {
        attentionCard.addView(ProjectsUi.caption(host, "Все проекты и серверы отвечают нормально."))
    } else {
        attention.forEach { item ->
            attentionCard.addView(ProjectsUi.divider(host))
            attentionCard.addView(
                LinearLayout(host).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(0, MarsTheme.dp(host, 8), 0, MarsTheme.dp(host, 8))
                    addView(
                        TextView(host).apply {
                            text = item.title
                            textSize = MarsTheme.TEXT_BODY_SP
                            typeface = Typeface.DEFAULT_BOLD
                            setTextColor(MarsTheme.TEXT_STRONG)
                            // Волна 36-A: заголовок строки — одна строка с многоточием.
                            maxLines = 1
                            ellipsize = android.text.TextUtils.TruncateAt.END
                        },
                    )
                    if (item.detail.isNotBlank()) {
                        addView(ProjectsUi.caption(host, item.detail, maxLines = 2))
                    }
                    val key = item.projectKey
                    if (key != null) {
                        isClickable = true
                        isFocusable = true
                        minimumHeight = MarsTheme.dp(host, 56)
                        contentDescription = "${item.title}. Открыть карточку проекта"
                        setOnClickListener {
                            host.hubProjects().firstOrNull { it.key == key }?.let { host.openProjectDetail(it) }
                        }
                    }
                },
            )
        }
    }
    root.addView(attentionCard, ProjectsUi.blockParams(host))

    // 3. Закреплённые проекты — быстрый вход без раскладки всего каталога.
    val pinnedKeys = hubCatalog().pinned
    val pinned = projects.filter { it.key in pinnedKeys }
    if (pinned.isNotEmpty()) {
        val pinnedCard = ProjectsUi.card(host)
        pinnedCard.addView(ProjectsUi.sectionHeader(host, "Закреплённые"))
        pinned.forEach { project ->
            pinnedCard.addView(ProjectsUi.divider(host))
            pinnedCard.addView(pinnedRow(host, project))
        }
        root.addView(pinnedCard, ProjectsUi.blockParams(host))
    }

    return root
}

/** Строка закреплённого проекта: знак, название, статус, переход в карточку. */
private fun ProjectsActivity.pinnedRow(host: ProjectsActivity, project: DashboardProject): View =
    LinearLayout(host).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = MarsTheme.dp(host, 56)
        isClickable = true
        isFocusable = true
        contentDescription = "${project.title}. ${project.stateLabel}"
        setOnClickListener { host.openProjectDetail(project) }
        addView(ProjectsUi.projectIcon(host, project.title, project))
        val text = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            addView(
                TextView(host).apply {
                    text = project.title
                    textSize = MarsTheme.TEXT_BODY_SP
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(MarsTheme.TEXT_STRONG)
                    // Волна 36-A: название в закреплённой строке — одна строка с многоточием.
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                },
            )
            if (project.details.isNotEmpty()) {
                addView(ProjectsUi.caption(host, project.details.joinToString(" · "), maxLines = 1))
            }
        }
        addView(text, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = MarsTheme.dp(host, 12)
        })
        addView(ProjectsUi.statusBadge(host, project.stateLabel, ProjectsUi.toneFor(project)))
    }
