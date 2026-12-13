package ru.mars.vag.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for [MeasuringBlocks.parseGroupResponse] — the pure live-group
 * parser wired to Kwp1281Interface.readGroup for MeasuringBlocksViewModel.
 */
class GroupResponseParserTest {

    @Test
    fun `known engine group keeps labeled definitions with units`() {
        val values = MeasuringBlocks.parseGroupResponse(
            groupNumber = 1,
            rawData = byteArrayOf(
                0x0D, 0x20,             // 3360 * 0.25 = 840 rpm
                0x00, 0x80.toByte(),    // 128 * 0.75 - 48 = 48 °C
                0x00, 0x00,
                0x30, 0x39              // 12345 * 0.001 = 12.345 V
            )
        )

        assertEquals(4, values.size)
        assertEquals("RPM", values[0].label)
        assertEquals("840 об/мин", values[0].formatted)
        assertEquals("Темп. ОЖ", values[1].label)
        assertEquals("48 °C", values[1].formatted)
        assertEquals("Напряжение", values[3].label)
        assertEquals("12.3 В", values[3].formatted)
    }

    @Test
    fun `empty response parses to no values`() {
        assertTrue(MeasuringBlocks.parseGroupResponse(1, byteArrayOf()).isEmpty())
        assertTrue(MeasuringBlocks.parseGroupResponse(77, ByteArray(0)).isEmpty())
    }

    @Test
    fun `ten byte engine response is four two-byte values plus control bytes`() {
        val values = MeasuringBlocks.parseGroupResponse(
            groupNumber = 77,
            rawData = byteArrayOf(0x00, 0x01, 0x01, 0x00, 0x7F, 0xFF.toByte(), 0x00, 0x64, 0xAA.toByte(), 0x55)
        )

        assertEquals(4, values.size)
        assertEquals(listOf("Значение A", "Значение B", "Значение C", "Значение D"),
            values.map { it.label })
        assertEquals(listOf(1f, 256f, 32767f, 100f), values.map { it.value })
        // Trailing 0xAA 0x55 are control bytes — not rendered as a fifth value.
    }

    @Test
    fun `four byte legacy response is four single-byte values`() {
        val values = MeasuringBlocks.parseGroupResponse(
            groupNumber = 0x17,
            rawData = byteArrayOf(0x10, 0x2A, 0x00, 0x64)
        )

        assertEquals(4, values.size)
        assertEquals(listOf(16f, 42f, 0f, 100f), values.map { it.value })
        assertEquals(listOf("Значение A", "Значение B", "Значение C", "Значение D"),
            values.map { it.label })
    }

    @Test
    fun `six byte response is three two-byte values`() {
        val values = MeasuringBlocks.parseGroupResponse(
            groupNumber = 99,
            rawData = byteArrayOf(0x00, 0x0A, 0x00, 0x14, 0x00, 0x1E)
        )

        assertEquals(3, values.size)
        assertEquals(listOf(10f, 20f, 30f), values.map { it.value })
    }

    @Test
    fun `multi-field response parses every complete pair`() {
        val values = MeasuringBlocks.parseGroupResponse(
            groupNumber = 200,
            rawData = byteArrayOf(0, 1, 0, 2, 0, 3, 0, 4, 0, 5, 0, 6)
        )

        assertEquals(6, values.size)
        assertEquals(listOf("Значение A", "Значение B", "Значение C", "Значение D", "Значение E", "Значение F"),
            values.map { it.label })
        assertEquals(listOf(1f, 2f, 3f, 4f, 5f, 6f), values.map { it.value })
    }

    @Test
    fun `partial odd payload keeps complete pairs plus trailing single`() {
        val values = MeasuringBlocks.parseGroupResponse(
            groupNumber = 77,
            rawData = byteArrayOf(0x00, 0x01, 0x02, 0x03, 0x04)
        )

        // 2 complete 2-byte pairs + 1 trailing single byte = 3 best-effort values.
        assertEquals(3, values.size)
        assertEquals(listOf(1f, 0x0203.toFloat(), 4f), values.map { it.value })
    }

    @Test
    fun `three byte partial response is three single-byte values`() {
        val values = MeasuringBlocks.parseGroupResponse(
            groupNumber = 17,
            rawData = byteArrayOf(0x01, 0x02, 0x03)
        )

        assertEquals(3, values.size)
        assertEquals(listOf(1f, 2f, 3f), values.map { it.value })
    }

    @Test
    fun `group 000 basic settings is ten single-byte values`() {
        val values = MeasuringBlocks.parseGroupResponse(
            groupNumber = 0,
            rawData = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10)
        )

        assertEquals(10, values.size)
        assertEquals(listOf("Параметр A", "Параметр J"), listOf(values.first().label, values.last().label))
        assertEquals(1f, values.first().value)
        assertEquals(10f, values.last().value)
        // Group 000 now lives in the known defs as ten 1-byte fields — raw bytes
        // are preserved per value, not merged into 2-byte pairs.
        assertEquals(1, values.first().rawBytes.size)
        assertEquals(1, values.last().rawBytes.size)
    }

    // ── v3.15.0 cable-ready edge cases ─────────────────────────────────────

    @Test
    fun `five byte cluster payload is complete pairs plus a trailing single`() {
        // Cluster-ish 5-byte reply: 2 × 2-byte values + 1 trailing byte (best effort).
        val values = MeasuringBlocks.parseGroupResponse(
            groupNumber = 0x17,
            rawData = byteArrayOf(0x00, 0x64, 0x02, 0xBC.toByte(), 0x0A)
        )

        assertEquals(3, values.size)
        assertEquals(listOf(100f, 0x02BC.toFloat(), 10f), values.map { it.value })
        assertEquals(listOf("Значение A", "Значение B", "Значение C"), values.map { it.label })
        assertEquals(2, values[0].rawBytes.size)
        assertEquals(1, values[2].rawBytes.size)
    }

    @Test
    fun `multi-field response beyond ten bytes keeps every complete pair`() {
        // 14 bytes → 7 two-byte values; labels cap at F (A..F, then F repeats).
        val values = MeasuringBlocks.parseGroupResponse(
            groupNumber = 200,
            rawData = byteArrayOf(0, 1, 0, 2, 0, 3, 0, 4, 0, 5, 0, 6, 0, 7)
        )

        assertEquals(7, values.size)
        assertEquals(listOf(1f, 2f, 3f, 4f, 5f, 6f, 7f), values.map { it.value })
        assertEquals("Значение F", values[6].label)
    }

    @Test
    fun `known engine group stops at first incomplete field on partial payload`() {
        // Group 1 def has 4 × 2-byte fields; a 5-byte payload yields fields A+B
        // only — no misaligned read of the dangling byte.
        val values = MeasuringBlocks.parseGroupResponse(
            groupNumber = 1,
            rawData = byteArrayOf(0x0D, 0x20, 0x00, 0x80.toByte(), 0xAA.toByte())
        )

        assertEquals(2, values.size)
        assertEquals("840 об/мин", values[0].formatted)
        assertEquals("48 °C", values[1].formatted)
    }

    // ── parseWithDefs known-engine-group formatting (v3.15.0) ───────────────

    @Test
    fun `group 2 engine load formatting uses percent and ms units`() {
        val values = MeasuringBlocks.parseGroupResponse(
            groupNumber = 2,
            rawData = byteArrayOf(
                0x0D, 0x20,          // 3360 * 0.25 = 840 об/мин
                0x0F, 0xA0.toByte(), // 4000 * 0.01 = 40 %
                0x03, 0xE8.toByte(), // 1000 * 0.01 = 10 мс
                0x05, 0xDC.toByte()  // 1500 мбар
            )
        )

        assertEquals("RPM", values[0].label)
        assertEquals("840 об/мин", values[0].formatted)
        assertEquals("Нагрузка", values[1].label)
        assertEquals("40 %", values[1].formatted)
        assertEquals("Впрыск", values[2].label)
        assertEquals("10 мс", values[2].formatted)
        assertEquals("MAP", values[3].label)
        assertEquals("1500 мбар", values[3].formatted)
    }

    @Test
    fun `group 16 knock formatting uses degrees with a divisor`() {
        val values = MeasuringBlocks.parseGroupResponse(
            groupNumber = 16,
            rawData = byteArrayOf(0x00, 0x20, 0x00, 0x28, 0x00, 0x30, 0x00, 0x38)
        )

        // 32 * 0.375 = 12 °
        assertEquals(listOf("Детонация1", "Детонация2", "Детонация3", "Детонация4"),
            values.map { it.label })
        assertEquals(listOf("12 °", "15 °", "18 °", "21 °"), values.map { it.formatted })
    }

    @Test
    fun `group 115 boost formatting uses millibar and celsius`() {
        val values = MeasuringBlocks.parseGroupResponse(
            groupNumber = 115,
            rawData = byteArrayOf(
                0x0D, 0x20,          // 840 об/мин
                0x4E, 0x20.toByte(), // 20000 * 0.01 = 200 мбар
                0x46, 0x50.toByte(), // 18000 * 0.01 = 180 мбар
                0x00, 0x60.toByte()  // 96 * 0.75 - 48 = 24 °C
            )
        )

        assertEquals("Наддув", values[1].label)
        assertEquals("200 мбар", values[1].formatted)
        assertEquals("Задан.надд.", values[2].label)
        assertEquals("180 мбар", values[2].formatted)
        assertEquals("Темп.впуска", values[3].label)
        assertEquals("24 °C", values[3].formatted)
    }

    // ── v3.16.0 regression: v3.15.0 edge cases must NOT break ───────────────

    @Test
    fun `regression v315 cluster and partial payload shapes stay stable`() {
        // 5-byte cluster reply: 2 complete pairs + trailing single (v3.15.0).
        val five = MeasuringBlocks.parseGroupResponse(
            groupNumber = 0x17,
            rawData = byteArrayOf(0x00, 0x64, 0x02, 0xBC.toByte(), 0x0A)
        )
        assertEquals(3, five.size)
        assertEquals(listOf(100f, 0x02BC.toFloat(), 10f), five.map { it.value })
        assertEquals(2, five[0].rawBytes.size)
        assertEquals(1, five[2].rawBytes.size)

        // 4-byte legacy cluster: four single-byte values.
        val four = MeasuringBlocks.parseGroupResponse(
            groupNumber = 0x17, rawData = byteArrayOf(0x10, 0x2A, 0x00, 0x64)
        )
        assertEquals(listOf(16f, 42f, 0f, 100f), four.map { it.value })

        // 6-byte partial: three two-byte values.
        val six = MeasuringBlocks.parseGroupResponse(
            groupNumber = 99, rawData = byteArrayOf(0x00, 0x0A, 0x00, 0x14, 0x00, 0x1E)
        )
        assertEquals(listOf(10f, 20f, 30f), six.map { it.value })

        // 1/3-byte partial payloads: every byte is one value.
        assertEquals(listOf(7f), MeasuringBlocks.parseGroupResponse(77, byteArrayOf(7)).map { it.value })
        assertEquals(
            listOf(1f, 2f, 3f),
            MeasuringBlocks.parseGroupResponse(17, byteArrayOf(1, 2, 3)).map { it.value }
        )

        // Empty payload: no values, no crash.
        assertTrue(MeasuringBlocks.parseGroupResponse(77, byteArrayOf()).isEmpty())
    }

    @Test
    fun `regression v315 multi-field and known-group partial behaviour stays stable`() {
        // 14-byte multi-field: 7 values, positional labels cap at F.
        val multi = MeasuringBlocks.parseGroupResponse(
            groupNumber = 200,
            rawData = byteArrayOf(0, 1, 0, 2, 0, 3, 0, 4, 0, 5, 0, 6, 0, 7)
        )
        assertEquals(7, multi.size)
        assertEquals(listOf(1f, 2f, 3f, 4f, 5f, 6f, 7f), multi.map { it.value })
        assertEquals("Значение F", multi[6].label)

        // Known engine group with a short payload stops at the first
        // incomplete field — no misaligned reads past the definitions.
        val partial = MeasuringBlocks.parseGroupResponse(
            groupNumber = 1,
            rawData = byteArrayOf(0x0D, 0x20, 0x00, 0x80.toByte(), 0xAA.toByte())
        )
        assertEquals(2, partial.size)
        assertEquals("840 об/мин", partial[0].formatted)
        assertEquals("48 °C", partial[1].formatted)

        // Group 000 basic settings keeps ten single-byte fields with units.
        val basic = MeasuringBlocks.parseGroupResponse(0, byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10))
        assertEquals(10, basic.size)
        assertTrue(basic.all { it.rawBytes.size == 1 })
    }

    @Test
    fun `regression v315 group 14 and 16 definitions keep their labels`() {
        // v3.15.0 defs preserved verbatim (skip counters / knock degrees).
        val g14 = MeasuringBlocks.parseGroupResponse(
            14, byteArrayOf(0, 1, 0, 2, 0, 3, 0, 4)
        )
        assertEquals(listOf("Счётчик 1", "Счётчик 2", "Счётчик 3", "Счётчик 4"), g14.map { it.label })
        assertEquals(listOf(1f, 2f, 3f, 4f), g14.map { it.value })

        val g16 = MeasuringBlocks.parseGroupResponse(
            16, byteArrayOf(0x00, 0x20, 0x00, 0x28, 0x00, 0x30, 0x00, 0x38)
        )
        assertEquals(listOf("12 °", "15 °", "18 °", "21 °"), g16.map { it.formatted })
    }

    // ── v3.17.0: regression + previously-uncovered odd payload sizes ─────────

    @Test
    fun `seven and nine byte payloads keep complete pairs plus a trailing single`() {
        // 7 bytes → 3 two-byte values + 1 trailing single = 4 best-effort values.
        val seven = MeasuringBlocks.parseGroupResponse(
            groupNumber = 0x17,
            rawData = byteArrayOf(0x00, 0x64, 0x02, 0xBC.toByte(), 0x00, 0x0A, 0x0F)
        )
        assertEquals(4, seven.size)
        assertEquals(listOf(100f, 0x02BC.toFloat(), 10f, 15f), seven.map { it.value })
        assertEquals(listOf("Значение A", "Значение B", "Значение C", "Значение D"),
            seven.map { it.label })
        assertEquals(2, seven[0].rawBytes.size)
        assertEquals(1, seven[3].rawBytes.size)

        // 9 bytes → 4 two-byte values + 1 trailing single = 5 best-effort values.
        val nine = MeasuringBlocks.parseGroupResponse(
            groupNumber = 0x17,
            rawData = byteArrayOf(0x00, 0x64, 0x02, 0xBC.toByte(), 0x00, 0x0A, 0x00, 0x14, 0x0F)
        )
        assertEquals(5, nine.size)
        assertEquals(listOf(100f, 0x02BC.toFloat(), 10f, 20f, 15f), nine.map { it.value })
        assertEquals(1, nine[4].rawBytes.size)
    }

    @Test
    fun `regression v316 offline replay path stays intact for golf4 trace shapes`() {
        // The three real Golf 4 cluster capture shapes (10B noise+sync+early,
        // 3B sync+keys, 6B repeated triple) keep feeding the same parser result.
        // Mirrors analyzeHandshakeReplay consumption of the saved trace asset
        // (HandshakeReplayTest covers the protocol side; this pins the parser).
        val ten = MeasuringBlocks.parseGroupResponse(
            0x17, byteArrayOf(0x00, 0x00, 0x00, 0x00, 0x55, 0x01, 0x8A.toByte(), 0x55, 0x01, 0x8A.toByte())
        )
        // 10-byte unknown group → 4 two-byte values, control bytes dropped.
        assertEquals(4, ten.size)
        assertEquals(0f, ten[0].value)

        val six = MeasuringBlocks.parseGroupResponse(
            0x17, byteArrayOf(0x55, 0x01, 0x8A.toByte(), 0x55, 0x01, 0x8A.toByte())
        )
        // 6-byte unknown group → 3 two-byte values.
        assertEquals(3, six.size)
        assertEquals(0x5501.toFloat(), six[0].value)
        assertEquals(0x8A55.toFloat(), six[1].value)
        assertEquals(0x018A.toFloat(), six[2].value)
    }
}
