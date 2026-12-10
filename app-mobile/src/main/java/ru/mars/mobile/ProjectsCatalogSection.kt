package ru.mars.mobile

import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Вкладка «Проекты» хаба: каталог сервисов и NFC-меток (волна 26).
 *
 * Рабочий экран, а не лента: поле поиска, фильтры по состоянию и группе,
 * карточка проекта с видимыми действиями «Сайт» / «Админка» и переходом в
 * подробности. Порядок и фильтрацию считает [ProjectsHubPolicy]; здесь только
 * разметка и проброс действий.
 */
internal fun ProjectsActivity.buildCatalogTab(): View {
    val host = this
    val state = hubCatalog()
    val projects = hubProjects()
    val visible = ProjectsHubPolicy.visibleProjects(projects, state)

    val root = LinearLayout(host).apply { orientation = LinearLayout.VERTICAL }

    // Поиск: без автофокуса — клавиатура не закрывает список.
    root.addView(
        ProjectsUi.searchField(
            host,
            hint = "Поиск проекта",
            initial = state.query,
            onChanged = { query -> host.applyCatalog(host.hubCatalog().copy(query = query)) },
        ),
        ProjectsUi.blockParams(host, 10),
    )

    // Фильтры: полоса чипов с локальной прокруткой.
    val chips = ProjectsHubPolicy.filters.map { filter ->
        ProjectsUi.chip(host, filter.label, filter == state.filter) {
            host.applyCatalog(host.hubCatalog().copy(filter = filter))
        }
    }
    root.addView(ProjectsUi.chipRow(host, chips), ProjectsUi.blockParams(host, 4))

    // Счётчик результата: видно, что фильтр реально что-то отсекает.
    root.addView(
        TextView(host).apply {
            text = if (visible.size == projects.size) {
                "Проектов: ${projects.size}"
            } else {
                "Показано: ${visible.size} из ${projects.size}"
            }
            textSize = MarsTheme.TEXT_LABEL_SP
            setTextColor(MarsTheme.TEXT_MUTED)
            // Волна 36-A: плашка «Проектов: N» — две строки с многоточием,
            // а не падение на вторую строку «отдельным утверждением».
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, MarsTheme.dp(host, 10), 0, MarsTheme.dp(host, 8))
        },
    )

    if (visible.isEmpty()) {
        root.addView(
            ProjectsUi.card(host).apply {
                addView(ProjectsUi.caption(host, "Ничего не найдено. Измените запрос или фильтр."))
            },
            ProjectsUi.blockParams(host),
        )
        return root
    }

    visible.forEach { project ->
        root.addView(projectCard(host, project), ProjectsUi.blockParams(host))
    }
    return root
}

/**
 * Карточка проекта: знак и название, статус, полезная строка, действия.
 * Тап по карточке — подробности; кнопки — сайт и админка.
 */
private fun ProjectsActivity.projectCard(host: ProjectsActivity, project: DashboardProject): View {
    val pinned = project.key in host.hubCatalog().pinned
    val card = ProjectsUi.card(host)
    card.isClickable = true
    card.isFocusable = true
    card.contentDescription = "${project.title}. ${project.stateLabel}. Открыть подробности"
    card.setOnClickListener { host.openProjectDetail(project) }

    val head = LinearLayout(host).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    head.addView(ProjectsUi.projectIcon(host, project.title, project))
    val titles = LinearLayout(host).apply {
        orientation = LinearLayout.VERTICAL
        addView(
            TextView(host).apply {
                text = project.title
                textSize = MarsTheme.TEXT_BODY_SP
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(MarsTheme.TEXT_STRONG)
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            },
        )
        if (project.description.isNotBlank()) {
            addView(ProjectsUi.caption(host, project.description, maxLines = 1))
        }
    }
    head.addView(titles, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
        marginStart = MarsTheme.dp(host, 12)
    })
    head.addView(ProjectsUi.statusBadge(host, project.stateLabel, ProjectsUi.toneFor(project)))
    head.addView(
        ProjectsUi.overflowButton(host, if (pinned) "Открепить" else "Закрепить") {
            val state = host.hubCatalog()
            host.applyCatalog(state.copy(pinned = ProjectsHubPolicy.togglePinned(state.pinned, project.key)))
        },
        LinearLayout.LayoutParams(MarsTheme.dp(host, 44), MarsTheme.dp(host, 44)).apply {
            marginStart = MarsTheme.dp(host, 6)
        },
    )
    card.addView(head)

    // Полезная строка: только реальные данные сервера (HTTP, аптайм, счётчики NFC).
    val useful = project.details.filter { it.isNotBlank() }.take(2)
    if (useful.isNotEmpty()) {
        card.addView(ProjectsUi.caption(host, useful.joinToString(" · "), maxLines = 2))
    }

    if (ProjectsHubPolicy.hasActions(project)) {
        val actions = LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, MarsTheme.dp(host, 10), 0, 0)
        }
        if (project.hasClient) {
            actions.addView(
                ProjectsUi.actionButton(host, "Сайт", primary = true) {
                    host.openProjectUrl(project.clientUrl)
                },
                LinearLayout.LayoutParams(0, MarsTheme.dp(host, 44), 1f),
            )
        }
        if (project.hasAdmin) {
            actions.addView(
                ProjectsUi.actionButton(host, "Админка", primary = false) {
                    host.openProjectUrl(project.adminUrl)
                },
                LinearLayout.LayoutParams(0, MarsTheme.dp(host, 44), 1f).apply {
                    marginStart = MarsTheme.dp(host, 8)
                },
            )
        }
        card.addView(actions)
    }
    return card
}
