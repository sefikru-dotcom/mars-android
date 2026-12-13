package ru.mars.vag.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DtcRecordTest {

    @Test
    fun `parser preserves VAG leading zeroes and stops at terminator`() {
        val records = parseDtcRecords(
            byteArrayOf(
                0x02, 0x14, 0x80.toByte(), // 532, status bit7=1 → active (MIL on), bit3=0 → not sporadic
                0xFF.toByte(), 0xFF.toByte(), 0x88.toByte(),
                0x04, 0xD2.toByte(), 0x00  // ignored after terminator
            )
        )

        assertEquals(1, records.size)
        assertEquals(532, records.single().code)
        assertEquals("00532", records.single().vagCode)
        assertEquals("P0532", records.single().obdCode)
        assertTrue(records.single().isActive)   // bit7 (0x80) set → active
        assertFalse(records.single().isSporadic) // bit3 (0x08) clear → not sporadic
    }

    @Test
    fun `parser decodes passive sporadic fault status`() {
        // status 0x88: bit7=1 (active) + bit3=1 (sporadic) — Вася показывает оба впрямую
        val records = parseDtcRecords(byteArrayOf(0x40, 0x0A, 0x88.toByte())) // 16394

        assertEquals("16394", records.single().vagCode)
        assertTrue(records.single().isActive)    // bit7 set → active
        assertTrue(records.single().isSporadic)  // bit3 set → sporadic
    }

    @Test
    fun `parser marks fault inactive when bit7 clear`() {
        // status 0x08: bit7=0 (not active) + bit3=1 (sporadic)
        val records = parseDtcRecords(byteArrayOf(0x40, 0x0A, 0x08.toByte()))

        assertFalse(records.single().isActive)
        assertTrue(records.single().isSporadic)
    }

    @Test
    fun `OBD approximation supports documented ranges only`() {
        assertEquals("P0001", DtcRecord.vagToObd(1))
        assertEquals("P9999", DtcRecord.vagToObd(9999))
        assertEquals("P0000", DtcRecord.vagToObd(10000))
        assertEquals("P0000", DtcRecord.vagToObd(20000))
        assertEquals("P0000", DtcRecord.vagToObd(30000))
        assertNull(DtcRecord.vagToObd(40000))
    }
}
