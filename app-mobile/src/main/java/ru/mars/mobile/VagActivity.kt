package ru.mars.mobile

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import ru.mars.network.api.MarsApi
import ru.mars.network.credential.AndroidKeyStoreCredentialStore
import ru.mars.network.repository.VagReportRepository
import ru.mars.vag.VagCore
import ru.mars.vag.model.ControlModule
import ru.mars.vag.model.DtcRecord
import ru.mars.vag.model.MeasuringBlock
import ru.mars.vag.model.ScanProgress
import ru.mars.vag.model.VagPlatform
import ru.mars.vag.model.VagPlatforms
import ru.mars.vag.model.moduleNameForAddress
import ru.mars.vag.protocol.Kwp1281Constants
import ru.mars.vag.protocol.ParseResult
import ru.mars.vag.service.MeasuringFormat
import ru.mars.vag.service.MeasuringService
import ru.mars.vag.usb.KLineState
import ru.mars.vag.usb.UsbState

/**
 * Раздел «Диагностика» — чтение ошибок VAG по K-Line (KWP1281) через USB-serial
 * адаптер. Работает поверх готового модуля `:core-vag`: сборка графа — [VagCore],
 * кабель и разрешения — `UsbManager`, блоки — `Kwp1281Interface`, коды — `DtcService`.
 *
 * Экран строится ТОЛЬКО на общем каркасе разделов ([SectionScaffold]) и палитре
 * ([MarsTheme]): своего тулбара, своих цветов и своих радиусов у него нет —
 * иначе раздел выпадал бы из остальных экранов при следующей правке темы.
 *
 * Главное правило экрана: пустой результат — это НЕ «ошибок нет». Если ни один
 * блок не ответил, экран говорит именно это и просит проверить зажигание и
 * кабель, а не показывает «ошибок не обнаружено».
 */
class VagActivity : ComponentActivity() {

    companion object {
        /**
         * Публичный вход раздела: его вызывает [AppNavIntents.sectionIntent]
         * для `AppDestination.VAG`.
         */
        fun newIntent(context: Context): Intent = Intent(context, VagActivity::class.java)

        /** Предел длины идентификации блока в карточке: длинные строки не рвут ширину. */
        private const val IDENTIFICATION_MAX_CHARS = 120

        /** Пауза между циклами живого опроса датчиков. */
        private const val MEASURE_REFRESH_MS = 700L
    }

    /** Состояние экрана целиком, а не набор флагов вразнобой. */
    private enum class ScreenState {
        /** Кабель ещё не искали либо связь есть, но скана не было. */
        IDLE,

        /** Адаптера нет, разрешения нет либо попытка подключения не удалась. */
        NO_USB,

        /** Идёт скан адресов или чтение ошибок. */
        SCANNING,

        /** Скан закончился, ни один блок не ответил. */
        EMPTY,

        /** Скан закончился, блоки найдены. */
        FOUND,

        /** Связь или протокол упали — показываем причину, а не пустоту. */
        ERROR,
    }

    /** Ошибки одного блока: успешный список либо текст причины. */
    private data class ModuleFaults(
        val module: ControlModule,
        val dtcs: List<DtcRecord>,
        val error: String?,
    )

    /** Отчёт, готовый к отправке: текст для экрана + payload для сервера. */
    private data class PendingReport(
        val kind: String,
        val payload: ru.mars.network.repository.VagReportPayload,
    )

    /** Всё изменяемое состояние экрана, кроме [UsbState] (он живёт в :core-vag). */
    private data class VagUiState(
        val busy: Boolean = false,
        val scanFinished: Boolean = false,
        val scanError: String? = null,
        val connectAttempted: Boolean = false,
        val progress: ScanProgress = ScanProgress(),
        val modules: List<ControlModule> = emptyList(),
        val readings: List<ModuleFaults> = emptyList(),
        val readingLabel: String = "",
        val readingError: String? = null,
        /** Выбранный для детального чтения блок (тап по карточке). */
        val selectedModule: ControlModule? = null,
        /** Показания датчиков: блок → результаты групп. */
        val groupResults: List<MeasuringService.GroupReadResult> = emptyList(),
        /** Идёт ли сейчас опрос датчиков (live-режим). */
        val measuring: Boolean = false,
        val measuringError: String? = null,
        /** Что показать в строке состояния отправки отчёта на сервер. */
        val sendStatus: String? = null,
        val sending: Boolean = false,
    )

    /** Что делает главная кнопка прямо сейчас. */
    private enum class ActionKind { CONNECT, SCAN, BUSY }

    private lateinit var vag: VagCore

    private var usbState: UsbState = UsbState.Disconnected
    private var klineState: KLineState = KLineState.Unknown
    private var selectedPlatform: VagPlatform = VagPlatforms.GOLF_4

    private val uiFlow = MutableStateFlow(VagUiState())
    private val ui: VagUiState get() = uiFlow.value

    private lateinit var usbStatusHost: LinearLayout
    private lateinit var actionButton: Button
    private lateinit var platformRow: LinearLayout
    private val platformChips = mutableListOf<Pair<VagPlatform, TextView>>()
    private lateinit var platformCaption: TextView
    private lateinit var progressHost: LinearLayout
    private lateinit var progressLabel: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var modulesHost: LinearLayout
    private lateinit var faultButton: Button
    private lateinit var faultsHost: LinearLayout
    private lateinit var techLine: TextView
    private lateinit var measureButton: Button
    private lateinit var measureHost: LinearLayout
    private lateinit var sendButton: Button
    private lateinit var sendStatusView: TextView

    /** Отправка отчётов на сервер Марса. */
    private val reportRepository = VagReportRepository()
    private val credentialStore by lazy { AndroidKeyStoreCredentialStore(this) }

    /** Живой опрос датчиков: один job на экран, снимается при выходе. */
    private var measureJob: Job? = null

    /** Действие главной кнопки: одну и ту же кнопку переназначаем, а не пересоздаём. */
    private var primaryAction: () -> Unit = {}

    // Подписи того, что уже нарисовано: повторный render() с теми же значениями
    // не должен пересобирать вью. Иначе каждый тик прогресса скана пересоздавал
    // бы карточки — это мигание и лишние объявления TalkBack в live-region.
    private var renderedLink: String? = null
    private var renderedModules: String? = null
    private var renderedFaults: String? = null
    private var renderedMeasuring: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Application context: VagCore регистрирует USB-приёмники в init, и на
        // context Activity они пережили бы экран (см. KDoc VagCore).
        vag = VagCore(applicationContext)
        setContentView(buildView())
        observeDevice()
        render()
    }

    override fun onDestroy() {
        // Один job опроса датчиков на экран: снимаем его ПЕРВЫМ, иначе он
        // продолжает держать USB-порт, который тут же освобождает cleanup().
        measureJob?.cancel()
        measureJob = null
        // VagCore сам за собой не убирает: закрываем порт и снимаем приёмники,
        // иначе после выхода остаётся занятый USB-endpoint и висящие ресиверы.
        vag.cleanup()
        super.onDestroy()
    }

    // =====================================================================
    // Каркас и вёрстка
    // =====================================================================

    private fun buildView(): View {
        val parts = SectionScaffold.create(
            this,
            "Диагностика",
            onRefresh = { recreate() },
            bottomBar = { root -> NavBarNavigation.attach(this, root, AppDestination.VAG) },
        )
        // Спиннер шапки на этом экране не нужен: прогресс скана показан полосой
        // с подписью «Блок N из M», а не безымянным вращением.
        parts.progress.visibility = View.GONE

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(content, LinearLayout.LayoutParams(-1, -2))

        // a) Связь с адаптером: чип состояния, подсказка и кнопка действия.
        content.addView(sectionLabel("Адаптер"))
        val linkCard = card()
        usbStatusHost = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        linkCard.addView(usbStatusHost, LinearLayout.LayoutParams(-1, -2))
        actionButton = actionButton {
            primaryAction()
        }
        linkCard.addView(
            actionButton,
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(MarsTheme.SPACE_MD_DP) },
        )
        content.addView(linkCard, block())

        // b) Платформа: горизонтальный ряд чипов, выбранный — акцентный.
        content.addView(sectionLabel("Платформа"))
        platformRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        content.addView(
            HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                overScrollMode = View.OVER_SCROLL_NEVER
                addView(platformRow, LinearLayout.LayoutParams(-2, -2))
            },
            LinearLayout.LayoutParams(-1, -2),
        )
        platformCaption = TextView(this).apply {
            textSize = MarsTheme.TEXT_CAPTION_SP
            setTextColor(MarsTheme.TEXT_MUTED)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(
                0,
                dp(MarsTheme.SPACE_SM_DP),
                0,
                dp(MarsTheme.SPACE_MD_DP),
            )
        }
        content.addView(platformCaption, LinearLayout.LayoutParams(-1, -2))

        // c) Прогресс: подпись «Блок N из M — имя» + тонкая полоса (только во время работы).
        progressHost = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        progressLabel = TextView(this).apply {
            textSize = MarsTheme.TEXT_LABEL_SP
            setTextColor(MarsTheme.TEXT)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        progressHost.addView(progressLabel, LinearLayout.LayoutParams(-1, -2))
        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = false
            max = 1
            progress = 0
            contentDescription = "Прогресс сканирования блоков"
            progressTintList = ColorStateList.valueOf(MarsTheme.ACCENT)
            progressBackgroundTintList = ColorStateList.valueOf(MarsTheme.BORDER)
        }
        progressHost.addView(
            progressBar,
            LinearLayout.LayoutParams(-1, dp(MarsTheme.SPACE_XS_DP)).apply {
                topMargin = dp(MarsTheme.SPACE_SM_DP)
            },
        )
        content.addView(
            progressHost,
            LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(MarsTheme.SPACE_MD_DP) },
        )

        // d) Найденные блоки (или честная плашка «до ЭБУ не достучались»).
        modulesHost = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(modulesHost, LinearLayout.LayoutParams(-1, -2))

        // e) Ошибки: отдельная кнопка (живёт сама) и список кодов по блокам.
        faultButton = actionButton(primary = false) { startFaultRead() }.apply {
            visibility = View.GONE
        }
        content.addView(
            faultButton,
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(MarsTheme.SPACE_LG_DP) },
        )
        faultsHost = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(faultsHost, LinearLayout.LayoutParams(-1, -2))

        // e2) Датчики: живой опрос групп измерений выбранного блока.
        content.addView(
            sectionLabel("Датчики (измеряемые группы)"),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(MarsTheme.SPACE_LG_DP) },
        )
        measureButton = actionButton(primary = false) { toggleMeasuring() }.apply {
            text = "Опрос датчиков"
            visibility = View.GONE
        }
        content.addView(measureButton, LinearLayout.LayoutParams(-1, -2))
        measureHost = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(measureHost, LinearLayout.LayoutParams(-1, -2))

        // e3) Отправка отчёта на сервер: одна кнопка + строка состояния.
        content.addView(
            sectionLabel("Отчёт в Марс"),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(MarsTheme.SPACE_LG_DP) },
        )
        sendButton = actionButton(primary = false) { sendReport() }.apply {
            text = "Отправить отчёт"
            visibility = View.GONE
        }
        content.addView(sendButton, LinearLayout.LayoutParams(-1, -2))
        sendStatusView = TextView(this).apply {
            textSize = MarsTheme.TEXT_CAPTION_SP
            setTextColor(MarsTheme.TEXT_MUTED)
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            setPadding(0, dp(MarsTheme.SPACE_SM_DP), 0, 0)
        }
        content.addView(sendStatusView, LinearLayout.LayoutParams(-1, -2))

        // f) Техническая строка внизу: метод K-line и результат self-test кабеля.
        techLine = TextView(this).apply {
            textSize = MarsTheme.TEXT_CAPTION_SP
            setTextColor(MarsTheme.TEXT_MUTED)
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(MarsTheme.SPACE_LG_DP), 0, dp(MarsTheme.SPACE_SM_DP))
        }
        content.addView(techLine, LinearLayout.LayoutParams(-1, -2))

        parts.content.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        return parts.root
    }

    // =====================================================================
    // Подписки: только lifecycleScope + repeatOnLifecycle(STARTED)
    // =====================================================================

    private fun observeDevice() {
        val usbFlow = vag.usbManager.usbState
        val klineFlow = vag.usbManager.klineState
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { usbFlow.collect { usbState = it; render() } }
                launch { klineFlow.collect { klineState = it; render() } }
                launch { uiFlow.collect { render() } }
            }
        }
    }

    // =====================================================================
    // Действия
    // =====================================================================

    /** Запрос кабеля и USB-разрешения — целиком API :core-vag, без своего потока. */
    private fun connectAdapter() {
        update { it.copy(connectAttempted = true, scanError = null) }
        lifecycleScope.launch {
            // findAndConnect сам выставляет UsbState (PermissionRequired/Ready/Error)
            // и сам запрашивает системное разрешение через PendingIntent.
            withContext(Dispatchers.IO) { vag.usbManager.findAndConnect() }
        }
    }

    private fun startScan() {
        if (ui.busy) return
        if (!vag.usbManager.isReady()) {
            // Без открытого порта скан не начинается вовсе: иначе экран уходит в
            // 21 таймаут подряд и выглядит как «машина не отвечает».
            update {
                it.copy(
                    connectAttempted = true,
                    scanError = "Адаптер не подключён — сначала подключите кабель",
                )
            }
            return
        }
        val platform = selectedPlatform
        lifecycleScope.launch { runScan(platform) }
    }

    private suspend fun runScan(platform: VagPlatform) {
        val addresses = platform.scanAddresses
        update {
            it.copy(
                busy = true,
                scanFinished = false,
                scanError = null,
                modules = emptyList(),
                readings = emptyList(),
                readingError = null,
                readingLabel = "",
                progress = ScanProgress(total = addresses.size, isScanning = true),
            )
        }
        val found = mutableListOf<ControlModule>()
        var fatal: String? = null
        try {
            withContext(Dispatchers.Default) {
                addresses.forEachIndexed { index, address ->
                    val name = platform.moduleHints[address] ?: moduleNameForAddress(address)
                    update {
                        it.copy(
                            progress = it.progress.copy(
                                total = addresses.size,
                                scanned = index,
                                currentAddress = address,
                                currentName = name,
                                currentStatus = "опрос",
                                isScanning = true,
                            ),
                        )
                    }
                    // fastProbe — пока ни один блок не ответил: машина «спит» либо
                    // кабель мёртв, и добивать каждый адрес полным набором baud
                    // значит растянуть пустой скан на минуты.
                    val ok = vag.kwp1281.initModule(address, fastProbe = found.isEmpty())
                    if (!ok) {
                        vag.kwp1281.disconnect()
                        return@forEachIndexed
                    }
                    val module = ControlModule(
                        address = address,
                        name = name,
                        isPresent = true,
                        isConnected = true,
                        identification = readIdentification(),
                    )
                    found += module
                    update { it.copy(modules = found.toList()) }
                    vag.kwp1281.disconnect()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            fatal = e.message ?: "Сбой связи с адаптером"
        }
        // Ни один блок не ответил и метод управления линией не подтверждён — это
        // диагноз кабеля/подключения, а не «в машине нет ошибок».
        if (found.isEmpty() && fatal == null && vag.usbManager.getKLineMethod() == null) {
            fatal = "Кабель не реагирует на управление K-line — проверьте подключение к разъёму"
        }
        val error = fatal
        update {
            it.copy(
                busy = false,
                scanFinished = error == null,
                scanError = error,
                modules = found.toList(),
                progress = it.progress.copy(
                    scanned = addresses.size,
                    currentAddress = 0,
                    currentName = "",
                    currentStatus = "",
                    isScanning = false,
                ),
            )
        }
    }

    private fun startFaultRead() {
        val modules = ui.modules
        if (modules.isEmpty() || ui.busy) return
        if (!vag.usbManager.isReady()) {
            update { it.copy(readingError = "Адаптер отключён — ошибки не прочитать") }
            return
        }
        lifecycleScope.launch { runFaultRead(modules) }
    }

    private suspend fun runFaultRead(modules: List<ControlModule>) {
        update {
            it.copy(
                busy = true,
                readings = emptyList(),
                readingError = null,
                readingLabel = "Считываю ошибки…",
            )
        }
        var fatal: String? = null
        try {
            withContext(Dispatchers.Default) {
                modules.forEachIndexed { index, module ->
                    update {
                        it.copy(
                            readingLabel = "Читаю ошибки: ${addressLabel(module.address)} " +
                                "${module.name} (${index + 1} из ${modules.size})",
                        )
                    }
                    val ok = vag.kwp1281.initModule(module.address)
                    if (!ok) {
                        appendReading(
                            ModuleFaults(
                                module,
                                emptyList(),
                                "Блок не ответил на повторное подключение",
                            ),
                        )
                        return@forEachIndexed
                    }
                    val result = vag.dtcService.readFaults()
                    vag.kwp1281.disconnect()
                    val faults = result.getOrNull()
                    appendReading(
                        ModuleFaults(
                            module = module,
                            dtcs = faults.orEmpty(),
                            error = if (faults == null) {
                                result.exceptionOrNull()?.message
                                    ?.takeIf { it.isNotBlank() }
                                    ?: "Не удалось прочитать ошибки"
                            } else {
                                null
                            },
                        ),
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            fatal = e.message ?: "Сбой чтения ошибок"
        }
        val error = fatal
        update { it.copy(busy = false, readingLabel = "", readingError = error) }
    }

    private fun appendReading(entry: ModuleFaults) {
        update { it.copy(readings = it.readings + entry) }
    }

    // =====================================================================
    // Выбор блока, датчики, отправка отчёта
    // =====================================================================

    /** Тап по карточке: блок становится текущим для ошибок и датчиков. */
    private fun selectModule(module: ControlModule) {
        val already = ui.selectedModule?.address == module.address
        update {
            it.copy(
                selectedModule = if (already) null else module,
                groupResults = emptyList(),
                measuringError = null,
            )
        }
    }

    /**
     * Старт/остановка живого опроса датчиков выбранного блока.
     *
     * Опрос идёт ЦИКЛАМИ по общим группам: каждые ~700 мс читается пачка
     * групп, экран обновляется. Один job на экран — повторное нажатие его
     * снимает, выход с экрана тоже (см. onDestroy).
     */
    private fun toggleMeasuring() {
        val module = ui.selectedModule
        if (measureJob?.isActive == true) {
            stopMeasuring()
            return
        }
        if (module == null) {
            update { it.copy(measuringError = "Сначала выберите блок тапом по карточке") }
            return
        }
        if (!vag.usbManager.isReady()) {
            update { it.copy(measuringError = "Адаптер отключён — датчики не прочитать") }
            return
        }
        measureJob = lifecycleScope.launch { runMeasuring(module) }
    }

    private fun stopMeasuring() {
        measureJob?.cancel()
        measureJob = null
        update { it.copy(measuring = false, measuringError = null) }
    }

    private suspend fun runMeasuring(module: ControlModule) {
        update {
            it.copy(
                measuring = true,
                measuringError = null,
                groupResults = emptyList(),
            )
        }
        try {
            val connected = withContext(Dispatchers.Default) {
                vag.kwp1281.initModule(module.address)
            }
            if (!connected) {
                update {
                    it.copy(
                        measuring = false,
                        measuringError = "Блок ${module.name} не ответил на подключение",
                    )
                }
                return
            }
            while (currentCoroutineContext().isActive) {
                val results = withContext(Dispatchers.Default) {
                    vag.measuringService.readGroups(MeasuringService.COMMON_GROUPS)
                }
                update { it.copy(groupResults = results) }
                delay(MEASURE_REFRESH_MS)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            update {
                it.copy(
                    measuring = false,
                    measuringError = e.message ?: "Сбой опроса датчиков",
                )
            }
        } finally {
            // Отключаемся от блока, но экран не гасим: если опрос остановлен
            // пользователем, состояние уже выставлено в stopMeasuring().
            withContext(Dispatchers.Default) {
                runCatching { vag.kwp1281.disconnect() }
            }
            update { it.copy(measuring = false) }
        }
    }

    /**
     * Отправка отчёта на сервер Марса.
     *
     * Отчёт собирается из того, что уже прочитано: скан, ошибки, датчики.
     * Приоритет — ошибки (если читались), иначе скан, иначе датчики.
     * Сбой отправки НЕ теряет данные: экран говорит «не отправлено».
     */
    private fun sendReport() {
        if (ui.sending) return
        lifecycleScope.launch { runSendReport() }
    }

    private suspend fun runSendReport() {
        val model = ui
        val credential = runCatching { credentialStore.read() }.getOrNull()
        if (credential == null) {
            update { it.copy(sendStatus = "Нет доступа к серверу: приложение не авторизовано") }
            return
        }
        val payload = buildReportPayload(model)
        if (payload == null) {
            update { it.copy(sendStatus = "Пока нечего отправлять: сделайте скан или прочитайте ошибки") }
            return
        }
        update { it.copy(sending = true, sendStatus = "Отправляю отчёт…") }
        val result = reportRepository.sendReport(
            baseUrl = MarsApi.BASE_URL,
            credential = credential,
            payload = payload,
        )
        update {
            it.copy(
                sending = false,
                sendStatus = result.fold(
                    onSuccess = { id -> "Отчёт принят сервером · id $id" },
                    onFailure = { e ->
                        "Отчёт НЕ отправлен: ${e.message ?: "сеть недоступна"}. " +
                            "Данные остались в приложении."
                    },
                ),
            )
        }
    }

    /** Что именно отправить — по фактически имеющимся данным. */
    private fun buildReportPayload(model: VagUiState): ru.mars.network.repository.VagReportPayload? {
        val platformName = selectedPlatform.name
        val carInfo = "VW Golf 4 (1998, 1.8 20V AGN)"
        val method = vag.usbManager.getKLineMethod()
        val version = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull().orEmpty()
        val device = "${Build.MANUFACTURER} ${Build.MODEL}"
        val stamp = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US)
            .format(java.util.Date())

        val groupBlocks = model.groupResults.mapNotNull {
            (it as? MeasuringService.GroupReadResult.Ok)?.block
        }

        return when {
            model.readings.isNotEmpty() -> VagReportComposer.forFaults(
                platformName = platformName,
                carInfo = carInfo,
                entries = model.readings.map {
                    VagReportComposer.FaultEntry(it.module, it.dtcs, it.error)
                },
                appVersion = version,
                deviceModel = device,
                generatedAt = stamp,
                readError = model.readingError,
            )
            model.modules.isNotEmpty() || model.scanFinished -> VagReportComposer.forScan(
                platformName = platformName,
                carInfo = carInfo,
                modules = model.modules,
                klineMethod = method,
                scanError = model.scanError,
                appVersion = version,
                deviceModel = device,
                generatedAt = stamp,
            )
            groupBlocks.isNotEmpty() -> VagReportComposer.forGroup(
                platformName = platformName,
                carInfo = carInfo,
                block = groupBlocks.first(),
                appVersion = version,
                deviceModel = device,
                generatedAt = stamp,
            )
            else -> null
        }
    }

    /** Отрисовка показаний датчиков: группа → строки значений. */
    private fun renderMeasuring() {
        val model = ui
        val selected = model.selectedModule
        measureButton.visibility = if (selected == null) View.GONE else View.VISIBLE
        measureButton.text = when {
            model.measuring -> "Остановить опрос"
            else -> "Опрос датчиков"
        }
        measureButton.isEnabled = !model.busy

        val signature = buildString {
            append(selected?.address).append('|').append(model.measuring).append('|')
            append(model.measuringError).append('|')
            model.groupResults.forEach { result ->
                when (result) {
                    is MeasuringService.GroupReadResult.Ok ->
                        append(result.block.groupNumber).append(':')
                            .append(MeasuringFormat.lines(result.block).joinToString(",")).append(';')
                    is MeasuringService.GroupReadResult.Failed ->
                        append(result.group).append("!:").append(result.reason).append(';')
                }
            }
        }
        if (signature == renderedMeasuring) return
        renderedMeasuring = signature

        measureHost.removeAllViews()
        val error = model.measuringError
        if (error != null) {
            measureHost.addView(
                mutedLine(error),
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(MarsTheme.SPACE_SM_DP) },
            )
        }
        if (model.groupResults.isEmpty()) {
            if (selected != null && error == null) {
                measureHost.addView(
                    mutedLine(
                        if (model.measuring) "Читаю группы…"
                        else "Выберите «Опрос датчиков», чтобы видеть показания в реальном времени"
                    ),
                    LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(MarsTheme.SPACE_SM_DP) },
                )
            }
            return
        }
        model.groupResults.forEachIndexed { index, result ->
            val card = when (result) {
                is MeasuringService.GroupReadResult.Ok -> groupCard(result.block)
                is MeasuringService.GroupReadResult.Failed -> errorCard(
                    "Группа ${result.group}",
                    result.reason,
                )
            }
            measureHost.addView(
                card,
                LinearLayout.LayoutParams(-1, -2).apply {
                    if (index > 0) topMargin = dp(MarsTheme.SPACE_SM_DP)
                },
            )
        }
    }

    /** Карточка группы: номер и строки значений. */
    private fun groupCard(block: MeasuringBlock): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = MarsTheme.card(
                this@VagActivity,
                MarsTheme.SURFACE_CARD,
                MarsTheme.RADIUS_CARD_DP,
            )
            setPadding(
                dp(MarsTheme.SPACE_MD_DP),
                dp(MarsTheme.SPACE_SM_DP),
                dp(MarsTheme.SPACE_MD_DP),
                dp(MarsTheme.SPACE_SM_DP),
            )
        }
        box.addView(
            TextView(this).apply {
                text = "Группа ${block.groupNumber}"
                textSize = MarsTheme.TEXT_LABEL_SP
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(MarsTheme.ACCENT_TEXT)
            },
            LinearLayout.LayoutParams(-1, -2),
        )
        if (block.values.isEmpty()) {
            box.addView(
                mutedLine("Блок вернул пустой ответ"),
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(MarsTheme.SPACE_XS_DP) },
            )
        } else {
            block.values.forEachIndexed { index, value ->
                box.addView(
                    TextView(this).apply {
                        text = MeasuringFormat.line(value)
                        textSize = MarsTheme.TEXT_BODY_SP
                        typeface = Typeface.MONOSPACE
                        setTextColor(MarsTheme.TEXT_EM)
                    },
                    LinearLayout.LayoutParams(-1, -2).apply {
                        topMargin = dp(if (index == 0) MarsTheme.SPACE_XS_DP else MarsTheme.SPACE_XS_DP / 2)
                    },
                )
            }
        }
        return box
    }

    private fun renderSendBlock() {
        val model = ui
        val hasSomething = model.readings.isNotEmpty() || model.modules.isNotEmpty() ||
            model.scanFinished || model.groupResults.isNotEmpty()
        sendButton.visibility = if (hasSomething) View.VISIBLE else View.GONE
        sendButton.isEnabled = !model.sending
        sendButton.text = if (model.sending) "Отправляю…" else "Отправить отчёт"
        sendStatusView.text = model.sendStatus.orEmpty()
        sendStatusView.setTextColor(
            if (model.sendStatus?.contains("НЕ отправлен") == true) MarsTheme.STATUS_WARNING
            else MarsTheme.TEXT_MUTED
        )
    }

    /**
     * Идентификация блока: сначала блок, который ЭБУ прислал САМ сразу после
     * handshake (часть модулей KWP1281 выталкивает ID не дожидаясь CONNECT),
     * иначе — ответ на запрос CONNECT. Нечитаемые байты → просто нет подписи.
     */
    private suspend fun readIdentification(): String? {
        val kwp = vag.kwp1281
        val early = kwp.takePendingIdBlock()?.let { kwp.parseResponse(it) }
        val payload = if (early is ParseResult.Data && early.payload.isNotEmpty()) {
            early.payload
        } else {
            (kwp.sendBlock(Kwp1281Constants.Kwp1281Titles.CONNECT) as? ParseResult.Data)?.payload
        }
        return decodeIdentification(payload)
    }

    private fun decodeIdentification(payload: ByteArray?): String? {
        if (payload == null || payload.isEmpty()) return null
        val text = buildString {
            payload.forEach { byte ->
                val code = byte.toInt() and 0xFF
                append(if (code in 0x20..0x7E) code.toChar() else ' ')
            }
        }
        val cleaned = text.split(' ').filter { it.isNotBlank() }.joinToString(" ")
        return cleaned.takeIf { it.isNotEmpty() }?.take(IDENTIFICATION_MAX_CHARS)
    }

    // =====================================================================
    // Отрисовка: один вход render(), остальное — его части
    // =====================================================================

    private fun render() {
        if (!::usbStatusHost.isInitialized) return
        val usb = usbState
        val state = screenState(usb, ui)
        renderLink(usb, state)
        renderPlatforms()
        renderProgress()
        renderModules(state)
        renderFaults()
        renderMeasuring()
        renderSendBlock()
        renderTechLine()
    }

    /** Состояние экрана — чистый вывод из USB-состояния и состояния скана. */
    private fun screenState(usb: UsbState, model: VagUiState): ScreenState = when {
        model.busy -> ScreenState.SCANNING
        model.modules.isNotEmpty() -> ScreenState.FOUND
        model.scanFinished -> ScreenState.EMPTY
        model.scanError != null || usb is UsbState.Error -> ScreenState.ERROR
        usb.isReady -> ScreenState.IDLE
        model.connectAttempted -> ScreenState.NO_USB
        else -> ScreenState.IDLE
    }

    private fun renderLink(usb: UsbState, state: ScreenState) {
        val hint = when (usb) {
            is UsbState.Error -> usb.message
            UsbState.PermissionRequired -> "Подтвердите доступ к USB-устройству в системном окне."
            UsbState.Disconnected -> if (state == ScreenState.NO_USB) {
                "Кабель не найден. Проверьте OTG-переходник и разъём OBD-II."
            } else {
                "Кабель VAG KKL через OTG, зажигание включено."
            }
            UsbState.Connecting -> "Устанавливаю связь с портом…"
            else -> null
        }
        val scanning = state == ScreenState.SCANNING
        val chip = when (usb) {
            is UsbState.Ready, is UsbState.ConnectedToModule -> StatusChip(
                MarsTheme.ACCENT_BG,
                MarsTheme.ACCENT_TEXT,
                MarsTheme.ACCENT_BORDER,
                "Адаптер: ${vag.usbManager.getChipType() ?: "подключён"}",
            )
            UsbState.Connecting -> StatusChip(
                MarsTheme.SURFACE_SUBTLE,
                MarsTheme.TEXT,
                MarsTheme.BORDER_MUTED,
                "Адаптер: подключение…",
            )
            UsbState.PermissionRequired -> StatusChip(
                MarsTheme.ACCENT_BG,
                MarsTheme.ACCENT_TEXT,
                MarsTheme.ACCENT_BORDER,
                "Адаптер: нужно разрешение USB",
            )
            is UsbState.Error -> StatusChip(
                MarsTheme.ACCENT_BG,
                MarsTheme.ACCENT_TEXT,
                MarsTheme.ACCENT_BORDER,
                "Адаптер: ошибка",
            )
            UsbState.Disconnected -> StatusChip(
                MarsTheme.SURFACE_SUBTLE,
                MarsTheme.TEXT_MUTED,
                MarsTheme.BORDER_MUTED,
                "Адаптер: не подключён",
            )
        }

        // Кнопка переназначается всегда (это дёшево и не пересобирает вью),
        // а чип и подсказка перерисовываются только при реальном изменении.
        when {
            scanning -> setPrimaryAction("Идёт сканирование…", enabled = false, ActionKind.BUSY)
            usb.isReady -> setPrimaryAction("Сканировать блоки", enabled = true, ActionKind.SCAN)
            else -> setPrimaryAction(
                if (usb is UsbState.Connecting) "Подключение…" else "Подключить адаптер",
                enabled = usb !is UsbState.Connecting,
                kind = ActionKind.CONNECT,
            )
        }

        val signature = "${chip.bg}|${chip.fg}|${chip.border}|${chip.label}|$hint"
        if (signature == renderedLink) return
        renderedLink = signature

        usbStatusHost.removeAllViews()
        usbStatusHost.addView(statusChip(chip), LinearLayout.LayoutParams(-2, -2))
        if (hint != null) {
            usbStatusHost.addView(
                mutedLine(hint),
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(MarsTheme.SPACE_SM_DP) },
            )
        }
    }

    private fun setPrimaryAction(label: String, enabled: Boolean, kind: ActionKind) {
        actionButton.text = label
        actionButton.isEnabled = enabled
        actionButton.alpha = if (enabled) 1f else 0.45f
        primaryAction = when (kind) {
            ActionKind.CONNECT -> ({ connectAdapter() })
            ActionKind.SCAN -> ({ startScan() })
            ActionKind.BUSY -> ({})
        }
    }

    /**
     * Чипы платформ строятся ОДИН раз, при выборе — только перекрашиваются:
     * пересборка ряда сбрасывала бы прокрутку горизонтального списка.
     */
    private fun renderPlatforms() {
        if (platformChips.isEmpty()) {
            VagPlatforms.ALL.forEachIndexed { index, platform ->
                val chip = MarsDialog.pill(this, platform.name) {
                    if (uiFlow.value.busy || platform.id == selectedPlatform.id) return@pill
                    selectedPlatform = platform
                    applyPlatformSelection()
                }
                chip.setPadding(
                    dp(MarsTheme.SPACE_MD_DP),
                    dp(MarsTheme.SPACE_SM_DP),
                    dp(MarsTheme.SPACE_MD_DP),
                    dp(MarsTheme.SPACE_SM_DP),
                )
                platformRow.addView(
                    chip,
                    LinearLayout.LayoutParams(-2, -2).apply {
                        if (index > 0) marginStart = dp(MarsTheme.SPACE_SM_DP)
                    },
                )
                platformChips += platform to chip
            }
        }
        applyPlatformSelection()
    }

    /** Выбранный чип — ACCENT_BG/ACCENT_BORDER, остальные — SURFACE/BORDER. */
    private fun applyPlatformSelection() {
        platformChips.forEach { (platform, chip) ->
            val selected = platform.id == selectedPlatform.id
            chip.setTextColor(if (selected) MarsTheme.ACCENT_TEXT else MarsTheme.TEXT_MUTED)
            chip.background = MarsTheme.pill(
                this,
                if (selected) MarsTheme.ACCENT_BG else MarsTheme.SURFACE,
                if (selected) MarsTheme.ACCENT_BORDER else MarsTheme.BORDER,
            )
        }
        platformCaption.text = "${selectedPlatform.years} · ${selectedPlatform.description}"
    }

    private fun renderProgress() {
        val model = ui
        progressHost.visibility = if (model.busy) View.VISIBLE else View.GONE
        if (!model.busy) return
        // Чтение ошибок идёт по НАЙДЕННЫМ блокам, а не по адресам платформы:
        // полоса прогресса скана в этот момент смысла не имеет — только подпись.
        val reading = model.readingLabel.isNotBlank()
        progressBar.visibility = if (reading) View.GONE else View.VISIBLE
        if (reading) {
            progressLabel.text = model.readingLabel
            return
        }
        val total = model.progress.total.coerceAtLeast(1)
        val position = (model.progress.scanned + 1).coerceAtMost(total)
        progressLabel.text = "Блок $position из $total — ${model.progress.currentName.ifBlank { "…" }}"
        progressBar.max = total
        progressBar.progress = model.progress.scanned.coerceIn(0, total)
    }

    private fun renderModules(state: ScreenState) {
        val model = ui
        val scanError = model.scanError
        val signature = buildString {
            append(state.name).append('|').append(model.busy).append('|')
            append(model.scanFinished).append('|').append(scanError).append('|')
            model.modules.forEach { append(it.address).append(':').append(it.identification).append(';') }
        }
        if (signature == renderedModules) return
        renderedModules = signature

        modulesHost.removeAllViews()
        if (model.modules.isEmpty()) {
            when {
                state == ScreenState.ERROR && scanError != null ->
                    modulesHost.addView(errorCard("Скан не запустился", scanError))
                model.scanFinished && !model.busy -> modulesHost.addView(noResponseCard())
                else -> Unit
            }
            return
        }
        modulesHost.addView(sectionLabel("Найдено блоков: ${model.modules.size}"))
        model.modules.forEachIndexed { index, module ->
            modulesHost.addView(
                moduleCard(module),
                LinearLayout.LayoutParams(-1, -2).apply {
                    if (index > 0) topMargin = dp(MarsTheme.SPACE_SM_DP)
                },
            )
        }
        if (scanError != null) {
            modulesHost.addView(
                mutedLine(scanError),
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(MarsTheme.SPACE_SM_DP) },
            )
        }
    }

    private fun renderFaults() {
        val model = ui
        // Кнопка активна, когда есть хотя бы один найденный блок и ничего не идёт.
        faultButton.visibility = if (model.modules.isEmpty()) View.GONE else View.VISIBLE
        val reading = model.busy && model.readingLabel.isNotBlank()
        faultButton.text = if (reading) "Считываю ошибки…" else "Считать ошибки"
        val enabled = !model.busy && model.modules.isNotEmpty()
        faultButton.isEnabled = enabled
        faultButton.alpha = if (enabled) 1f else 0.45f

        val signature = buildString {
            append(model.readingError).append('|')
            model.readings.forEach { entry ->
                append(entry.module.address).append(':').append(entry.error).append(':')
                entry.dtcs.forEach { dtc -> append(dtc.code).append('/').append(dtc.status).append(',') }
                append(';')
            }
        }
        if (signature == renderedFaults) return
        renderedFaults = signature

        faultsHost.removeAllViews()
        val readingError = model.readingError
        if (readingError != null) {
            faultsHost.addView(
                mutedLine(readingError),
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(MarsTheme.SPACE_SM_DP) },
            )
        }
        if (model.readings.isEmpty()) return
        faultsHost.addView(
            sectionLabel("Ошибки"),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(MarsTheme.SPACE_SM_DP) },
        )
        model.readings.forEachIndexed { index, entry ->
            faultsHost.addView(
                moduleHeader(entry.module),
                LinearLayout.LayoutParams(-1, -2).apply {
                    topMargin = dp(
                        if (index == 0) MarsTheme.SPACE_XS_DP else MarsTheme.SPACE_MD_DP,
                    )
                },
            )
            val rowTop = dp(MarsTheme.SPACE_XS_DP)
            when {
                entry.error != null -> faultsHost.addView(
                    mutedLine(entry.error),
                    LinearLayout.LayoutParams(-1, -2).apply { topMargin = rowTop },
                )
                entry.dtcs.isEmpty() -> faultsHost.addView(
                    mutedLine("Ошибок нет в памяти этого блока"),
                    LinearLayout.LayoutParams(-1, -2).apply { topMargin = rowTop },
                )
                else -> entry.dtcs.forEachIndexed { dtcIndex, dtc ->
                    faultsHost.addView(
                        dtcRow(dtc),
                        LinearLayout.LayoutParams(-1, -2).apply {
                            topMargin = if (dtcIndex == 0) rowTop else dp(MarsTheme.SPACE_XS_DP)
                        },
                    )
                }
            }
        }
    }

    private fun renderTechLine() {
        val method = vag.usbManager.getKLineMethod()
        val verified = vag.usbManager.isKLineMethodVerified()
        val methodText = when {
            method == null -> "K-line: метод не определён"
            verified -> "K-line: $method · self-test пройден"
            else -> "K-line: $method · self-test не подтверждён"
        }
        val detail = when (val kline = klineState) {
            is KLineState.Failed -> " · ${kline.reason}"
            is KLineState.MethodFound -> if (kline.verified) "" else " · ${kline.method} без проверки"
            KLineState.Testing -> " · проверка кабеля…"
            KLineState.Active -> " · ЭБУ на связи"
            else -> ""
        }
        val chip = vag.usbManager.getChipType()?.let { " · $it" } ?: ""
        techLine.text = methodText + detail + chip
    }

    // =====================================================================
    // Строительные блоки (только токены MarsTheme)
    // =====================================================================

    private data class StatusChip(val bg: Int, val fg: Int, val border: Int, val label: String)

    private fun dp(value: Int): Int = MarsTheme.dp(this, value)

    private fun sectionLabel(title: String): TextView = TextView(this).apply {
        text = title
        textSize = MarsTheme.TEXT_LABEL_SP
        setTextColor(MarsTheme.TEXT_MUTED)
        typeface = Typeface.DEFAULT_BOLD
        letterSpacing = 0.04f
        setPadding(0, dp(MarsTheme.SPACE_SM_DP), 0, dp(MarsTheme.SPACE_SM_DP))
    }

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = MarsTheme.card(
            this@VagActivity,
            MarsTheme.SURFACE,
            MarsTheme.RADIUS_PANEL_DP,
        )
        val pad = dp(MarsTheme.SPACE_LG_DP)
        setPadding(pad, pad, pad, pad)
    }

    private fun block() = LinearLayout.LayoutParams(-1, -2).apply {
        bottomMargin = dp(MarsTheme.SPACE_LG_DP)
    }

    private fun statusChip(chip: StatusChip): TextView = TextView(this).apply {
        text = chip.label
        textSize = MarsTheme.TEXT_LABEL_SP
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        setTextColor(chip.fg)
        background = MarsTheme.pill(this@VagActivity, chip.bg, chip.border)
        setPadding(
            dp(MarsTheme.SPACE_MD_DP),
            dp(MarsTheme.SPACE_SM_DP),
            dp(MarsTheme.SPACE_MD_DP),
            dp(MarsTheme.SPACE_SM_DP),
        )
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }

    private fun mutedLine(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = MarsTheme.TEXT_LABEL_SP
        setTextColor(MarsTheme.TEXT_MUTED)
        maxLines = 3
        ellipsize = TextUtils.TruncateAt.END
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }

    /**
     * Кнопка раздела: акцентная (главная) либо тихая (вторичное действие).
     * Высота — не меньше [MarsTheme.TOUCH_TARGET_DP]: палец не должен промахиваться.
     */
    private fun actionButton(primary: Boolean = true, onClick: () -> Unit): Button = Button(this).apply {
        isAllCaps = false
        textSize = MarsTheme.TEXT_BODY_SP
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        setTextColor(if (primary) MarsTheme.TEXT_STRONG else MarsTheme.TEXT)
        background = MarsTheme.button(
            this@VagActivity,
            if (primary) MarsTheme.ACCENT else MarsTheme.SURFACE,
            radiusDp = MarsTheme.RADIUS_CARD_DP,
            strokeColor = if (primary) 0 else MarsTheme.BORDER,
        )
        stateListAnimator = null
        minWidth = 0
        minimumWidth = 0
        minHeight = dp(MarsTheme.TOUCH_TARGET_DP)
        minimumHeight = dp(MarsTheme.TOUCH_TARGET_DP)
        setPadding(
            dp(MarsTheme.SPACE_LG_DP),
            dp(MarsTheme.SPACE_MD_DP),
            dp(MarsTheme.SPACE_LG_DP),
            dp(MarsTheme.SPACE_MD_DP),
        )
        isFocusable = true
        setOnClickListener { onClick() }
    }

    /** Карточка найденного блока: адрес в hex, имя, идентификация (если ЭБУ её дал). */
    private fun moduleCard(module: ControlModule): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val selected = ui.selectedModule?.address == module.address
            background = MarsTheme.card(
                this@VagActivity,
                if (selected) MarsTheme.ACCENT_BG else MarsTheme.SURFACE_CARD,
                MarsTheme.RADIUS_CARD_DP,
                if (selected) MarsTheme.ACCENT_BORDER else MarsTheme.BORDER,
            )
            setPadding(
                dp(MarsTheme.SPACE_LG_DP),
                dp(MarsTheme.SPACE_MD_DP),
                dp(MarsTheme.SPACE_LG_DP),
                dp(MarsTheme.SPACE_MD_DP),
            )
            // Тап по карточке выбирает блок: с ним работают ошибки и датчики.
            isClickable = true
            isFocusable = true
            contentDescription = "Выбрать блок ${module.name}"
            setOnClickListener { selectModule(module) }
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        row.addView(
            TextView(this).apply {
                text = addressLabel(module.address)
                textSize = MarsTheme.TEXT_LABEL_SP
                typeface = Typeface.MONOSPACE
                setTextColor(MarsTheme.ACCENT_TEXT)
            },
            LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(MarsTheme.SPACE_MD_DP) },
        )
        row.addView(
            TextView(this).apply {
                text = module.name
                textSize = MarsTheme.TEXT_BODY_SP
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(MarsTheme.TEXT_STRONG)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            },
            LinearLayout.LayoutParams(0, -2, 1f),
        )
        box.addView(row, LinearLayout.LayoutParams(-1, -2))

        val identification = module.identification
        if (!identification.isNullOrBlank()) {
            box.addView(
                TextView(this).apply {
                    text = identification
                    textSize = MarsTheme.TEXT_CAPTION_SP
                    typeface = Typeface.MONOSPACE
                    setTextColor(MarsTheme.TEXT_MUTED)
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                },
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(MarsTheme.SPACE_XS_DP) },
            )
        }
        return box
    }

    private fun moduleHeader(module: ControlModule): TextView = TextView(this).apply {
        text = "${addressLabel(module.address)} · ${module.name}"
        textSize = MarsTheme.TEXT_LABEL_SP
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(MarsTheme.TEXT_STRONG)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }

    /** Строка DTC: код (VAG + OBD), описание, статус. */
    private fun dtcRow(dtc: DtcRecord): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = MarsTheme.card(
                this@VagActivity,
                MarsTheme.SURFACE_CARD,
                MarsTheme.RADIUS_CARD_DP,
            )
            setPadding(
                dp(MarsTheme.SPACE_MD_DP),
                dp(MarsTheme.SPACE_SM_DP),
                dp(MarsTheme.SPACE_MD_DP),
                dp(MarsTheme.SPACE_SM_DP),
            )
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val obd = dtc.obdCode?.takeIf { it.isNotBlank() }
        row.addView(
            TextView(this).apply {
                text = if (obd != null) "${dtc.vagCode} · $obd" else dtc.vagCode
                textSize = MarsTheme.TEXT_LABEL_SP
                typeface = Typeface.MONOSPACE
                setTextColor(if (dtc.isActive) MarsTheme.ACCENT_TEXT else MarsTheme.TEXT)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            },
            LinearLayout.LayoutParams(0, -2, 1f),
        )
        row.addView(
            TextView(this).apply {
                text = statusLabel(dtc)
                textSize = MarsTheme.TEXT_CAPTION_SP
                setTextColor(
                    when {
                        dtc.isActive -> MarsTheme.ACCENT_TEXT
                        dtc.isSporadic -> MarsTheme.STATUS_WARNING
                        else -> MarsTheme.TEXT_MUTED
                    },
                )
                maxLines = 1
            },
            LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(MarsTheme.SPACE_SM_DP) },
        )
        box.addView(row, LinearLayout.LayoutParams(-1, -2))

        val description = dtc.description?.takeIf { it.isNotBlank() }
        box.addView(
            TextView(this).apply {
                text = description ?: "Описание не найдено"
                textSize = MarsTheme.TEXT_LABEL_SP
                setTextColor(if (description != null) MarsTheme.TEXT_EM else MarsTheme.TEXT_MUTED)
                maxLines = 3
                ellipsize = TextUtils.TruncateAt.END
            },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(MarsTheme.SPACE_XS_DP) },
        )
        return box
    }

    private fun statusLabel(dtc: DtcRecord): String = when {
        dtc.isActive && dtc.isSporadic -> "Активная/спорадическая"
        dtc.isActive -> "Активная"
        dtc.isSporadic -> "Спорадическая"
        else -> "Пассивная"
    }

    /**
     * Честный пустой результат: ни один блок не ответил — это НЕ «ошибок нет».
     * Плашка акцентная (ACCENT_BG): вывод важный, тихой серой подписью его не
     * прочитают.
     */
    private fun noResponseCard(): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = MarsTheme.card(
                this@VagActivity,
                MarsTheme.ACCENT_BG,
                MarsTheme.RADIUS_CARD_DP,
                MarsTheme.ACCENT_BORDER,
            )
            setPadding(
                dp(MarsTheme.SPACE_LG_DP),
                dp(MarsTheme.SPACE_MD_DP),
                dp(MarsTheme.SPACE_LG_DP),
                dp(MarsTheme.SPACE_MD_DP),
            )
        }
        box.addView(
            TextView(this).apply {
                text = "До ЭБУ не достучались — это не значит, что ошибок нет"
                textSize = MarsTheme.TEXT_BODY_SP
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(MarsTheme.TEXT_STRONG)
                maxLines = 3
                accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            },
            LinearLayout.LayoutParams(-1, -2),
        )
        box.addView(
            TextView(this).apply {
                text = "Проверьте зажигание (включено), кабель в разъёме OBD-II " +
                    "и OTG-переходник в телефоне."
                textSize = MarsTheme.TEXT_LABEL_SP
                setTextColor(MarsTheme.TEXT_MUTED)
                maxLines = 3
                ellipsize = TextUtils.TruncateAt.END
            },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(MarsTheme.SPACE_SM_DP) },
        )
        return box
    }

    private fun errorCard(title: String, message: String): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = MarsTheme.card(
                this@VagActivity,
                MarsTheme.SURFACE,
                MarsTheme.RADIUS_CARD_DP,
            )
            setPadding(
                dp(MarsTheme.SPACE_LG_DP),
                dp(MarsTheme.SPACE_MD_DP),
                dp(MarsTheme.SPACE_LG_DP),
                dp(MarsTheme.SPACE_MD_DP),
            )
        }
        box.addView(
            TextView(this).apply {
                text = title
                textSize = MarsTheme.TEXT_LABEL_SP
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(MarsTheme.TEXT_STRONG)
            },
            LinearLayout.LayoutParams(-1, -2),
        )
        box.addView(
            mutedLine(message),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(MarsTheme.SPACE_XS_DP) },
        )
        return box
    }

    private fun addressLabel(address: Int): String = "0x%02X".format(address)

    private fun update(block: (VagUiState) -> VagUiState) {
        uiFlow.value = block(uiFlow.value)
    }
}
