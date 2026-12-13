package ru.mars.vag.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MeasuringBlocksTest {

    @Test
    fun `group 001 decodes RPM coolant temperature and voltage`() {
        val block = MeasuringBlocks.parseEngineBlock(
            groupNumber = 1,
            rawData = byteArrayOf(
                0x0D, 0x20, // 3360 * 0.25 = 840 rpm
                0x00, 0x80.toByte(), // 128 * 0.75 - 48 = 48 C
                0x00, 0x00,
                0x30, 0x39  // 12345 * 0.001 = 12.345 V
            )
        )

        assertEquals(4, block.values.size)
        assertEquals("RPM", block.values[0].label)
        assertEquals("840 об/мин", block.values[0].formatted)
        assertEquals("Темп. ОЖ", block.values[1].label)
        assertEquals("48 °C", block.values[1].formatted)
        assertEquals("Напряжение", block.values[3].label)
        assertEquals("12.3 В", block.values[3].formatted)
    }

    @Test
    fun `undefined group uses generic big endian values`() {
        val block = MeasuringBlocks.parseEngineBlock(
            groupNumber = 77,
            rawData = byteArrayOf(0x00, 0x01, 0x01, 0x00, 0x7F, 0xFF.toByte())
        )

        assertEquals(listOf("Значение A", "Значение B", "Значение C"), block.values.map { it.label })
        assertEquals(listOf(1f, 256f, 32767f), block.values.map { it.value })
    }

    @Test
    fun `diesel group 101 retains its dedicated definitions`() {
        val block = MeasuringBlocks.parseEngineBlock(
            groupNumber = 101,
            rawData = byteArrayOf(0x0D, 0x20, 0x00, 0x64, 0x13, 0x88.toByte(), 0x00, 0x80.toByte())
        )

        assertEquals(listOf("RPM", "Впрыск", "Ход педали", "Темп. ОЖ"), block.values.map { it.label })
        assertEquals("840 об/мин", block.values[0].formatted)
        assertEquals("1 мг/ход", block.values[1].formatted)
        assertEquals("48 °C", block.values[3].formatted)
    }

    @Test
    fun `available groups always have a useful description`() {
        assertTrue(MeasuringBlocks.availableEngineGroups().containsAll(listOf(1, 101, 115)))
        MeasuringBlocks.availableEngineGroups().forEach { group ->
            assertTrue(MeasuringBlocks.groupDescription(group).isNotBlank())
        }
    }

    @Test
    fun `manual group keeps generic parse and US decimal formatting`() {
        val block = MeasuringBlocks.parseEngineBlock(
            groupNumber = 17,
            rawData = byteArrayOf(0x00, 0x01, 0x12, 0x34)
        )

        assertEquals(17, block.groupNumber)
        assertEquals(listOf("Значение A", "Значение B"), block.values.map { it.label })
        assertEquals("1.5 В", MeasuringValue("Напряжение", 1.5f, "В").formatted)
    }
}
