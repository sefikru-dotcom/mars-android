package ru.mars.vag.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mars.vag.model.MeasuringBlock
import ru.mars.vag.model.MeasuringValue

/**
 * Форматирование групп измерений — чистая логика, без Android и без кабеля.
 * Сервис чтения проверяется на реальном ЭБУ; здесь закреплён контракт вывода.
 */
class MeasuringFormatTest {

    private fun value(
        label: String,
        raw: Float,
        unit: String = "",
        divisor: Float = 1f,
        offset: Float = 0f,
        rawBytes: ByteArray = byteArrayOf(),
    ) = MeasuringValue(
        label = label,
        value = raw,
        unit = unit,
        divisor = divisor,
        offset = offset,
        rawBytes = rawBytes,
    )

    @Test
    fun `line formats label and value with unit`() {
        val text = MeasuringFormat.line(value("RPM", 3360f, "об/мин", divisor = 0.25f))
        assertEquals("RPM: 840 об/мин", text)
    }

    @Test
    fun `line handles fractional value`() {
        val text = MeasuringFormat.line(value("Напряжение", 13850f, "В", divisor = 0.001f))
        assertEquals("Напряжение: 13.9 В", text)
    }

    @Test
    fun `line falls back to dash when formatted is blank`() {
        val text = MeasuringFormat.line(MeasuringValue(label = "Пусто", value = 0f, unit = ""))
        assertTrue(text.startsWith("Пусто:"))
    }

    @Test
    fun `lines include the group header`() {
        val block = MeasuringBlock(
            groupNumber = 1,
            rawData = byteArrayOf(0x0D, 0x20),
            values = listOf(value("RPM", 3360f, "об/мин", divisor = 0.25f)),
        )
        val lines = MeasuringFormat.lines(block)
        assertEquals("Группа 1", lines[0])
        assertEquals("RPM: 840 об/мин", lines[1])
    }

    @Test
    fun `lines never invent values for an empty block`() {
        val block = MeasuringBlock(groupNumber = 99, rawData = byteArrayOf(), values = emptyList())
        val lines = MeasuringFormat.lines(block)
        assertEquals(1, lines.size)
        assertTrue(lines[0].contains("пустой ответ"))
    }

    @Test
    fun `reportText carries raw bytes so a failed decode stays diagnosable`() {
        val block = MeasuringBlock(
            groupNumber = 2,
            rawData = byteArrayOf(0x0D, 0x20, 0x00, 0x64),
            values = listOf(
                value("RPM", 3360f, "об/мин", divisor = 0.25f, rawBytes = byteArrayOf(0x0D, 0x20)),
            ),
        )
        val text = MeasuringFormat.reportText(block)
        assertTrue(text.contains("Группа 2"))
        assertTrue(text.contains("0D 20 00 64"))
        assertTrue(text.contains("RPM: 840 об/мин"))
        assertTrue(text.contains("raw 0D 20"))
    }

    @Test
    fun `reportText marks undecoded values explicitly`() {
        val text = MeasuringFormat.reportText(MeasuringBlock(7, byteArrayOf(0x01)))
        assertTrue(text.contains("значений не разобрано"))
        assertFalse(text.contains("RPM"))
    }

    @Test
    fun `hex formats empty bytes as dash`() {
        assertEquals("—", MeasuringFormat.hex(byteArrayOf()))
        assertEquals("0A FF", MeasuringFormat.hex(byteArrayOf(0x0A, 0xFF.toByte())))
    }
}
