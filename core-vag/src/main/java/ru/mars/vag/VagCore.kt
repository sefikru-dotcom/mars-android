package ru.mars.vag

import android.content.Context
import ru.mars.vag.analysis.NoopAnalysisClient
import ru.mars.vag.analysis.VagAnalysisClient
import ru.mars.vag.protocol.Kwp1281Interface
import ru.mars.vag.service.DiagnosticLogger
import ru.mars.vag.service.DtcDatabase
import ru.mars.vag.service.DtcService
import ru.mars.vag.service.FaultCodeLookup
import ru.mars.vag.service.MeasuringService
import ru.mars.vag.service.ReportService
import ru.mars.vag.usb.UsbManager

/**
 * Единственная точка сборки модуля — замена Hilt.
 *
 * В argo-unified эти объекты связывал Hilt (`@Singleton` + `@Inject constructor`
 * + `@ApplicationContext`). В mars-android DI-фреймворка нет и Application общий,
 * поэтому граф собран вручную: поля ленивые, порядок инициализации — это порядок
 * зависимостей (logger → usbManager → kwp1281 → dtcService).
 *
 * Использование (в приложении-хосте):
 * ```
 * val vag = VagCore(applicationContext)
 * vag.usbManager.findAndConnect()
 * ```
 *
 * Потокобезопасность: `by lazy` по умолчанию SYNCHRONIZED, поэтому первый доступ
 * из любого потока создаёт объект ровно один раз. [UsbManager] в своём init
 * регистрирует BroadcastReceiver'ы — создавать VagCore нужно с Application
 * context (не с Activity), иначе приёмник переживёт Activity.
 */
class VagCore(private val context: Context) {

    private val appContext: Context = context.applicationContext

    /** Лог-файл `vagdiag_log.txt` + разбор состояния подключения. */
    val logger: DiagnosticLogger by lazy { DiagnosticLogger(appContext) }

    /** USB-слой: поиск кабеля, разрешения, порт, определение метода K-line. */
    val usbManager: UsbManager by lazy { UsbManager(appContext, logger) }

    /** Протокол KWP1281 поверх [usbManager]. */
    val kwp1281: Kwp1281Interface by lazy { Kwp1281Interface(usbManager, logger) }

    /** База описаний DTC из assets/dtc_database.json. */
    val dtcDatabase: DtcDatabase by lazy { DtcDatabase(appContext) }

    /** Чтение/стирание ошибок (зависит от kwp1281 и dtcDatabase). */
    val dtcService: DtcService by lazy { DtcService(kwp1281, dtcDatabase) }

    /** Группы измерений (датчики) — аналог «Измеряемых групп» Васи. */
    val measuringService: MeasuringService by lazy { MeasuringService(kwp1281) }

    /** Локальный двуязычный справочник кодов из assets/vag_fault_code_lookup.json. */
    val faultCodeLookup: FaultCodeLookup by lazy { FaultCodeLookup(appContext) }

    /** Генерация текстовых отчётов. */
    val reportService: ReportService by lazy { ReportService(appContext) }

    /**
     * Клиент AI-разбора. По умолчанию — заглушка, которая ничего не отправляет.
     * Хост подменяет её своей реализацией:
     * `vag.analysisClient = MarsVagAnalysisClient(...)`.
     *
     * Изменяемое поле, а не lazy: реализация появляется после сборки графа.
     */
    var analysisClient: VagAnalysisClient = NoopAnalysisClient()

    /** Освободить USB-ресурсы и снять приёмники. Вызывать при выходе из экрана. */
    fun cleanup() {
        usbManager.cleanup()
    }
}
