package ru.mars.mobile

import ru.mars.network.repository.VagDtcPayload
import ru.mars.network.repository.VagGroupPayload
import ru.mars.network.repository.VagModulePayload
import ru.mars.network.repository.VagReportPayload
import ru.mars.vag.model.ControlModule
import ru.mars.vag.model.DtcRecord
import ru.mars.vag.model.MeasuringBlock
import ru.mars.vag.service.MeasuringFormat

/**
 * Сборка отчёта диагностики для отправки на сервер Марса.
 *
 * Чистые функции без Android и без сети: экран передаёт уже полученные
 * данные, композер превращает их в [VagReportPayload]. Так отчёт можно
 * проверить JVM-тестом, а не живым кабелем.
 *
 * Текстовый `report` — то, что человек увидит в сохранённом TXT. Он обязан
 * быть самодостаточным: пустой скан пишет «до ЭБУ не достучались», а не
 * «ошибок нет».
 */
object VagReportComposer {

    /**
     * Отчёт по скану блоков.
     *
     * @param modules найденные блоки (может быть пусто — это значимый результат).
     * @param klineMethod выбранный метод управления K-line либо null.
     * @param scanError причина сбоя скана, если была.
     */
    fun forScan(
        platformName: String,
        carInfo: String,
        modules: List<ControlModule>,
        klineMethod: String?,
        scanError: String?,
        appVersion: String,
        deviceModel: String,
        generatedAt: String,
    ): VagReportPayload {
        val text = buildString {
            appendLine("СКАН БЛОКОВ")
            appendLine("Платформа: $platformName")
            if (carInfo.isNotBlank()) appendLine("Авто: $carInfo")
            appendLine("Найдено блоков: ${modules.size}")
            if (klineMethod != null) appendLine("K-line метод: $klineMethod")
            appendLine()
            if (modules.isEmpty()) {
                appendLine("До ЭБУ не достучались — это НЕ значит, что ошибок нет.")
                appendLine("Проверьте зажигание, кабель в разъёме OBD-II и OTG-переходник.")
            } else {
                modules.sortedBy { it.address }.forEach { module ->
                    appendLine("0x%02X — %s".format(module.address, module.name))
                    module.identification?.takeIf { it.isNotBlank() }?.let {
                        appendLine("  Идентификация: $it")
                    }
                    module.partNumber?.takeIf { it.isNotBlank() }?.let {
                        appendLine("  Номер детали: $it")
                    }
                }
            }
            if (scanError != null) {
                appendLine()
                appendLine("Ошибка скана: $scanError")
            }
        }.trimEnd()

        return VagReportPayload(
            kind = "scan",
            report = text,
            platform = platformName,
            carInfo = carInfo,
            appVersion = appVersion,
            klineMethod = klineMethod.orEmpty(),
            deviceModel = deviceModel,
            generatedAt = generatedAt,
            modules = modules.map { it.toPayload() },
        )
    }

    /**
     * Отчёт по прочитанным ошибкам.
     *
     * @param entries пары «блок → ошибки или причина».
     */
    fun forFaults(
        platformName: String,
        carInfo: String,
        entries: List<FaultEntry>,
        appVersion: String,
        deviceModel: String,
        generatedAt: String,
        readError: String? = null,
    ): VagReportPayload {
        val text = buildString {
            appendLine("ЧТЕНИЕ ОШИБОК")
            appendLine("Платформа: $platformName")
            if (carInfo.isNotBlank()) appendLine("Авто: $carInfo")
            appendLine()
            if (entries.isEmpty()) {
                appendLine("Ошибки не читались: нет найденных блоков.")
            }
            entries.forEach { entry ->
                appendLine("0x%02X — %s".format(entry.module.address, entry.module.name))
                when {
                    entry.error != null -> appendLine("  НЕ ПРОЧИТАНО: ${entry.error}")
                    entry.dtcs.isEmpty() -> appendLine("  Ошибок нет в памяти этого блока")
                    else -> entry.dtcs.forEach { dtc ->
                        appendLine(
                            "  [${dtc.vagCode}] ${dtc.obdCode ?: "——"} | " +
                                "${statusText(dtc)} | ${dtc.description ?: "Нет описания"}"
                        )
                    }
                }
                appendLine()
            }
            if (readError != null) appendLine("Сбой чтения: $readError")
        }.trimEnd()

        val allDtcs = entries.flatMap { it.dtcs.map(::dtcPayload) }

        return VagReportPayload(
            kind = "faults",
            report = text,
            platform = platformName,
            carInfo = carInfo,
            appVersion = appVersion,
            deviceModel = deviceModel,
            generatedAt = generatedAt,
            modules = entries.map { entry ->
                entry.module.toPayload(dtcs = entry.dtcs.map(::dtcPayload))
            },
            dtcs = allDtcs,
        )
    }

    /** Отчёт по одной измеряемой группе (датчики). */
    fun forGroup(
        platformName: String,
        carInfo: String,
        block: MeasuringBlock,
        appVersion: String,
        deviceModel: String,
        generatedAt: String,
    ): VagReportPayload {
        val text = buildString {
            appendLine("ГРУППА ИЗМЕРЕНИЙ")
            appendLine("Платформа: $platformName")
            if (carInfo.isNotBlank()) appendLine("Авто: $carInfo")
            appendLine()
            appendLine(MeasuringFormat.reportText(block))
        }.trimEnd()

        return VagReportPayload(
            kind = "group",
            report = text,
            platform = platformName,
            carInfo = carInfo,
            appVersion = appVersion,
            deviceModel = deviceModel,
            generatedAt = generatedAt,
            groups = listOf(
                VagGroupPayload(
                    groupNumber = block.groupNumber,
                    values = block.values.map { MeasuringFormat.line(it) },
                )
            ),
        )
    }

    /** Отчёт о состоянии связи с адаптером — когда блоки не читаются вообще. */
    fun forConnection(
        platformName: String,
        carInfo: String,
        techLine: String,
        appVersion: String,
        deviceModel: String,
        generatedAt: String,
    ): VagReportPayload = VagReportPayload(
        kind = "connection",
        report = buildString {
            appendLine("СОСТОЯНИЕ СВЯЗИ")
            appendLine("Платформа: $platformName")
            if (carInfo.isNotBlank()) appendLine("Авто: $carInfo")
            appendLine()
            appendLine(techLine)
        }.trimEnd(),
        platform = platformName,
        carInfo = carInfo,
        appVersion = appVersion,
        deviceModel = deviceModel,
        generatedAt = generatedAt,
    )

    private fun statusText(dtc: DtcRecord): String = when {
        dtc.isActive && dtc.isSporadic -> "Активная/спорадическая"
        dtc.isActive -> "Активная"
        dtc.isSporadic -> "Спорадическая"
        else -> "Пассивная"
    }

    private fun dtcPayload(dtc: DtcRecord): VagDtcPayload = VagDtcPayload(
        code = dtc.vagCode,
        obd = dtc.obdCode.orEmpty(),
        status = statusText(dtc),
        description = dtc.description.orEmpty(),
    )

    private fun ControlModule.toPayload(dtcs: List<VagDtcPayload> = emptyList()): VagModulePayload =
        VagModulePayload(
            address = address,
            name = name,
            protocol = protocol.name,
            partNumber = partNumber.orEmpty(),
            identification = identification.orEmpty(),
            coding = coding.orEmpty(),
            wsc = wsc.orEmpty(),
            dtcs = dtcs,
        )

    /** Блок и результат чтения его ошибок. */
    data class FaultEntry(
        val module: ControlModule,
        val dtcs: List<DtcRecord>,
        val error: String?,
    )
}
