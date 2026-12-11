package ru.mars.mobile

import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity

/**
 * Полноэкранная карточка проекта (волна 26).
 *
 * Открывается тапом по карточке каталога или строке обзора: полный обзор
 * проекта вместо короткой шторки — знак и название, статус, все данные, которые
 * реально отдал сервер (порт, аптайм, рестарты, HTTP-проверка, счётчики), и
 * действия «Открыть сайт» / «Открыть админку». Выдуманных полей нет: строки
 * строятся только из непустых значений [DashboardProject].
 *
 * Экран наследует [MarsSpaceBackgroundView] через [SectionScaffold], поэтому
 * 3D-обои едины со всем приложением.
 */
class ProjectsDetailActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val project = readProject(intent)
        setContentView(buildView(project))
    }

    private fun buildView(project: DashboardProject?): View {
        val scaffold = SectionScaffold.create(
            this,
            project?.title?.takeIf { it.isNotBlank() } ?: "Проект",
            onRefresh = { /* данные карточки статичны: обновление на экране хаба */ },
            bottomBar = { root -> NavBarNavigation.attach(this, root, AppDestination.PROJECTS) },
        )
        scaffold.statusLine.visibility = View.GONE

        if (project == null) {
            scaffold.content.addView(
                ProjectsUi.card(this).apply {
                    addView(ProjectsUi.caption(this@ProjectsDetailActivity, "Данные проекта не переданы."))
                },
                ProjectsUi.blockParams(this),
            )
            return scaffold.root
        }

        val scroll = ScrollView(this).apply { isFillViewport = true }
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        // Шапка: знак, название, группа и статус.
        val hero = ProjectsUi.heroCard(this)
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(ProjectsUi.projectIcon(this@ProjectsDetailActivity, project.title, project, sizeDp = 52))
        val titles = LinearLayout(this@ProjectsDetailActivity).apply {
            orientation = LinearLayout.VERTICAL
            addView(
                TextView(this@ProjectsDetailActivity).apply {
                    text = project.title
                    textSize = MarsTheme.TEXT_TITLE_SP
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(MarsTheme.TEXT_STRONG)
                },
            )
            addView(ProjectsUi.caption(this@ProjectsDetailActivity, project.group.label, maxLines = 1))
        }
        head.addView(titles, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = MarsTheme.dp(this@ProjectsDetailActivity, 14)
        })
        head.addView(ProjectsUi.statusBadge(this@ProjectsDetailActivity, project.stateLabel, ProjectsUi.toneFor(project)))
        hero.addView(head)
        if (project.description.isNotBlank()) {
            hero.addView(
                TextView(this).apply {
                    text = project.description
                    textSize = MarsTheme.TEXT_LABEL_SP
                    setTextColor(MarsTheme.TEXT_MUTED)
                    setPadding(0, MarsTheme.dp(this@ProjectsDetailActivity, 10), 0, 0)
                },
            )
        }
        content.addView(hero, ProjectsUi.blockParams(this, 12))

        // Технические данные — только реально отданные сервером.
        if (project.details.isNotEmpty()) {
            val card = ProjectsUi.card(this)
            card.addView(ProjectsUi.sectionHeader(this, "Проверки"))
            project.details.forEach { detail ->
                card.addView(ProjectsUi.caption(this, detail, maxLines = 2))
            }
            if (project.state.isNotBlank()) {
                card.addView(ProjectsUi.divider(this))
                card.addView(ProjectsUi.metricRow(this, "Состояние службы", project.state))
            }
            content.addView(card, ProjectsUi.blockParams(this))
        }

        // Адреса: показываем реальные, без выдуманных ссылок.
        val addresses = listOfNotNull(
            project.clientUrl.takeIf { it.isNotBlank() }?.let { "Сайт" to it },
            project.adminUrl.takeIf { it.isNotBlank() }?.let { "Админка" to it },
        )
        if (addresses.isNotEmpty()) {
            val card = ProjectsUi.card(this)
            card.addView(ProjectsUi.sectionHeader(this, "Адреса"))
            addresses.forEach { (label, url) ->
                card.addView(ProjectsUi.metricRow(this, label, url))
            }
            content.addView(card, ProjectsUi.blockParams(this))
        }

        // Действия: главное — открыть сайт, вторичное — админка.
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        if (project.hasClient) {
            actions.addView(
                ProjectsUi.actionButton(this@ProjectsDetailActivity, "Открыть сайт", primary = true) {
                    open(url = project.clientUrl)
                },
                LinearLayout.LayoutParams(0, MarsTheme.dp(this@ProjectsDetailActivity, 48), 1f),
            )
        }
        if (project.hasAdmin) {
            actions.addView(
                ProjectsUi.actionButton(this@ProjectsDetailActivity, "Админка", primary = false) {
                    open(url = project.adminUrl)
                },
                LinearLayout.LayoutParams(0, MarsTheme.dp(this@ProjectsDetailActivity, 48), 1f).apply {
                    marginStart = MarsTheme.dp(this@ProjectsDetailActivity, 8)
                },
            )
        }
        if (actions.childCount > 0) {
            content.addView(actions, ProjectsUi.blockParams(this, 12))
        }

        scroll.addView(content, ViewGroup.LayoutParams(-1, -2))
        scaffold.content.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        return scaffold.root
    }

    /** Открывает адрес во внешнем браузере; битый URL не роняет экран. */
    private fun open(url: String) {
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))) }
            .onFailure {
                android.widget.Toast.makeText(this, "Не удалось открыть $url", android.widget.Toast.LENGTH_SHORT).show()
            }
    }

    companion object {
        /** Собирает Intent карточки из модели проекта (плоские extras). */
        fun intent(context: Context, project: DashboardProject): Intent =
            Intent(context, ProjectsDetailActivity::class.java).apply {
                putExtra("key", project.key)
                putExtra("title", project.title)
                putExtra("description", project.description)
                putExtra("clientUrl", project.clientUrl)
                putExtra("adminUrl", project.adminUrl)
                putExtra("state", project.state)
                putExtra("healthy", project.healthy)
                putExtra("stateLabel", project.stateLabel)
                putStringArrayListExtra("details", ArrayList(project.details))
                putExtra("group", project.group.name)
            }
    }
}

/**
 * Чтение проекта из Intent.
 *
 * [DashboardProject] — data class без Parcelable: чтобы не расширять модель
 * Android-зависимостью, карточка передаётся плоским набором extras.
 */
private fun readProject(intent: Intent): DashboardProject? {
    val bundle = intent.extras ?: return null
    val title = bundle.getString("title") ?: return null
    return DashboardProject(
        key = bundle.getString("key").orEmpty(),
        title = title,
        description = bundle.getString("description").orEmpty(),
        clientUrl = bundle.getString("clientUrl").orEmpty(),
        adminUrl = bundle.getString("adminUrl").orEmpty(),
        state = bundle.getString("state").orEmpty(),
        healthy = bundle.getBoolean("healthy", false),
        stateLabel = bundle.getString("stateLabel").orEmpty(),
        details = bundle.getStringArrayList("details").orEmpty(),
        group = runCatching { ProjectGroup.valueOf(bundle.getString("group") ?: "") }
            .getOrDefault(ProjectGroup.SERVICE),
    )
}
