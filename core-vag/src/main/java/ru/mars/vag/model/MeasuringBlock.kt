package ru.mars.vag.model

import java.util.Locale

/**
 * Represents a parsed measuring block group from KWP1281 GROUP_READING.
 *
 * Each group contains up to 4 values (A, B, C, D), with optional units and labels.
 * The raw data format varies by module but typically:
 *   - Engine groups: 10 bytes (A:2, B:2, C:2, D:2 + 2 control bytes)
 *   - Other modules: 4-8 bytes depending on value sizes
 */
data class MeasuringBlock(
    val groupNumber: Int,
    /** Raw bytes from ECU */
    val rawData: ByteArray,
    /** Parsed values (A, B, C, D) in decoded form */
    val values: List<MeasuringValue> = emptyList()
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MeasuringBlock) return false
        return groupNumber == other.groupNumber && rawData.contentEquals(other.rawData)
    }

    override fun hashCode(): Int = groupNumber * 31 + rawData.contentHashCode()
}

/**
 * A single measuring value with decoded data and metadata.
 */
data class MeasuringValue(
    /** Label (e.g. "RPM", "Temperature") */
    val label: String,
    /** Decoded numeric value */
    val value: Float,
    /** Physical unit (e.g. "rpm", "°C", "V", "%") */
    val unit: String = "",
    /** Raw bytes for this value */
    val rawBytes: ByteArray = byteArrayOf(),
    /** Value divisor (for fixed-point decoding, e.g. RPM = raw * 0.25) */
    val divisor: Float = 1f,
    /** Value offset */
    val offset: Float = 0f
) {
    /** Formatted string: "840 rpm" */
    val formatted: String
        get() {
            val v = (value * divisor + offset)
            val intPart = v.toLong()
            return if (v == intPart.toFloat() && v < 10000) {
                "${intPart} $unit".trim()
            } else {
                String.format(Locale.US, "%.1f %s", v, unit).trim()
            }
        }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MeasuringValue) return false
        return label == other.label && value == other.value && unit == other.unit
    }

    override fun hashCode(): Int = 31 * (31 * label.hashCode() + value.hashCode()) + unit.hashCode()
}

/**
 * Known measuring block group definitions for common VAG engine ECUs.
 * These define how to parse raw group data into labeled values.
 */
object MeasuringBlocks {
    /**
     * Parse raw group data for an engine ECU measuring block.
     * Default engine format: 4 values × 2 bytes each = 8 bytes + 2 control bytes.
     *
     * @param groupNumber The group number
     * @param rawData Raw bytes from ECU
     * @return Parsed MeasuringBlock with decoded values
     */
    fun parseEngineBlock(groupNumber: Int, rawData: ByteArray): MeasuringBlock {
        val values = mutableListOf<MeasuringValue>()
        val def = engineGroupDefs[groupNumber]

        if (def != null) {
            // Use known definition for parsing
            for ((index, labelDef) in def.withIndex()) {
                val byteIdx = index * 2
                if (byteIdx + 1 < rawData.size) {
                    val raw = (rawData[byteIdx].toInt().and(0xFF) * 256 +
                              rawData[byteIdx + 1].toInt().and(0xFF)).toFloat()
                    values.add(
                        MeasuringValue(
                            label = labelDef.first,
                            value = raw,
                            unit = labelDef.second,
                            divisor = labelDef.third,
                            offset = labelDef.fourth,
                            rawBytes = byteArrayOf(rawData[byteIdx], rawData[byteIdx + 1])
                        )
                    )
                }
            }
        } else {
            // Generic parsing: assume 4 × 2-byte values
            for (i in 0..3) {
                val byteIdx = i * 2
                if (byteIdx + 1 < rawData.size) {
                    val raw = (rawData[byteIdx].toInt().and(0xFF) * 256 +
                              rawData[byteIdx + 1].toInt().and(0xFF)).toFloat()
                    values.add(
                        MeasuringValue(
                            label = "Значение ${'A' + i}",
                            value = raw,
                            rawBytes = byteArrayOf(rawData[byteIdx], rawData[byteIdx + 1])
                        )
                    )
                }
            }
        }

        return MeasuringBlock(groupNumber = groupNumber, rawData = rawData, values = values)
    }

    /**
     * Generic measuring-block parser for LIVE group reads (pure, no hardware).
     *
     * v3.16.0: live FTDI refinement was checked against the saved Golf 4 trace
     * (KKL_REAL_DEVICE_LOG_v312.txt) — it contains ONLY slow-init handshake
     * captures, no GROUP_READING replies for cluster 0x17. Per the v3.15.0
     * lesson (no authoritative live trace → do not invent defs), cluster 0x17
     * groups stay on the best-effort 5-byte path below; engine groups 014
     * (skip counters) and 016 (knock °) keep their v3.15.0 definitions.
     *
     * v3.17.0 re-check: the same saved log was scanned again for live FTDI
     * group traffic (GROUP_READING / 0xE7 / RX_BLOCK lines) — still ZERO
     * group replies captured, so per the v3.15.0 lesson NO cluster-0x17 defs
     * were invented and the best-effort 5-byte cluster path below is unchanged.
     * Defs will only be added from a real captured group reply (live cable).
     *
     * KWP1281 GROUP_READING payload formats seen in the field:
     *  - 10 bytes: 4 × 2-byte big-endian values + 2 trailing control bytes
     *               (standard engine-ECU group, incl. cluster 0x17 replies)
     *  - 8 bytes:  4 × 2-byte values
     *  - 6 bytes:  3 × 2-byte values (partial / 3-field modules)
     *  - 4 bytes:  4 × 1-byte values (older clusters / comfort modules)
     *  - 12+ bytes: 2-byte pairs as long as they fit (multi-field, e.g. group 000)
     *
     * Known engine groups keep their labeled definitions (see [parseEngineBlock]);
     * unknown groups get positional labels A..F. Edge cases: empty → empty list;
     * odd/partial payloads → best-effort complete pairs plus a trailing single.
     */
    fun parseGroupResponse(groupNumber: Int, rawData: ByteArray): List<MeasuringValue> {
        if (rawData.isEmpty()) return emptyList()

        val def = engineGroupDefs[groupNumber]
        if (def != null) return parseWithDefs(rawData, def)

        val values = mutableListOf<MeasuringValue>()
        when {
            rawData.size == 10 || rawData.size == 8 -> {
                // 4 × 2-byte big-endian; 10-byte payloads carry 2 control bytes.
                for (i in 0 until 4) values += twoByteValue(rawData, i * 2, 'A' + i)
            }
            rawData.size == 6 -> {
                for (i in 0 until 3) values += twoByteValue(rawData, i * 2, 'A' + i)
            }
            rawData.size == 4 -> {
                // Legacy 1-byte value format (clusters / comfort modules).
                for (i in 0 until 4) {
                    values += MeasuringValue(
                        label = "Значение ${'A' + i}",
                        value = rawData[i].toInt().and(0xFF).toFloat(),
                        rawBytes = byteArrayOf(rawData[i])
                    )
                }
            }
            rawData.size == 2 -> values += twoByteValue(rawData, 0, 'A')
            rawData.size == 1 || rawData.size == 3 -> {
                // Partial payload — every byte is one value.
                for (i in rawData.indices) {
                    values += MeasuringValue(
                        label = "Значение ${'A' + i}",
                        value = rawData[i].toInt().and(0xFF).toFloat(),
                        rawBytes = byteArrayOf(rawData[i])
                    )
                }
            }
            else -> {
                // Multi-field: parse every complete 2-byte pair; a trailing odd
                // byte becomes one extra single-byte value (partial).
                var i = 0
                while (i + 1 < rawData.size) {
                    values += twoByteValue(rawData, i, 'A' + (i / 2).coerceAtMost(5))
                    i += 2
                }
                if (i < rawData.size) {
                    values += MeasuringValue(
                        label = "Значение ${'A' + values.size}",
                        value = rawData[i].toInt().and(0xFF).toFloat(),
                        rawBytes = byteArrayOf(rawData[i])
                    )
                }
            }
        }
        return values
    }

    /**
     * Parse a raw group payload against a known definition list.
     *
     * Each [Quad] carries its own byte width (1 for single-byte cluster /
     * basic-settings fields, 2 for the standard engine two-byte pairs), so a
     * definition can mix formats. Trailing control bytes beyond the last
     * defined field are ignored; a payload shorter than a field stops the
     * parse at the first incomplete field (positional integrity is kept).
     */
    private fun parseWithDefs(rawData: ByteArray, def: List<Quad>): List<MeasuringValue> {
        val values = mutableListOf<MeasuringValue>()
        var byteIdx = 0
        for (labelDef in def) {
            val width = labelDef.byteWidth
            if (byteIdx + width > rawData.size) break
            val raw = if (width == 2) {
                (rawData[byteIdx].toInt().and(0xFF) * 256 +
                    rawData[byteIdx + 1].toInt().and(0xFF)).toFloat()
            } else {
                rawData[byteIdx].toInt().and(0xFF).toFloat()
            }
            values.add(
                MeasuringValue(
                    label = labelDef.first,
                    value = raw,
                    unit = labelDef.second,
                    divisor = labelDef.third,
                    offset = labelDef.fourth,
                    rawBytes = rawData.copyOfRange(byteIdx, byteIdx + width)
                )
            )
            byteIdx += width
        }
        return values
    }

    private fun twoByteValue(rawData: ByteArray, offset: Int, slot: Char): MeasuringValue {
        val raw = (rawData[offset].toInt().and(0xFF) * 256 +
            rawData[offset + 1].toInt().and(0xFF)).toFloat()
        return MeasuringValue(
            label = "Значение $slot",
            value = raw,
            rawBytes = byteArrayOf(rawData[offset], rawData[offset + 1])
        )
    }

    /**
     * Engine group definitions: Group -> List of (Label, Unit, Divisor, Offset)
     *
     * Definitions based on common Bosch ME7.x / EDC15 / older ECUs.
     * Displayed value = raw * divisor + offset
     */
    private val engineGroupDefs: Map<Int, List<Quad>> = mapOf(
        // Group 000: Basic settings — 10 single-byte parameters (byteWidth = 1).
        // Positional labels A..J: the 000 layout varies by ECU generation.
        0 to listOf(
            Quad("Параметр A", "", 1f, 0f, 1),
            Quad("Параметр B", "", 1f, 0f, 1),
            Quad("Параметр C", "", 1f, 0f, 1),
            Quad("Параметр D", "", 1f, 0f, 1),
            Quad("Параметр E", "", 1f, 0f, 1),
            Quad("Параметр F", "", 1f, 0f, 1),
            Quad("Параметр G", "", 1f, 0f, 1),
            Quad("Параметр H", "", 1f, 0f, 1),
            Quad("Параметр I", "", 1f, 0f, 1),
            Quad("Параметр J", "", 1f, 0f, 1)
        ),

        // ====== Gasoline / Petrol (ME7.x, SIMOS, etc.) ======

        // Group 001: Basic engine data
        1 to listOf(
            Quad("RPM", "об/мин", 0.25f, 0f),           // A: RPM = raw * 0.25 (e.g. 3360 → 840)
            Quad("Темп. ОЖ", "°C", 0.75f, -48f),          // B: Coolant temp
            Quad("Lambda", "%", 0.000305f, -25f),         // C: Lambda correction
            Quad("Напряжение", "В", 0.001f, 0f)           // D: Voltage
        ),

        // Group 002: Engine load / injection
        2 to listOf(
            Quad("RPM", "об/мин", 0.25f, 0f),
            Quad("Нагрузка", "%", 0.01f, 0f),
            Quad("Впрыск", "мс", 0.01f, 0f),
            Quad("MAP", "мбар", 1f, 0f)
        ),

        // Group 003: Air / throttle
        3 to listOf(
            Quad("RPM", "об/мин", 0.25f, 0f),
            Quad("Воздух", "г/с", 0.01f, 0f),
            Quad("Дроссель", "%", 0.01f, 0f),
            Quad("Зажигание", "°", 0.375f, -12f)
        ),

        // Group 004: Temperatures
        4 to listOf(
            Quad("RPM", "об/мин", 0.25f, 0f),
            Quad("Темп. ОЖ", "°C", 0.75f, -48f),
            Quad("Т. впуска", "°C", 0.75f, -48f),
            Quad("Т. масла", "°C", 0.75f, -48f)
        ),

        // Group 006: Lambda regulation
        6 to listOf(
            Quad("RPM", "об/мин", 0.25f, 0f),
            Quad("Lambda", "%", 0.01f, -25f),
            Quad("Lambda-V", "В", 0.001f, 0f),
            Quad("Адаптация", "%", 0.01f, 0f)
        ),

        // Group 010: Ignition
        10 to listOf(
            Quad("RPM", "об/мин", 0.25f, 0f),
            Quad("Зажигание", "°", 0.375f, -12f),
            Quad("Детонация1", "°", 0.375f, 0f),
            Quad("Детонация2", "°", 0.375f, 0f)
        ),

        // Group 011: Boost
        11 to listOf(
            Quad("RPM", "об/мин", 0.25f, 0f),
            Quad("Наддув", "мбар", 0.01f, 0f),
            Quad("Задан.надд.", "мбар", 0.01f, 0f),
            Quad("N75", "%", 0.01f, 0f)
        ),

        // Group 013: Misfire detection
        13 to listOf(
            Quad("Пропуски 1", "", 1f, 0f),
            Quad("Пропуски 2", "", 1f, 0f),
            Quad("Пропуски 3", "", 1f, 0f),
            Quad("Пропуски 4", "", 1f, 0f)
        ),

        // Group 014: Misfire counters (all cylinders, cumulative)
        14 to listOf(
            Quad("Счётчик 1", "", 1f, 0f),
            Quad("Счётчик 2", "", 1f, 0f),
            Quad("Счётчик 3", "", 1f, 0f),
            Quad("Счётчик 4", "", 1f, 0f)
        ),

        // Group 015: More ignition
        15 to listOf(
            Quad("Пропуски-sum", "", 1f, 0f),
            Quad("RPM", "об/мин", 0.25f, 0f),
            Quad("Нагрузка", "%", 0.01f, 0f),
            Quad("Пропуски", "", 1f, 0f)
        ),

        // Group 016: Knock cylinders 1-4
        16 to listOf(
            Quad("Детонация1", "°", 0.375f, 0f),
            Quad("Детонация2", "°", 0.375f, 0f),
            Quad("Детонация3", "°", 0.375f, 0f),
            Quad("Детонация4", "°", 0.375f, 0f)
        ),

        // Group 022: Timing / knock
        22 to listOf(
            Quad("RPM", "об/мин", 0.25f, 0f),
            Quad("Зажигание", "°", 0.375f, -12f),
            Quad("Детонация3", "°", 0.375f, 0f),
            Quad("Детонация4", "°", 0.375f, 0f)
        ),

        // Group 115: Boost actual/requested
        115 to listOf(
            Quad("RPM", "об/мин", 0.25f, 0f),
            Quad("Наддув", "мбар", 0.01f, 0f),
            Quad("Задан.надд.", "мбар", 0.01f, 0f),
            Quad("Темп.впуска", "°C", 0.75f, -48f)
        ),

        // ====== Diesel (EDC15 / EDC16 / VP37) ======

        // Group 001: Diesel basic — injection quantity
        101 to listOf(
            Quad("RPM", "об/мин", 0.25f, 0f),
            Quad("Впрыск", "мг/ход", 0.01f, 0f),          // B: Injection quantity
            Quad("Ход педали", "%", 0.01f, 0f),            // C: Accelerator position
            Quad("Темп. ОЖ", "°C", 0.75f, -48f)
        ),

        // Group 004: Diesel temperatures & timing
        104 to listOf(
            Quad("RPM", "об/мин", 0.25f, 0f),
            Quad("Угол впр.", "°", 0.01f, -50f),           // B: Injection timing (start of injection)
            Quad("Темп. ОЖ", "°C", 0.75f, -48f),
            Quad("Темп.топл.", "°C", 0.75f, -48f)          // D: Fuel temperature
        ),

        // Group 007: Diesel temperatures
        107 to listOf(
            Quad("Темп.топл.", "°C", 0.75f, -48f),
            Quad("Темп.масла", "°C", 0.75f, -48f),
            Quad("Т. впуска", "°C", 0.75f, -48f),
            Quad("Темп. ОЖ", "°C", 0.75f, -48f)
        ),

        // Group 011: Diesel boost
        111 to listOf(
            Quad("RPM", "об/мин", 0.25f, 0f),
            Quad("Наддув", "мбар", 0.01f, 0f),
            Quad("Задан.надд.", "мбар", 0.01f, 0f),
            Quad("N75", "%", 0.01f, 0f)
        ),

        // Group 013: Diesel idle smoothness
        113 to listOf(
            Quad("Цил. 1", "мг/ход", 0.01f, -3f),          // A: Cyl 1 idle balance
            Quad("Цил. 2", "мг/ход", 0.01f, -3f),
            Quad("Цил. 3", "мг/ход", 0.01f, -3f),
            Quad("Цил. 4", "мг/ход", 0.01f, -3f)
        )
    )

    /** Get available group numbers for the engine ECU */
    fun availableEngineGroups(): List<Int> = engineGroupDefs.keys.sorted()

    /** Get a human-readable description for a group number */
    fun groupDescription(groupNumber: Int): String = when (groupNumber) {
        0 -> "Базовые настройки (10 однобайтовых параметров)"
        1 -> "Бензин: базовые параметры"
        2 -> "Бензин: нагрузка / впрыск"
        3 -> "Бензин: воздух / дроссель"
        4 -> "Бензин: температуры"
        6 -> "Lambda-регулирование"
        10 -> "Зажигание (цил. 1-2)"
        11 -> "Наддув (турбо)"
        13 -> "Пропуски по цилиндрам"
        14 -> "Пропуски (счётчики по цилиндрам)"
        15 -> "Пропуски (суммарно)"
        16 -> "Детонация (все цилиндры)"
        22 -> "Зажигание (цил. 3-4)"
        101 -> "Дизель: базовые параметры"
        104 -> "Дизель: температуры / угол впрыска"
        107 -> "Дизель: все температуры"
        111 -> "Дизель: наддув"
        113 -> "Дизель: плавность х/х"
        115 -> "Наддув (акт/задан)"
        else -> "Группа $groupNumber"
    }

    /**
     * One known field definition: (label, unit, divisor, offset, byteWidth).
     * Displayed value = raw * divisor + offset. [byteWidth] is 2 for the
     * standard engine two-byte pairs, 1 for single-byte (basic-settings /
     * cluster) fields.
     */
    private data class Quad(
        val first: String,
        val second: String,
        val third: Float,
        val fourth: Float,
        val byteWidth: Int = 2
    )
}
