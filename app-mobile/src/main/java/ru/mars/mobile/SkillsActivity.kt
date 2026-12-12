package ru.mars.mobile

import android.app.Dialog
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.mars.network.api.MarsApi
import ru.mars.network.credential.AndroidKeyStoreCredentialStore
import ru.mars.network.model.ConsumedDeviceCredential
import ru.mars.network.model.SkillItem
import ru.mars.network.repository.SkillCatalogOutcome
import ru.mars.network.repository.SkillMutationResult
import ru.mars.network.repository.SkillsRepository

/**
 * Экран «Скиллы Марса»: каталог `GET /api/skills` с поиском и фильтром по категориям,
 * содержимое скилла — `GET /api/skills/content?name=...` в модалке [MarsDialog].
 * Фильтрация/сортировка/чипсы — чистый [SkillsFilterPolicy], сеть — [SkillsRepository].
 */
class SkillsActivity : ComponentActivity() {
    private lateinit var store: AndroidKeyStoreCredentialStore
    private val repository = SkillsRepository()

    private companion object {
        /**
         * Сбой загрузки каталога. Отдельно от пустого каталога: «Повторить»
         * помогает только здесь, а пустой каталог — это состояние сервера.
         */
        const val CATALOG_UNAVAILABLE = "Не удалось загрузить каталог — проверьте сеть"
    }

    private lateinit var searchInput: EditText
    private lateinit var chipsRow: LinearLayout
    private lateinit var list: LinearLayout
    private lateinit var scaffold: SectionScaffold.Parts

    private var skills: List<SkillItem> = emptyList()
    private var selectedCategory = SkillsFilterPolicy.ALL
    private var loaded = false
    private var loading = false
    private var failure: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = AndroidKeyStoreCredentialStore(this)
        setContentView(buildView())
        load()
    }

    private fun buildView(): View {
        scaffold = SectionScaffold.create(this, "Скиллы Марса", ::load, bottomBar = { root -> NavBarNavigation.attach(this, root, AppDestination.SKILLS) })
        val root = scaffold.root
        val content = scaffold.content

        // Search box: pill with a leading icon and a borderless field inside.
        val searchBox = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = MarsTheme.pill(this@SkillsActivity, MarsTheme.SURFACE, MarsTheme.BORDER)
            setPadding(dp(MarsTheme.SPACE_LG_DP), 0, dp(MarsTheme.SPACE_LG_DP), 0)
        }
        searchBox.addView(ImageView(this).apply {
            setImageDrawable(ContextCompat.getDrawable(this@SkillsActivity, R.drawable.ic_search))
            imageTintList = android.content.res.ColorStateList.valueOf(MarsTheme.TEXT_MUTED)
        }, LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(MarsTheme.SPACE_SM_DP) })
        searchInput = EditText(this).apply {
            hint = "Поиск скилла…"
            setHintTextColor(MarsTheme.TEXT_MUTED)
            setTextColor(MarsTheme.TEXT)
            textSize = MarsTheme.TEXT_BODY_SP
            background = null
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            doAfterTextChanged { renderList() }
        }
        // 44 dp были ниже порога: кликабелен сам EditText, контейнер следует за ним.
        searchBox.addView(searchInput, LinearLayout.LayoutParams(0, dp(MarsTheme.TOUCH_TARGET_DP), 1f))
        content.addView(searchBox, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(MarsTheme.SPACE_MD_DP) })

        // Category chips (rebuilt when the catalog loads / category changes).
        chipsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        content.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(chipsRow, ViewGroup.LayoutParams(-2, -2))
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(MarsTheme.SPACE_MD_DP) })

        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(
            ScrollView(this).apply {
                isFillViewport = true
                addView(list, ViewGroup.LayoutParams(-1, -2))
            },
            LinearLayout.LayoutParams(-1, 0, 1f)
        )
        return root
    }

    private fun load() {
        if (loading || isFinishing) return
        val credential = store.read()
        if (credential == null) {
            failure = "Нужен вход: откройте приложение и пройдите пару"
            loaded = false
            renderChips()
            renderList()
            return
        }
        loading = true
        failure = null
        scaffold.progress.visibility = if (loading) View.VISIBLE else View.GONE
        lifecycleScope.launch {
            // Волна 42: исход различается явно. Пустой каталог и сбой сети — разные
            // состояния: «Повторить» помогает только во втором, а в первом нужна
            // настройка скиллов на сервере. Раньше оба показывали одну фразу
            // «каталог пуст или недоступен», и человек не знал, что делать.
            val outcome = withContext(Dispatchers.IO) {
                runCatching { repository.loadCatalog(MarsApi.BASE_URL, credential) }
            }
            val catalog = outcome.getOrNull()
            loading = false
            scaffold.progress.visibility = View.GONE
            when (catalog) {
                is SkillCatalogOutcome.Loaded -> {
                    skills = catalog.skills
                    loaded = true
                    failure = null
                    if (selectedCategory != SkillsFilterPolicy.ALL &&
                        selectedCategory !in SkillsFilterPolicy.categories(catalog.skills)
                    ) {
                        selectedCategory = SkillsFilterPolicy.ALL
                    }
                }
                // Сбой загрузки — это ошибка с повтором, а не пустой каталог.
                SkillCatalogOutcome.Failed, null -> {
                    skills = emptyList()
                    loaded = false
                    failure = CATALOG_UNAVAILABLE
                }
            }
            renderChips()
            renderList()
        }
    }

    private fun renderChips() {
        chipsRow.removeAllViews()
        if (!loaded) return
        SkillsFilterPolicy.categories(skills).forEachIndexed { index, category ->
            val selected = category == selectedCategory
            val chip = MarsDialog.pill(
                this,
                SkillsFilterPolicy.categoryLabel(category),
                bg = if (selected) MarsTheme.ACCENT_BG else MarsTheme.SURFACE_SUBTLE,
                fg = if (selected) MarsTheme.ACCENT_TEXT else MarsTheme.TEXT_MUTED,
                border = if (selected) MarsTheme.ACCENT_BORDER else MarsTheme.BORDER_MUTED,
            ) {
                if (selectedCategory != category) {
                    selectedCategory = category
                    renderChips()
                    renderList()
                }
            }
            chipsRow.addView(chip, LinearLayout.LayoutParams(-2, -2).apply {
                if (index > 0) marginStart = dp(MarsTheme.SPACE_SM_DP)
            })
        }
    }

    private fun renderList() {
        list.removeAllViews()
        if (!loaded) {
            val message = failure
            list.addView(when {
                message != null -> SectionStateViews.error(this, message, ::load)
                else -> SectionStateViews.loading(this, "Загрузка каталога…")
            })
            return
        }
        val visible = SkillsFilterPolicy.sorted(
            SkillsFilterPolicy.filter(skills, searchInput.text.toString(), selectedCategory)
        )
        if (visible.isEmpty()) {
            list.addView(SectionStateViews.empty(this, "Ничего не найдено"))
            return
        }
        visible.forEach { skill -> list.addView(skillCard(skill), cardMargin()) }
    }

    private fun skillCard(skill: SkillItem): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(MarsTheme.SPACE_LG_DP), dp(MarsTheme.SPACE_LG_DP), dp(MarsTheme.SPACE_LG_DP), dp(MarsTheme.SPACE_LG_DP))
            background = MarsTheme.card(this@SkillsActivity, MarsTheme.SURFACE, radiusDp = MarsTheme.RADIUS_CARD_DP)
            isClickable = true
            isFocusable = true
            setOnClickListener { openSkill(skill) }
        }
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        row.addView(TextView(this).apply {
            text = skill.name
            textSize = MarsTheme.TEXT_TITLE_SP
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(MarsTheme.TEXT_STRONG)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        // Выключенный скилл видно сразу: короткий тихий бейдж (минимализм, без крупных плашек).
        if (skill.disabled) {
            row.addView(
                MarsDialog.pill(
                    this,
                    SkillsAdminPolicy.DISABLED_BADGE,
                    bg = MarsTheme.SURFACE_SUBTLE,
                    fg = MarsTheme.TEXT_MUTED,
                    border = MarsTheme.BORDER_MUTED,
                ).apply {
                    textSize = MarsTheme.TEXT_CAPTION_SP
                    setPadding(dp(MarsTheme.SPACE_MD_DP), dp(MarsTheme.SPACE_XS_DP), dp(MarsTheme.SPACE_MD_DP), dp(MarsTheme.SPACE_XS_DP))
                },
                LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6) } // оптическая компенсация
            )
        }
        if (skill.category.isNotBlank()) {
            row.addView(
                MarsDialog.pill(
                    this,
                    SkillsFilterPolicy.categoryLabel(skill.category),
                    bg = MarsTheme.ACCENT_BG,
                    fg = MarsTheme.ACCENT_TEXT,
                    border = MarsTheme.ACCENT_BORDER,
                ).apply {
                    textSize = MarsTheme.TEXT_CAPTION_SP
                    setPadding(dp(MarsTheme.SPACE_MD_DP), dp(MarsTheme.SPACE_XS_DP), dp(MarsTheme.SPACE_MD_DP), dp(MarsTheme.SPACE_XS_DP))
                },
                LinearLayout.LayoutParams(-2, -2)
            )
        }
        card.addView(row)
        if (skill.description.isNotBlank()) {
            card.addView(TextView(this).apply {
                text = skill.description
                textSize = MarsTheme.TEXT_LABEL_SP
                setTextColor(MarsTheme.TEXT_MUTED)
                setLineSpacing(dp(2).toFloat(), 1f) // dp(2) — оптическая компенсация
                maxLines = 3
                setPadding(0, dp(6), 0, 0) // dp(6) — оптическая компенсация
            })
        }
        return card
    }

    /** Содержимое SKILL.md в модалке: monospace, выделяемый, внутри общего ScrollView. */
    private fun openSkill(skill: SkillItem) {
        val credential = store.read() ?: return
        lifecycleScope.launch {
            val detail = repository.getSkillContent(MarsApi.BASE_URL, credential, skill.name)
            var dialog: Dialog? = null
            dialog = MarsDialog.show(this@SkillsActivity) { root ->
                root.addView(MarsDialog.header(this@SkillsActivity, skill.name, skill.category.takeIf(String::isNotBlank)))
                val text = detail?.content?.takeIf(String::isNotBlank)
                if (text == null) {
                    root.addView(MarsDialog.paragraph(this@SkillsActivity, "Не удалось загрузить содержимое скилла."))
                } else {
                    root.addView(TextView(this@SkillsActivity).apply {
                        this.text = text
                        setTextColor(MarsTheme.TEXT_EM)
                        typeface = Typeface.MONOSPACE
                        textSize = MarsTheme.TEXT_LABEL_SP
                        setTextIsSelectable(true)
                        setLineSpacing(dp(2).toFloat(), 1f) // dp(2) — оптическая компенсация
                    })
                }
                root.addView(MarsDialog.quietButton(this@SkillsActivity, SkillsAdminPolicy.toggleLabel(!skill.disabled)) {
                    dialog?.dismiss()
                    runMutation(SkillsAdminPolicy.toggledMessage(skill.name, !skill.disabled)) { credential ->
                        repository.toggleSkill(MarsApi.BASE_URL, credential, skill.name, enabled = !skill.disabled)
                    }
                })
                root.addView(MarsDialog.quietButton(this@SkillsActivity, "Править") {
                    dialog?.dismiss()
                    val credential = store.read() ?: return@quietButton
                    openSkillEditor(credential, skill, detail?.content.orEmpty())
                })
                root.addView(MarsDialog.quietButton(this@SkillsActivity, "Удалить") {
                    dialog?.dismiss()
                    confirmDeleteSkill(skill)
                })
                root.addView(MarsDialog.quietButton(this@SkillsActivity, "Закрыть") { dialog?.dismiss() })
                emptyList()
            }
        }
    }

    /**
     * Общий финал мутаций каталога: успех — короткий тост и перечитывание каталога
     * с сервера (источник истины — сервер), ошибка — тост с серверным `error`.
     */
    private fun runMutation(success: String, call: suspend (ConsumedDeviceCredential) -> SkillMutationResult) {
        val credential = store.read() ?: return
        lifecycleScope.launch {
            when (val result = call(credential)) {
                is SkillMutationResult.Ok -> {
                    Toast.makeText(this@SkillsActivity, success, Toast.LENGTH_SHORT).show()
                    load()
                }
                is SkillMutationResult.Failed ->
                    Toast.makeText(this@SkillsActivity, result.message, Toast.LENGTH_LONG).show()
            }
        }
    }

    /**
     * Удаление скилла необратимо (rmtree на сервере, route_skills.py `_handle_skill_delete`) —
     * поэтому отдельный шаг админ-подтверждения с destructive-кнопкой, а не мгновенное действие.
     */
    private fun confirmDeleteSkill(skill: SkillItem) {
        val credential = store.read() ?: return
        var dialog: Dialog? = null
        dialog = MarsDialog.show(this) { root ->
            root.addView(MarsDialog.header(this, "Удаление скилла", skill.name))
            root.addView(MarsDialog.paragraph(this, SkillsAdminPolicy.deleteConfirmMessage(skill.name)))
            root.addView(MarsDialog.denyButton(this, "Удалить") {
                dialog?.dismiss()
                lifecycleScope.launch {
                    when (val result = repository.deleteSkill(MarsApi.BASE_URL, credential, skill.name)) {
                        is SkillMutationResult.Ok -> {
                            Toast.makeText(
                                this@SkillsActivity,
                                SkillsAdminPolicy.deletedMessage(skill.name),
                                Toast.LENGTH_SHORT,
                            ).show()
                            load()
                        }
                        is SkillMutationResult.Failed ->
                            Toast.makeText(this@SkillsActivity, result.message, Toast.LENGTH_LONG).show()
                    }
                }
            })
            root.addView(MarsDialog.quietButton(this, "Отмена") { dialog?.dismiss() })
            emptyList()
        }
    }

    /**
     * Правка содержимого SKILL.md: monospace-редактор, сохранение — `POST /api/skills/save`
     * (перезапись файла; имя не редактируется — переименование = save+delete, его клиент
     * не предлагает, чтобы не плодить необратимых сценариев).
     */
    private fun openSkillEditor(credential: ConsumedDeviceCredential, skill: SkillItem, initial: String) {
        var dialog: Dialog? = null
        var saving = false
        dialog = MarsDialog.show(this) { root ->
            root.addView(MarsDialog.header(this, "Правка скилла", skill.name))
            val input = MarsDialog.textField(this, "Содержимое SKILL.md", initial).apply {
                typeface = Typeface.MONOSPACE
                minLines = 8
                maxLines = 18
            }
            root.addView(input)
            val error = MarsDialog.errorStrip(this)
            root.addView(error)
            val save = MarsDialog.primaryButton(this, "Сохранить") {
                if (saving) return@primaryButton
                val name = SkillsAdminPolicy.normalizeName(skill.name)
                val draft = input.text.toString()
                val category = skill.category
                val block = SkillsAdminPolicy.saveBlockReason(name, draft, category)
                if (block != null) {
                    MarsDialog.setError(error, block)
                    return@primaryButton
                }
                saving = true
                MarsDialog.setResponding(listOf(input), true)
                lifecycleScope.launch {
                    val result = repository.saveSkill(MarsApi.BASE_URL, credential, name, draft, category)
                    saving = false
                    MarsDialog.setResponding(listOf(input), false)
                    when (result) {
                        is SkillMutationResult.Ok -> {
                            dialog?.dismiss()
                            Toast.makeText(
                                this@SkillsActivity,
                                SkillsAdminPolicy.savedMessage(name),
                                Toast.LENGTH_SHORT,
                            ).show()
                            load()
                        }
                        is SkillMutationResult.Failed -> MarsDialog.setError(error, result.message)
                    }
                }
            }
            root.addView(save)
            root.addView(MarsDialog.quietButton(this, "Отмена") { dialog?.dismiss() })
            listOf(save)
        }
    }

    private fun cardMargin() = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(MarsTheme.SPACE_MD_DP) }
    private fun dp(v: Int) = MarsTheme.dp(this, v)
}
