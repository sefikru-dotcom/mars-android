package ru.mars.mobile

import android.content.Context
import android.content.Intent
import android.app.Dialog
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.mars.mobile.asr.ModelStore
import ru.mars.mobile.asr.WakeWordSetting
import ru.mars.mobile.offline.OfflineStores
import ru.mars.network.api.MarsApi
import ru.mars.network.credential.AndroidKeyStoreCredentialStore
import ru.mars.network.http.HttpClients
import ru.mars.network.repository.ServerHealthRepository
import ru.mars.network.server.ServerRoute
import ru.mars.network.server.ServerTarget
import java.io.File

/**
 * Экран настроек приложения: сервер и связь (проба боевого хоста), локальный кэш
 * (реальная очистка и честный замер объёма), сведения о приложении (факты
 * устройства/credential/пакета, без захардкоженных имён) и выход из профиля.
 *
 * Решения вынесены в чистые политики — [SettingsCachePolicy] (набор кэшей, размер,
 * формат), [SettingsInfoPolicy] (строки профиль/клиент/сервер) и
 * [ConnectionStatusPolicy] (тексты вердикта пробы); поведение покрыто JVM-тестами
 * (`SettingsCachePolicyTest`, `SettingsInfoPolicyTest`, `SettingsSourceContractTest`),
 * экран только собирает UI и вызывает их.
 */
class SettingsActivity : ComponentActivity() {

    private val store by lazy { AndroidKeyStoreCredentialStore(this) }

    /**
     * Cleanup локальных plaintext-данных (черновики, история музыки, офлайн-кэши
     * сессий/задач/проектов, очередь неотправленных) — единая фабрика [AuthExitStores],
     * тот же набор хранилищ, что и на других путях выхода из авторизации.
     */
    private val authExitCleanup by lazy {
        // SQLite-база офлайн-слоя (очередь + кэш диалогов) входит в cleanup: logout не должен
        // оставлять ни неотправленных текстов, ни копий переписки.
        AuthExitStores.cleanup(this, extras = listOf(OfflineStores.database(this)))
    }

    /**
     * Проба лёгкости/задержки боевого хоста Марса. Путь `health` публичный
     * (см. `ConnectionStatusPolicy.PROBE_PATH`), поэтому токен для проверки
     * связи не нужен.
     */
    private val healthRepository by lazy {
        ServerHealthRepository(client = HttpClients.rest)
    }
    internal lateinit var cacheSizeText: TextView
    internal lateinit var pingStatusText: TextView
    internal lateinit var pingStatusDot: View

    /**
     * Контейнеры перерисовываемых секций (волна 41). Секции меняют подсказку и
     * подсветку вместе со значением, поэтому перерисовываются целиком на месте —
     * без пересборки всего экрана и без потери позиции прокрутки.
     */
    private var chatSectionContainer: LinearLayout? = null
    private var voiceRateContainer: LinearLayout? = null

    /** Доступ для секций-расширений ([SettingsExtraSections]): контейнеры перерисовки. */
    internal fun chatSectionSlot(): LinearLayout? = chatSectionContainer

    internal fun voiceRateSlot(): LinearLayout? = voiceRateContainer

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(buildView())
        updateCacheSize()
        checkConnection()
    }

    private fun buildView(): View {
        // Корень БЕЗ полей (волна 39): бар внизу идёт во всю ширину экрана, как в
        // чате и на остальных разделах. Раньше бар жил внутри корня с полями
        // GUTTER и был на 32dp уже контента — это читалось как «обрезанный бар».
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(MarsTheme.SCREEN_VEIL)
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(MarsTheme.GUTTER_DP), dp(MarsTheme.SPACE_SM_DP),
                dp(MarsTheme.GUTTER_DP), dp(MarsTheme.SPACE_LG_DP))
        }

        ViewCompat.setOnApplyWindowInsetsListener(column) { view, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            // Нижний safe-area забирает бар быстрых переходов (NavBarNavigation),
            // поэтому колонка отдаёт только верхний: второй отступ снизу давал
            // двойную полосу, а второй слушатель на content затирал её вовсе.
            view.setPadding(dp(MarsTheme.GUTTER_DP), systemBars.top + dp(MarsTheme.SPACE_SM_DP),
                dp(MarsTheme.GUTTER_DP), dp(MarsTheme.SPACE_LG_DP))
            insets
        }
        ViewCompat.requestApplyInsets(column)
        root.addView(column, LinearLayout.LayoutParams(-1, 0, 1f))

        // Header
        val header = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(MarsTheme.SPACE_MD_DP))
        }

        val backBtn = MarsTheme.circleIconButton(
            this,
            R.drawable.ic_arrow_back,
            "Назад",
            bg = MarsTheme.SURFACE,
            iconTint = MarsTheme.TEXT,
            sizeDp = 40,
            strokeColor = MarsTheme.BORDER
        ).apply {
            setOnClickListener { finish() }
        }
        // Кнопка «назад»: визуал 40 dp, зона нажатия — 48 dp.
        header.addView(backBtn, LinearLayout.LayoutParams(
            dp(MarsTheme.TOUCH_TARGET_DP), dp(MarsTheme.TOUCH_TARGET_DP)))

        val title = TextView(this).apply {
            text = "Настройки"
            textSize = MarsTheme.TEXT_HEADLINE_SP
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(MarsTheme.TEXT_STRONG)
            setPadding(dp(MarsTheme.SPACE_MD_DP), 0, 0, 0)
        }
        header.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        column.addView(header)

        // Scrollable content
        val scroll = ScrollView(this).apply { isFillViewport = true }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(MarsTheme.SPACE_XS_DP), 0, dp(MarsTheme.SPACE_LG_DP))
        }
        // Волна 38: нижний safe-area внутри ScrollView больше не дублируется —
        // его забирает бар быстрых переходов, иначе на экране был двойной отступ.

        // SECTION: Сервер и подключение
        content.addView(buildSectionHeader("СЕРВЕР И СВЯЗЬ"))
        val credential = runCatching { store.read() }.getOrNull()
        val serverCard = buildCard().apply {
            // Хост — из единого источника MarsApi.BASE_URL, а не из литерала экрана.
            addView(buildInfoRow("Хост Марса", SettingsInfoPolicy.serverLabel(MarsApi.BASE_URL)))
            addView(
                buildInfoRow(
                    "Идентификатор устройства",
                    credential?.deviceId?.let { SettingsInfoPolicy.shortId(it) } ?: "—",
                ),
            )
            pingStatusText = TextView(this@SettingsActivity).apply {
                text = ConnectionStatusPolicy.PROBING
                textSize = MarsTheme.TEXT_LABEL_SP
                setTextColor(MarsTheme.TEXT_MUTED)
                setPadding(dp(MarsTheme.SPACE_SM_DP), dp(MarsTheme.SPACE_SM_DP), dp(MarsTheme.SPACE_MD_DP), dp(MarsTheme.SPACE_MD_DP))
            }
            pingStatusDot = MarsTheme.statusDot(this@SettingsActivity, MarsTheme.TEXT_MUTED)
            val pingRow = LinearLayout(this@SettingsActivity).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(MarsTheme.SPACE_MD_DP), 0, 0, 0)
                addView(pingStatusDot, LinearLayout.LayoutParams(dp(8), dp(8)))
                addView(pingStatusText, LinearLayout.LayoutParams(0, -2, 1f))
            }
            addView(pingRow)

            // Повторная диагностика: проба лёгкая и публичная (health без токена),
            // перезапуск безопасен и позволяет перепроверить связь без перезахода на экран.
            val recheckBtn = Button(this@SettingsActivity).apply {
                text = "Проверить ещё раз"
                textSize = MarsTheme.TEXT_LABEL_SP
                // Волна 36-G: обе вторичные аутлайн-кнопки одним цветом TEXT_STRONG, не акцент.
                setTextColor(MarsTheme.TEXT_STRONG)
                background = MarsTheme.button(this@SettingsActivity, MarsTheme.SURFACE_SUBTLE, radiusDp = MarsTheme.RADIUS_CHIP_DP, strokeColor = MarsTheme.BORDER)
                setPadding(dp(MarsTheme.SPACE_MD_DP), dp(MarsTheme.SPACE_SM_DP), dp(MarsTheme.SPACE_MD_DP), dp(MarsTheme.SPACE_SM_DP))
                setOnClickListener { checkConnection() }
            }
            addView(recheckBtn, LinearLayout.LayoutParams(-1, dp(MarsTheme.TOUCH_TARGET_DP)).apply {
                setMargins(dp(MarsTheme.SPACE_MD_DP), dp(MarsTheme.SPACE_SM_DP), dp(MarsTheme.SPACE_MD_DP), dp(MarsTheme.SPACE_MD_DP))
            })

            // Маршрут до сервера: напрямую либо через белый узел при ограничениях
            // мобильного интернета. Переключение — выбор владельца, автоопределения нет.
            addView(buildToggleRow(
                label = "Через белый узел",
                hint = if (ServerTarget.route() == ServerRoute.VIA_NODE) {
                    "Включено: связь идёт через ${ServerTarget.origin()}"
                } else {
                    "Выключено: прямой адрес ${ServerTarget.origin()}"
                },
                checked = ServerTarget.route() == ServerRoute.VIA_NODE,
            ) { checked ->
                val route = if (checked) ServerRoute.VIA_NODE else ServerRoute.DIRECT
                ServerTarget.select(route, SharedPreferencesServerRouteStore.of(this@SettingsActivity))
                // Адрес уже захвачен репозиториями открытых экранов, поэтому маршрут
                // применяется только после перезапуска — иначе часть запросов ушла бы
                // на старый адрес, а часть на новый.
                restartForRouteChange()
            })

            // Профили сервера — единственный вход в read-only экран профилей
            // (паритет с панелью профилей WebUI; переключение профиля не выполняется).
            addView(buildNavRow(getString(R.string.settings_profiles_open), getString(R.string.settings_profiles_hint)) {
                startActivity(Intent(this@SettingsActivity, ProfilesActivity::class.java))
            }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(MarsTheme.SPACE_MD_DP) })
        }
        content.addView(serverCard)

        // SECTION: Чат и контекст (волна 41)
        // Состав: показ хода модели и автосжатие контекста. Оба значения уже
        // действуют в чате, но менять их можно было только из шапки диалога;
        // здесь они на виду.
        content.addView(buildExtraSectionHeader(this, SettingsExtraPolicy.CHAT_SECTION))
        chatSectionContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        chatSectionContainer?.let { slot ->
            slot.addView(buildChatSection(), LinearLayout.LayoutParams(-1, -2))
            content.addView(slot, LinearLayout.LayoutParams(-1, -2))
        }

        // SECTION: Голос
        // Перебивание голосом (L3) раньше только читалось из prefs — writer'а не было вовсе.
        // Ключ и дефолт берутся из [VoiceBargeInSetting], а не дублируются здесь: иначе экран
        // и голосовой цикл разошлись бы по разным ключам/дефолтам.
        content.addView(buildExtraSectionHeader(this, SettingsExtraPolicy.VOICE_SECTION))
        val bargeInSetting = VoiceBargeInSetting.of(
            getSharedPreferences(VOICE_OUTPUT_PREFS, Context.MODE_PRIVATE),
        )
        // Wake word: ключ и дефолт — в [WakeWordSetting] (ВЫКЛЮЧЕНО по умолчанию, батарея).
        // Подсказка меняется, если модели на диске нет: включённый тумблер без модели не работал
        // бы, и человек должен видеть причину, а не ждать эффекта от тумблера впустую.
        val wakeWordSetting = WakeWordSetting.of(
            getSharedPreferences(VOICE_OUTPUT_PREFS, Context.MODE_PRIVATE),
        )
        val wakeWordHint = if (ModelStore(ModelStore.rootForAppFilesDir(filesDir)).isInstalled()) {
            getString(R.string.settings_voice_wake_word_hint)
        } else {
            getString(R.string.settings_voice_wake_word_no_model)
        }
        val voiceCard = buildCard().apply {
            addView(
                buildToggleRow(
                    label = getString(R.string.settings_voice_barge_in),
                    hint = getString(R.string.settings_voice_barge_in_hint),
                    checked = bargeInSetting.isEnabled(),
                ) { enabled -> bargeInSetting.setEnabled(enabled) },
            )
            addView(
                buildToggleRow(
                    label = getString(R.string.settings_voice_wake_word),
                    hint = wakeWordHint,
                    checked = wakeWordSetting.isEnabled(),
                ) { enabled -> wakeWordSetting.setEnabled(enabled) },
            )
        }
        content.addView(voiceCard)

        // Темп речи — отдельной карточкой внутри «Голоса»: он меняется чаще, чем
        // перебивание, и должен быть виден без входа в голосовой режим.
        voiceRateContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        voiceRateContainer?.let { slot ->
            slot.addView(buildVoiceRateSection(), LinearLayout.LayoutParams(-1, -2))
            content.addView(slot, LinearLayout.LayoutParams(-1, -2))
        }

        // SECTION: Кэш и память устройства
        content.addView(buildSectionHeader(SettingsExtraPolicy.DATA_SECTION))
        val cacheCard = buildCard().apply {
            val cacheRow = LinearLayout(this@SettingsActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(MarsTheme.SPACE_MD_DP), dp(MarsTheme.SPACE_MD_DP), dp(MarsTheme.SPACE_MD_DP), dp(MarsTheme.SPACE_MD_DP))
            }
            val cacheLabel = TextView(this@SettingsActivity).apply {
                text = "Офлайн-кэш и временные файлы"
                textSize = MarsTheme.TEXT_BODY_SP
                setTextColor(MarsTheme.TEXT_STRONG)
            }
            cacheRow.addView(cacheLabel, LinearLayout.LayoutParams(0, -2, 1f))

            cacheSizeText = TextView(this@SettingsActivity).apply {
                text = "Расчёт…"
                textSize = MarsTheme.TEXT_LABEL_SP
                setTextColor(MarsTheme.ACCENT_TEXT)
                setTypeface(null, Typeface.BOLD)
            }
            cacheRow.addView(cacheSizeText)
            addView(cacheRow)

            val clearCacheBtn = Button(this@SettingsActivity).apply {
                text = "Очистить кэш"
                textSize = MarsTheme.TEXT_LABEL_SP
                setTextColor(MarsTheme.TEXT_STRONG)
                background = MarsTheme.button(this@SettingsActivity, MarsTheme.SURFACE_SUBTLE, radiusDp = MarsTheme.RADIUS_CHIP_DP, strokeColor = MarsTheme.BORDER)
                setPadding(dp(MarsTheme.SPACE_MD_DP), dp(MarsTheme.SPACE_SM_DP), dp(MarsTheme.SPACE_MD_DP), dp(MarsTheme.SPACE_SM_DP))
                setOnClickListener { clearCache() }
            }
            addView(clearCacheBtn, LinearLayout.LayoutParams(-1, dp(MarsTheme.TOUCH_TARGET_DP)).apply {
                setMargins(dp(MarsTheme.SPACE_MD_DP), dp(MarsTheme.SPACE_XS_DP), dp(MarsTheme.SPACE_MD_DP), dp(MarsTheme.SPACE_MD_DP))
            })
        }
        content.addView(cacheCard)

        // SECTION: О приложении
        content.addView(buildSectionHeader("О ПРИЛОЖЕНИИ"))
        val aboutCard = buildCard().apply {
            addView(buildInfoRow("Версия", appVersionLabel()))
            addView(buildInfoRow("Дизайн-система", "Obsidian Depth"))
            // Реальные факты устройства/credential/пакета вместо захардкоженных имён.
            addView(
                buildInfoRow(
                    "Клиент",
                    SettingsInfoPolicy.clientLabel(Build.VERSION.RELEASE, Build.MANUFACTURER, Build.MODEL),
                ),
            )
            addView(buildInfoRow("Профиль", SettingsInfoPolicy.profileLabel(credential?.deviceId)))
            addView(buildInfoRow("Пакет", packageName))
        }
        content.addView(aboutCard)

        // SECTION: Выход
        val logoutRed = MarsTheme.ACCENT
        val logoutBtn = Button(this).apply {
            text = "Выйти из профиля"
            textSize = MarsTheme.TEXT_BODY_SP
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(logoutRed)
            background = MarsTheme.button(this@SettingsActivity, MarsTheme.SURFACE, radiusDp = MarsTheme.RADIUS_CARD_DP, strokeColor = logoutRed)
            setOnClickListener { confirmLogout() }
        }
        content.addView(logoutBtn, LinearLayout.LayoutParams(-1, dp(MarsTheme.TOUCH_TARGET_DP)).apply { topMargin = dp(MarsTheme.SPACE_XL_DP) })

        scroll.addView(content)
        column.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        NavBarNavigation.attach(this, root, AppDestination.SETTINGS)
        return MarsSpaceBackgroundView.wrap(this, root)
    }

    private fun buildSectionHeader(title: String): TextView = TextView(this).apply {
        text = title
        textSize = MarsTheme.TEXT_CAPTION_SP
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(MarsTheme.TEXT_MUTED)
        letterSpacing = 0.08f
        // Нулевой левый отступ: заголовок выравнивается по кромке карточки.
        // До правки стояло dp(4), и заголовок «висел» на 4 dp правее кромки.
        setPadding(0, dp(MarsTheme.SPACE_LG_DP), 0, dp(MarsTheme.SPACE_XS_DP))
    }

    internal fun buildCard(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = MarsTheme.card(this@SettingsActivity, MarsTheme.SURFACE,
            radiusDp = MarsTheme.RADIUS_CARD_DP, strokeColor = MarsTheme.BORDER)
    }

    private fun buildInfoRow(label: String, value: String): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        // Волна 36-G: единый вертикальный паддинг всех строк карточки — SPACE_LG (24dp).
        setPadding(dp(MarsTheme.SPACE_MD_DP), dp(MarsTheme.SPACE_LG_DP),
            dp(MarsTheme.SPACE_MD_DP), dp(MarsTheme.SPACE_LG_DP))

        val labelView = TextView(this@SettingsActivity).apply {
            text = label
            textSize = MarsTheme.TEXT_BODY_SP
            setTextColor(MarsTheme.TEXT_MUTED)
        }
        addView(labelView, LinearLayout.LayoutParams(0, -2, 1f))

        val valueView = TextView(this@SettingsActivity).apply {
            text = value
            textSize = MarsTheme.TEXT_BODY_SP
            setTextColor(MarsTheme.TEXT_STRONG)
            setTypeface(null, Typeface.BOLD)
        }
        addView(valueView)
    }

    /**
     * Строка-переход: подпись слева, действие справа, кликабельна вся строка.
     * Раньше в настройках переходы делались кнопками во всю ширину — здесь
     * строка, чтобы вход в экран профилей не выглядел основным действием.
     */
    private fun buildNavRow(label: String, hint: String, onClick: () -> Unit): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        // Волна 36-G: единый вертикальный паддинг всех строк карточки — SPACE_LG (24dp).
        setPadding(dp(MarsTheme.SPACE_MD_DP), dp(MarsTheme.SPACE_LG_DP),
            dp(MarsTheme.SPACE_MD_DP), dp(MarsTheme.SPACE_LG_DP))
        isClickable = true
        isFocusable = true
        // Строка нажимается целиком: 43.8 dp по высоте были ниже порога 48.
        minimumHeight = dp(MarsTheme.TOUCH_TARGET_DP)
        // Отклик обязателен: строка нажимается, и без волны она читается
        // как «ключ-значение» — пользователь не понимает, что это переход.
        background = MarsTheme.button(this@SettingsActivity, Color.TRANSPARENT,
            radiusDp = MarsTheme.RADIUS_CHIP_DP)
        contentDescription = "$label. $hint"
        setOnClickListener { onClick() }

        addView(TextView(this@SettingsActivity).apply {
            text = label
            textSize = MarsTheme.TEXT_BODY_SP
            setTextColor(MarsTheme.TEXT)
        }, LinearLayout.LayoutParams(0, -2, 1f))

        // Шеврон: строка-переход должна читаться переходом, а не «ключ-значение»
        // с цветным правым текстом. Цвет подписи — акцент, иконка — приглушена.
        addView(TextView(this@SettingsActivity).apply {
            text = hint
            textSize = MarsTheme.TEXT_LABEL_SP
            setTextColor(MarsTheme.ACCENT_TEXT)
            setTypeface(null, Typeface.BOLD)
        })
        addView(ImageView(this@SettingsActivity).apply {
            setImageDrawable(ContextCompat.getDrawable(this@SettingsActivity, R.drawable.ic_arrow_forward))
            imageTintList = ColorStateList.valueOf(MarsTheme.TEXT_MUTED)
            setPadding(dp(MarsTheme.SPACE_SM_DP), 0, 0, 0)
        }, LinearLayout.LayoutParams(dp(MarsTheme.SPACE_LG_DP), dp(MarsTheme.SPACE_LG_DP)).apply { gravity = Gravity.CENTER_VERTICAL })
    }

    /**
     * Строка-переключатель: подпись и пояснение слева, компактный платформенный
     * [Switch] справа.
     *
     * Тот же каркас строки, что у [buildNavRow]/[buildInfoRow], — переключатель не должен
     * выглядеть главным действием экрана (кнопка во всю ширину для него слишком крупная).
     * Тап по всей строке переключает то же значение: это привычное поведение строк настроек.
     *
     * Почему платформенный `Switch`, а не appcompat-переключатель:
     * темы приложения наследуют `android:style/Theme.Material.NoActionBar`, то есть
     * не несут `Theme.AppCompat`. На такой теме appcompat-тумблер либо падает в
     * `ThemeEnforcement.checkAppCompatTheme`, либо создаётся с `textOn`/`textOff` = null,
     * и его `onMeasure` валится с NPE (`StaticLayout` от null `CharSequence`). Платформенный
     * `Switch` не требует AppCompat-темы; `textOn`/`textOff` задаются явно (пустыми), а
     * `showText = false` убирает подписи на дорожке — NPE-путь недостижим.
     */
    internal fun buildToggleRow(
        label: String,
        hint: String,
        checked: Boolean,
        onCheckedChange: (Boolean) -> Unit,
    ): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        // Волна 36-G: единый вертикальный паддинг всех строк карточки — SPACE_LG (24dp).
        setPadding(
            dp(MarsTheme.SPACE_MD_DP),
            dp(MarsTheme.SPACE_LG_DP),
            dp(MarsTheme.SPACE_MD_DP),
            dp(MarsTheme.SPACE_LG_DP),
        )
        isClickable = true
        // Строка целиком нажимается — 27 dp по высоте были ниже порога 48.
        minimumHeight = dp(MarsTheme.TOUCH_TARGET_DP)
        isFocusable = true
        contentDescription = "$label. $hint"

        val texts = LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.VERTICAL
        }
        val labelColor = if (checked) MarsTheme.TEXT else MarsTheme.TEXT_MUTED
        texts.addView(TextView(this@SettingsActivity).apply {
            text = label
            textSize = MarsTheme.TEXT_BODY_SP
            // Волна 36-G: выключенный тумблер — label и hint приглушены (TEXT_MUTED).
            setTextColor(labelColor)
        })
        texts.addView(TextView(this@SettingsActivity).apply {
            text = hint
            textSize = MarsTheme.TEXT_LABEL_SP
            setTextColor(MarsTheme.TEXT_MUTED)
            setPadding(0, dp(MarsTheme.SPACE_XS_DP), 0, 0)
        })
        addView(texts, LinearLayout.LayoutParams(0, -2, 1f))

        val toggle = Switch(this@SettingsActivity).apply {
            isChecked = checked
            // Волна 36-G: единые размеры тумблера для всех строк — дорожка рисуется
            // одна и та же платформенным Switch, фиксируем ширину и высоту вида явно,
            // чтобы правый край всех тумблеров лежал на одной оси.
            minimumHeight = dp(MarsTheme.TOUCH_TARGET_DP)
            minimumWidth = dp(MarsTheme.TOUCH_TARGET_DP)
            switchMinWidth = dp(MarsTheme.TOUCH_TARGET_DP)
            // Подписи на дорожке не показываем, но задаём явно: null в textOn/textOff —
            // ровно тот вход, на котором onMeasure платформенного Switch пытался бы
            // построить StaticLayout от null. Пустые строки + showText = false закрывают путь.
            textOn = ""
            textOff = ""
            showText = false
            // Палитра дизайн-системы, а не системный акцент: на тёмном экране включённое
            // состояние должно читаться тем же красным, что и остальные акценты Марса.
            thumbTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(MarsTheme.ACCENT, MarsTheme.TEXT_MUTED),
            )
            trackTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(MarsTheme.ACCENT_BG, MarsTheme.SURFACE_SUBTLE),
            )
            setOnCheckedChangeListener { _, value -> onCheckedChange(value) }
        }
        addView(toggle, LinearLayout.LayoutParams(-2, -2))
        // CompoundButton.toggle() есть только с API 33, а minSdk 28: инвертируем сами.
        setOnClickListener { toggle.isChecked = !toggle.isChecked }
    }

    /**
     * Размер локального кэша: файлы cacheDir И prefs-файлы офлайн-кэшей
     * ([SettingsCachePolicy.CACHE_PREFS_FILES]). Раньше измерялся только cacheDir,
     * а реальные офлайн-данные живут в SharedPreferences — строка показывала объём,
     * не связанный с настоящим содержимым кэшей.
     */
    private fun updateCacheSize() {
        lifecycleScope.launch(Dispatchers.IO) {
            val cacheFileSizes = runCatching {
                cacheDir.walkTopDown().filter { it.isFile }.map { it.length() }.toList()
            }.getOrDefault(emptyList())
            val prefsDir = File(applicationInfo.dataDir, SettingsCachePolicy.SHARED_PREFS_DIR)
            val prefsSizes = SettingsCachePolicy.CACHE_PREFS_FILES.map { name ->
                val file = File(prefsDir, SettingsCachePolicy.prefsFileName(name))
                if (file.isFile) runCatching { file.length() }.getOrDefault(0L) else 0L
            }
            // SQLite-база офлайн-слоя лежит в databases/, а не в shared_prefs/: без неё
            // строка «кэш» занижала бы реальный объём (очередь + копии диалогов).
            val dbDir = File(applicationInfo.dataDir, SettingsCachePolicy.DATABASES_DIR)
            val dbSizes = SettingsCachePolicy.CACHE_DB_FILES.map { name ->
                val file = File(dbDir, name)
                if (file.isFile) runCatching { file.length() }.getOrDefault(0L) else 0L
            }
            val label = SettingsCachePolicy.formatSize(
                SettingsCachePolicy.totalSizeBytes(cacheFileSizes + prefsSizes + dbSizes),
            )
            withContext(Dispatchers.Main) {
                cacheSizeText.text = label
            }
        }
    }

    /**
     * «Очистить кэш» стирает РЕАЛЬНЫЕ кэши приложения:
     *  - офлайн-копии диалогов/задач/проектов/знаний и очередь неотправленных —
     *    prefs-хранилища из [SettingsCachePolicy.CACHE_PREFS_FILES], построенные
     *    единой фабрикой [AuthExitStores.defaultStore] (очередь чистится своим
     *    ключом по контракту `PrefsPendingMessageStore`);
     *  - временные файлы cacheDir;
     *  - process-кэши: битмапы миниатюр [ImageLoader.trimMemoryCache] и разбор
     *    Markdown [MarkdownFormatter.trimCache] (восстанавливаются лениво).
     *
     * Черновики композитора и история поиска музыки — введённый пользователем
     * текст, а не кэш: они сохраняются. Credential устройства очисткой кэша не
     * стирается — единственный путь [performLogout]/[LogoutFlow].
     */
    private fun clearCache() {
        var dialog: Dialog? = null
        dialog = MarsDialog.show(this) { root ->
            root.addView(MarsDialog.header(this, "Очистка кэша", null))
            root.addView(MarsDialog.paragraph(this, "Очистить офлайн-кэш и временные файлы?"))
            root.addView(
                MarsDialog.buttonRow(
                    this,
                    MarsDialog.quietButton(this, "Отмена") { dialog?.dismiss() },
                    MarsDialog.primaryButton(this, "Очистить") {
                        dialog?.dismiss()
                        doClearCache()
                    },
                ),
            )
            emptyList()
        }
    }

    private fun doClearCache() {
        lifecycleScope.launch(Dispatchers.IO) {
            SettingsCachePolicy.CACHE_PREFS_FILES.forEach { name ->
                runCatching { AuthExitStores.defaultStore(this@SettingsActivity, name).clearAll() }
            }
            runCatching { OfflineStores.clearAll(this@SettingsActivity) }
            cacheDir.deleteRecursively()
            cacheDir.mkdirs()
            ImageLoader.trimMemoryCache()
            MarkdownFormatter.trimCache()
            withContext(Dispatchers.Main) {
                Toast.makeText(this@SettingsActivity, "Кэш очищен успешно", Toast.LENGTH_SHORT).show()
                updateCacheSize()
            }
        }
    }

    /**
     * Применяет смену маршрута перезапуском процесса.
     *
     * Почему не «на лету»: адрес захватывается репозиториями при создании (у каждого
     * экрана свой экземпляр), поэтому после переключения часть запросов ушла бы на
     * старый адрес, а часть — на новый. Перезапуск снимает вопрос целиком и заодно
     * гарантирует, что сохранённый выбор прочитан в [MarsApplication].
     */
    private fun restartForRouteChange() {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        }
        startActivity(intent)
        finishAffinity()
        Runtime.getRuntime().exit(0)
    }

    private fun checkConnection() {
        lifecycleScope.launch {
            pingStatusText.text = ConnectionStatusPolicy.PROBING
            val report = healthRepository.checkHealth(
                endpointPath = ConnectionStatusPolicy.PROBE_PATH,
            )
            pingStatusText.text = ConnectionStatusPolicy.statusText(report.status, report.latencyMs)
            val dotColor = if (ConnectionStatusPolicy.isOnline(report.status)) {
                MarsTheme.STATUS_ONLINE
            } else {
                MarsTheme.TEXT_MUTED
            }
            pingStatusDot.background = MarsTheme.statusDot(this@SettingsActivity, dotColor).background
            pingStatusText.setTextColor(dotColor)
        }
    }

    /**
     * Версия берётся из манифеста, а не из литерала: раньше строка «О приложении»
     * была захардкожена и отставала от реальной сборки (показывала v1.2.0 (12)
     * при работающей 1.4.0 (24)).
     */
    private fun appVersionLabel(): String = runCatching {
        val info = packageManager.getPackageInfo(packageName, 0)
        "Марс v${info.versionName} (${info.longVersionCode})"
    }.getOrDefault("Марс")

    private fun confirmLogout() {
        var dialog: Dialog? = null
        dialog = MarsDialog.show(this) { root ->
            root.addView(MarsDialog.header(this, "Выход", null))
            root.addView(MarsDialog.paragraph(this, "Действительно выйти из профиля Марса на этом устройстве?"))
            root.addView(
                MarsDialog.buttonRow(
                    this,
                    MarsDialog.quietButton(this, "Отмена") { dialog?.dismiss() },
                    MarsDialog.primaryButton(this, "Выйти") {
                        dialog?.dismiss()
                        performLogout()
                    },
                ),
            )
            emptyList()
        }
    }

    /**
     * Единственный путь logout (продуктовое правило: выход только из настроек).
     *
     * Порядок фиксирован контрактом [AuthExitCleanup]/[LogoutFlow]:
     *  1. локальный plaintext-cleanup синхронно ДО finish() — следующая авторизация на
     *     этом устройстве не видит данные предыдущей;
     *  2. server-side revoke best-effort через существующий контракт
     *     [ru.mars.network.repository.PairingRepository.revokeCredential]; его исход не
     *     влияет на выход — [LogoutFlow] чистит локальный credential безусловно
     *     (401/сеть не могут запереть клиента в сломанном auth-состоянии);
     *  3. переход на экран авторизации с очисткой стека (прежний контракт intent-флагов).
     */
    private fun performLogout() {
        authExitCleanup.run()
        lifecycleScope.launch {
            AuthExitStores.logoutFlow(store, MarsApi.BASE_URL).logout()
            val intent = Intent(this@SettingsActivity, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            }
            startActivity(intent)
            finish()
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
