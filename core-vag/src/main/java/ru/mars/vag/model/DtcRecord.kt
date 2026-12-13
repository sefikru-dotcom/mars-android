package ru.mars.vag.model

/**
 * Represents a single Diagnostic Trouble Code (DTC) from a VAG module.
 */
data class DtcRecord(
    /** Raw 2-byte DTC code (e.g. 0x465A = 18010) */
    val code: Int,
    /** Formatted VAG-style code (e.g. "18010" → "P1602") */
    val vagCode: String,
    /** OBD-II style code if applicable */
    val obdCode: String?,
    /** DTC status byte */
    val status: Int,
    /** Human-readable description (from database) */
    val description: String?,
    /** Whether this is an active (static) fault */
    val isActive: Boolean,
    /** Whether this is a sporadic (intermittent) fault */
    val isSporadic: Boolean
) {
    companion object {
        /**
         * Convert a raw VAG 5-digit code to OBD-II P-code (best-effort).
         *
         * VAG code ranges:
         *   00001-09999 → P0xxx (last 4 digits)
         *   10000-19999 → P1xxx (last 4 digits of code-10000)
         *   20000-29999 → P2xxx
         *   30000-39999 → P3xxx
         *
         * Note: this is an approximation. Real VAG→OBD mapping requires
         * manufacturer-specific lookup tables. The VAG 5-digit code is authoritative.
         */
        fun vagToObd(vagCode: Int): String? {
            return when {
                vagCode in 1..9999 -> "P${vagCode.toString().padStart(4, '0')}"
                vagCode in 10000..19999 -> "P${(vagCode - 10000).toString().padStart(4, '0')}"
                vagCode in 20000..29999 -> "P${(vagCode - 20000).toString().padStart(4, '0')}"
                vagCode in 30000..39999 -> "P${(vagCode - 30000).toString().padStart(4, '0')}"
                else -> null
            }
        }
    }
}

/**
 * Parse DTC records from the raw KWP1281 READ_FAULTS response data block.
 * Each DTC is 3 bytes: [DTC_high, DTC_low, status].
 * Empty memory = 0xFF 0xFF 0x88.
 */
fun parseDtcRecords(data: ByteArray): List<DtcRecord> {
    val dtcs = mutableListOf<DtcRecord>()
    var i = 0
    while (i + 2 < data.size) {
        val dtcHi = data[i].toInt().and(0xFF)
        val dtcLo = data[i + 1].toInt().and(0xFF)
        val status = data[i + 2].toInt().and(0xFF)

        // 0xFF 0xFF means end of fault list
        if (dtcHi == 0xFF && dtcLo == 0xFF) break

        val rawCode = (dtcHi shl 8) or dtcLo
        // VAG codes are conventionally five digits; preserving leading zeroes also
        // makes the code match the local DTC lookup assets (for example, 00532).
        val vagCodeStr = rawCode.toString().padStart(5, '0')
        val obdCode = DtcRecord.vagToObd(rawCode)

        // Status bits (KWP1281 status byte)
        // Bit 7 (0x80): MIL lamp on / fault active (static)
        // Bit 3 (0x08): sporadic (intermittent) fault
        // Вася отображает active по bit7 и sporadic по bit3 впрямую.
        val isActive = (status and 0x80) != 0
        val isSporadic = (status and 0x08) != 0

        dtcs.add(
            DtcRecord(
                code = rawCode,
                vagCode = vagCodeStr,
                obdCode = obdCode,
                status = status,
                description = null, // Will be filled from DTC database
                isActive = isActive,
                isSporadic = isSporadic
            )
        )
        i += 3
    }
    return dtcs
}
