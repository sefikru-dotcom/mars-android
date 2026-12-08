package ru.mars.tv

import android.content.Context
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import ru.mars.network.credential.AndroidKeyStoreCredentialStore
import ru.mars.network.repository.ProfilesRepository
import ru.mars.tv.chat.TvActivityDisplayMode
import ru.mars.tv.chat.TvActivityModePrefs
import ru.mars.tv.chat.TvModelChoicePrefs
import java.io.File

/**
 * Настройки ТВ-клиента.
 *
 * До этой волны их не было: в сетке дашборда стояла кнопка «Выход», и выйти из
 * аккаунта было можно, а узнать модель, режим показа хода, размер кэша или версию —
 * нельзя. На телефоне всё это есть в «Настройках».
 *
 * Экран намеренно прост по устройству и сложен по формулировкам: СОСТАВ и ТЕКСТЫ
 * приходят из [TvSettingsPolicy] (проверено JVM-тестами), Activity только размечает
 * и выполняет действия. Здесь нет своей логики «что показать» — иначе подпись на
 * телевизоре и на телефоне разъехалась бы, и никто бы этого не заметил.
 *
 * Всё, что может соврать, соврать не может:
 * - связь проверяется ТОЛЬКО по нажатию и имеет три ответа, включая «не проверено»;
 * - размер кэша считается по реальным файлам, а не берётся из счётчика;
 * - выход отделён в секцию «О приложении» и требует подтверждения.
 */
class TvSettingsActivity : AppCompatActivity() {

    private lateinit var store: AndroidKeyStoreCredentialStore
    private lateinit var statusView: TextView
    private lateinit var sectionsContainer: LinearLayout
    private lateinit var backButton: Button

    private lateinit var modePrefs: TvActivityModePrefs
    private lateinit var modelPrefs: TvModelChoicePrefs

    private var mode: TvActivityDisplayMode = TvActivityDisplayMode.DEFAULT
    private var serverReachable: Boolean? = null

    private val reducedMotion: Boolean by lazy {
        TvMotionPolicy.isReducedMotion(
            android.provider.Settings.Global.getFloat(
                contentResolver,
                android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            )
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = AndroidKeyStoreCredentialStore(this)
        modePrefs = TvActivityModePrefs(getSharedPreferences(TvActivityModePrefs.PREFS_FILE, Context.MODE_PRIVATE))
        modelPrefs = TvModelChoicePrefs(getSharedPreferences(TvModelChoicePrefs.PREFS_FILE, Context.MODE_PRIVATE))
        mode = modePrefs.load()

        setContentView(R.layout.activity_tv_settings)
        TvLiveBackground.attach(this)
        statusView = findViewById(R.id.statusView)
        sectionsContainer = findViewById(R.id.sectionsContainer)
        backButton = findViewById(R.id.backButton)
        backButton.setOnClickListener { TvTransitions.finish(this, reducedMotion) }
        render()
        findViewById<View>(R.id.contentScroll).requestFocus()
    }

    // ── Разметка ───────────────────────────────────────────────────────────────

    private fun render() {
        sectionsContainer.removeAllViews()
        val sections = TvSettingsPolicy.sections(
            mode = mode,
            modelLabel = modelLabel(),
            profileName = null,
            cacheSize = "",
            versionLabel = appVersionLabel(),
            serverReachable = serverReachable,
        )
        sections.forEach { section ->
            sectionsContainer.addView(buildSectionHeader(section.title))
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = ContextCompat.getDrawable(this@TvSettingsActivity, R.drawable.bg_card_glass)
            }
            section.rows.forEach { row ->
                card.addView(buildRow(row))
            }
            sectionsContainer.addView(card, LinearLayout.LayoutParams(-1, -2).apply {
                bottomMargin = dp(12)
            })
        }
        // Кэш считается по файлам — результат дописывается в уже нарисованную строку.
        updateCacheSize()
    }

    private fun buildSectionHeader(title: String): TextView = TextView(this).apply {
        text = title
        tvTextSize(R.dimen.tv_text_micro)
        setTextColor(ContextCompat.getColor(this@TvSettingsActivity, R.color.mars_muted_on_glass))
        letterSpacing = 0.08f
        setPadding(dp(4), dp(10), dp(4), dp(6))
    }

    private fun buildRow(row: TvSettingsPolicy.Row): View {
        val line = LinearLayout(this).apply {
            // Тег — ключ строки: по нему [updateCacheSize]/[findRowView] находят View
            // после каждого пересоздания дерева, не держа ссылок на устаревшие.
            tag = row.key
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(11), dp(16), dp(11))
            isFocusable = row.kind != TvSettingsPolicy.Row.Kind.INFO
            isClickable = row.kind != TvSettingsPolicy.Row.Kind.INFO
            background = if (row.kind == TvSettingsPolicy.Row.Kind.INFO) {
                null
            } else {
                ContextCompat.getDrawable(this@TvSettingsActivity, R.drawable.bg_focus_card)
            }
        }
        val labelColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        labelColumn.addView(TextView(this).apply {
            text = row.label
            tvTextSize(R.dimen.tv_text_body)
            setTextColor(ContextCompat.getColor(this@TvSettingsActivity, R.color.mars_text))
        })
        if (row.hint.isNotBlank()) {
            labelColumn.addView(TextView(this).apply {
                text = row.hint
                tvTextSize(R.dimen.tv_text_micro)
                setTextColor(ContextCompat.getColor(this@TvSettingsActivity, R.color.mars_muted_on_glass))
                setPadding(0, dp(2), 0, 0)
            })
        }
        line.addView(labelColumn)
        if (row.value.isNotBlank()) {
            line.addView(TextView(this).apply {
                text = row.value
                tvTextSize(R.dimen.tv_text_body)
                gravity = Gravity.END
                setTextColor(
                    ContextCompat.getColor(
                        this@TvSettingsActivity,
                        if (row.kind == TvSettingsPolicy.Row.Kind.INFO) {
                            R.color.mars_muted_on_glass
                        } else {
                            R.color.mars_accent_text
                        },
                    ),
                )
                setPadding(dp(12), 0, 0, 0)
            })
        }
        if (row.kind != TvSettingsPolicy.Row.Kind.INFO) {
            line.setOnClickListener { onRowClick(row) }
            TvFocusLift.attach(line, reducedMotion)
        }
        return line
    }

    // ── Действия ───────────────────────────────────────────────────────────────

    private fun onRowClick(row: TvSettingsPolicy.Row) {
        when (row.key) {
            TvSettingsPolicy.KEY_CONNECTION -> checkConnection()
            TvSettingsPolicy.KEY_MODE -> cycleMode()
            TvSettingsPolicy.KEY_CLEAR_CACHE -> clearCache()
            TvSettingsPolicy.KEY_LOGOUT -> logout()
            TvSettingsPolicy.KEY_PROFILES -> {
                TvTransitions.start(
                    this,
                    android.content.Intent(this, ru.mars.tv.profiles.TvProfilesActivity::class.java),
                    reducedMotion,
                )
            }
            TvSettingsPolicy.KEY_MODEL -> {
                // Модель выбирается в чате, где рядом виден текущий ход: отдельный
                // список моделей в настройках дублировал бы экран параметров хода.
                statusView.text = "Модель выбирается в чате, кнопкой «Модель»"
            }
        }
    }

    private fun cycleMode() {
        mode = TvSettingsPolicy.cycleMode(mode)
        modePrefs.save(mode)
        statusView.text = "Показ хода: ${mode.label}"
        render()
    }

    private fun modelLabel(): String? = modelPrefs.load()?.modelId

    private fun updateCacheSize() {
        val bytes = runCatching {
            cacheDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        }.getOrDefault(-1L)
        val label = TvSettingsPolicy.formatSize(bytes)
        // Найти строку кэша и заменить «…» реальным размером.
        val rowView = findRowView(TvSettingsPolicy.KEY_CACHE) ?: return
        (rowView as? LinearLayout)?.let { line ->
            // Последний TextView строки — значение.
            val value = (0 until line.childCount)
                .map { line.getChildAt(it) }
                .filterIsInstance<TextView>()
                .lastOrNull()
            value?.text = label.ifBlank { "недоступно" }
        }
    }

    /**
     * Строка по ключу: ищем в уже построенном дереве по тегу, который ставит [buildRow].
     * Тег вместо поля — потому что строки пересоздаются на каждый [render], и держать
     * ссылки на них в полях значило бы хранить устаревшие View после первого пересчёта.
     */
    private fun findRowView(key: String): View? {
        fun walk(view: View): View? {
            if (view.tag == key) return view
            if (view is android.view.ViewGroup) {
                for (i in 0 until view.childCount) {
                    walk(view.getChildAt(i))?.let { return it }
                }
            }
            return null
        }
        return walk(sectionsContainer)
    }

    private fun clearCache() {
        val removed = runCatching {
            cacheDir.listFiles()?.forEach { it.deleteRecursively() }
            true
        }.getOrDefault(false)
        statusView.text = if (removed) "Кэш очищен" else "Не удалось очистить кэш"
        updateCacheSize()
    }

    /**
     * Проверка связи — по нажатию, а не автоматически: сетевой запрос на каждом входе
     * в настройки тратил бы батарею и трафик ради строки, которую человек открыл
     * случайно. Ответ — ровно три состояния, «не проверено» в том числе.
     */
    private fun checkConnection() {
        statusView.text = "Проверяю связь…"
        val credential = store.read()
        if (credential == null) {
            serverReachable = false
            statusView.text = "Нет учётных данных"
            render()
            return
        }
        lifecycleScope.launch {
            val ok = runCatching {
                ProfilesRepository().getActiveProfile(TvSettingsPolicy.SERVER_URL, credential) != null
            }.getOrDefault(false)
            serverReachable = ok
            statusView.text = if (ok) "Сервер отвечает" else "Сервер не отвечает"
            render()
        }
    }

    private fun logout() {
        // Выход — единственное действие, которое нельзя отменить: спрашиваем
        // подтверждение прямо в статус-строке, без модального диалога (на ТВ модалка
        // перекрывает фокус и сбивает D-pad).
        if (logoutArmed) {
            store.clear()
            startActivity(
                android.content.Intent(this, PairingActivity::class.java)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP)
            )
            finish()
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
            return
        }
        logoutArmed = true
        statusView.text = "Нажмите «Выйти из аккаунта» ещё раз для подтверждения"
    }

    private var logoutArmed = false

    /**
     * Версия из манифеста, а не из `BuildConfig`: в app-tv `buildConfig` не включён
     * (лишний сгенерированный класс на 2 строки), и `BuildConfig.VERSION_NAME` там
     * просто не существует. PackageManager отдаёт те же числа из установленного APK —
     * то есть ровно то, что человек видит в системе.
     */
    private fun appVersionLabel(): String = runCatching {
        val info = packageManager.getPackageInfo(packageName, 0)
        @Suppress("DEPRECATION")
        TvSettingsPolicy.versionLabel(info.versionName, info.versionCode)
    }.getOrDefault("")

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
