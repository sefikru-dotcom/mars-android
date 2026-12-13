package ru.mars.vag.service

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FaultCodeLookupTest {

    @Test
    fun `normalizer pads valid VAG codes to five digits`() {
        assertEquals("00532", FaultCodeLookup.normalizeCode("532"))
        assertEquals("00532", FaultCodeLookup.normalizeCode(" 00532 "))
        assertEquals("16394", FaultCodeLookup.normalizeCode("16394"))
    }

    @Test
    fun `normalizer rejects non numeric and overlong input`() {
        assertNull(FaultCodeLookup.normalizeCode("P0562"))
        assertNull(FaultCodeLookup.normalizeCode("12-345"))
        assertNull(FaultCodeLookup.normalizeCode("123456"))
        assertNull(FaultCodeLookup.normalizeCode(""))
    }

    @Test
    fun `lookup preserves five digit code and bilingual 00532 regression`() = runTest {
        val lookup = FaultCodeLookup(
            """{
                "codes": [
                    { "code": "00532", "ru": "Напряжение питания — слишком низкое", "en": "Supply voltage B+ — signal too low" },
                    { "code": "01276", "ru": "Гидравлический насос ABS V64 — неисправность", "en": "ABS hydraulic pump V64 — malfunction" },
                    { "code": "00588", "ru": "Пиропатрон подушки безопасности водителя N95 — сопротивление слишком высокое", "en": "Driver airbag igniter N95 — resistance too high" },
                    { "code": "01317", "ru": "Комбинация приборов J285 — нет связи", "en": "Instrument cluster J285 — no communication" },
                    { "code": "00928", "ru": "Привод центрального замка двери водителя F220 — неисправность", "en": "Driver door central locking motor F220 — malfunction" }
                ]
            }"""
        )

        val voltage = lookup.find("532")
        assertEquals("00532", voltage?.code)
        assertEquals("Напряжение питания — слишком низкое", voltage?.russian)
        assertEquals("Supply voltage B+ — signal too low", voltage?.english)
        assertEquals("ABS hydraulic pump V64 — malfunction", lookup.find("01276")?.english)
        assertEquals("Driver airbag igniter N95 — resistance too high", lookup.find("588")?.english)
        assertEquals("Instrument cluster J285 — no communication", lookup.find("1317")?.english)
        assertEquals("Driver door central locking motor F220 — malfunction", lookup.find("928")?.english)
        assertNull(lookup.find("99999"))
    }

    @Test
    fun `bundled reference has more than one hundred twenty bilingual entries`() {
        val asset = java.io.File("src/main/assets/vag_fault_code_lookup.json")
        val text = asset.readText()
        assertTrue(Regex("\\\"code\\\"").findAll(text).count() >= 120)
        assertTrue(text.contains("\"code\": \"00532\""))
        assertTrue(text.contains("\"en\""))
        assertTrue(text.contains("\"ru\""))
    }

    // ── v3.15.0: new codes added to the bundled reference ───────────────────

    @Test
    fun `newly added common codes resolve bilingually`() = runTest {
        val lookup = FaultCodeLookup(
            """{
                "codes": [
                    { "code": "00190", "ru": "Датчик частоты вращения двигателя G28 — нет сигнала", "en": "Engine speed sensor G28 — no signal" },
                    { "code": "17544", "ru": "Адаптация топливоподачи, банк 1 — система слишком бедная", "en": "Fuel trim bank 1 — system too lean" },
                    { "code": "16501", "ru": "Датчик температуры охлаждающей жидкости G62 — низкий сигнал", "en": "Coolant temperature sensor G62 — signal too low" },
                    { "code": "01117", "ru": "Генератор — напряжение на клемме DF вне допустимого диапазона", "en": "Alternator DF terminal — signal out of range" },
                    { "code": "00532", "ru": "Напряжение питания — слишком низкое", "en": "Supply voltage B+ — signal too low" }
                ]
            }"""
        )

        assertEquals("Engine speed sensor G28 — no signal", lookup.find("190")?.english)
        assertEquals("Fuel trim bank 1 — system too lean", lookup.find("17544")?.english)
        assertEquals("Coolant temperature sensor G62 — signal too low", lookup.find("16501")?.english)
        assertEquals("Alternator DF terminal — signal out of range", lookup.find("1117")?.english)
        // Regression: the 00532 lookup must keep working alongside new codes.
        assertEquals("Напряжение питания — слишком низкое", lookup.find("00532")?.russian)
    }

    @Test
    fun `bundled asset contains every newly added code`() {
        val text = java.io.File("src/main/assets/vag_fault_code_lookup.json").readText()
        val added = listOf("00190", "00540", "00543", "00544", "00578", "01117", "01262",
            "01423", "16486", "16487", "16500", "16501", "16502", "16705", "17544", "17545",
            "17950", "18034")
        added.forEach { code ->
            assertTrue("bundled reference must contain $code", text.contains("\"code\": \"$code\""))
        }
    }

    // ── v3.16.0: asset extension + structural validation ────────────────────

    @Test
    fun `bundled asset is structurally valid json and grew past the v315 baseline`() = runTest {
        val text = java.io.File("src/main/assets/vag_fault_code_lookup.json").readText()
        // Real JSON parse (kotlinx.serialization inside the lookup) — this
        // fails on unbalanced braces, trailing commas or broken escapes.
        val lookup = FaultCodeLookup(text)
        // 00532 regression must survive every extension (урок v3.15.0).
        val voltage = lookup.find("00532")
        assertEquals("00532", voltage?.code)
        assertEquals("Напряжение питания — слишком низкое", voltage?.russian)
        assertEquals("Supply voltage B+ — signal too low", voltage?.english)

        assertTrue(Regex("\\\"code\\\"").findAll(text).count() >= 135)
    }

    @Test
    fun `newly added v316 codes resolve bilingually`() = runTest {
        val lookup = FaultCodeLookup(
            """{
                "codes": [
                    { "code": "00518", "ru": "Потенциометр дроссельной заслонки G69 — недостоверный сигнал", "en": "Throttle valve potentiometer G69 — implausible signal" },
                    { "code": "00533", "ru": "Регулирование холостого хода — предел адаптации превышен", "en": "Idle speed control — adaptation limit exceeded" },
                    { "code": "00542", "ru": "Датчик подъёма иглы форсунки G80 — неисправность", "en": "Needle lift sender G80 — malfunction" },
                    { "code": "00625", "ru": "Сигнал скорости автомобиля — нет сигнала", "en": "Vehicle speed signal — no signal" },
                    { "code": "00741", "ru": "Контроль педали тормоза — недостоверный сигнал", "en": "Brake pedal monitoring — implausible signal" },
                    { "code": "16485", "ru": "Датчик массового расхода воздуха G70 — недостоверный сигнал", "en": "Mass air flow sensor G70 — implausible signal" },
                    { "code": "00532", "ru": "Напряжение питания — слишком низкое", "en": "Supply voltage B+ — signal too low" }
                ]
            }"""
        )

        assertEquals("Throttle valve potentiometer G69 — implausible signal", lookup.find("518")?.english)
        assertEquals("Idle speed control — adaptation limit exceeded", lookup.find("533")?.english)
        assertEquals("Needle lift sender G80 — malfunction", lookup.find("542")?.english)
        assertEquals("Vehicle speed signal — no signal", lookup.find("625")?.english)
        assertEquals("Brake pedal monitoring — implausible signal", lookup.find("741")?.english)
        assertEquals("Mass air flow sensor G70 — implausible signal", lookup.find("16485")?.english)
        // 00532 regression lives alongside every extension.
        assertEquals("Напряжение питания — слишком низкое", lookup.find("532")?.russian)
    }

    @Test
    fun `bundled asset contains every v316 addition`() {
        val text = java.io.File("src/main/assets/vag_fault_code_lookup.json").readText()
        val added = listOf("00518", "00522", "00527", "00530", "00533", "00542", "00560",
            "00625", "00741", "16485", "16505")
        added.forEach { code ->
            assertTrue("bundled reference must contain $code", text.contains("\"code\": \"$code\""))
        }
    }

    // ── v3.17.0: asset extension 137 → 157 + structural validation ───────────

    @Test
    fun `bundled asset is structurally valid json and grew past the v316 baseline`() = runTest {
        val text = java.io.File("src/main/assets/vag_fault_code_lookup.json").readText()
        // Real JSON parse (kotlinx.serialization inside the lookup) — this
        // fails on unbalanced braces, trailing commas or broken escapes.
        val lookup = FaultCodeLookup(text)
        // 00532 regression must survive every extension (урок v3.15.0).
        val voltage = lookup.find("00532")
        assertEquals("00532", voltage?.code)
        assertEquals("Напряжение питания — слишком низкое", voltage?.russian)
        assertEquals("Supply voltage B+ — signal too low", voltage?.english)

        assertTrue(Regex("\\\"code\\\"").findAll(text).count() >= 150)
    }

    @Test
    fun `newly added v317 codes resolve bilingually`() = runTest {
        val lookup = FaultCodeLookup(
            """{
                "codes": [
                    { "code": "01252", "ru": "Форсунка цилиндра 4 N33 — неисправность", "en": "Cylinder 4 injector N33 — malfunction" },
                    { "code": "01259", "ru": "Реле топливного насоса J17 — обрыв / короткое замыкание", "en": "Fuel pump relay J17 — open circuit / short circuit" },
                    { "code": "16514", "ru": "Подогрев лямбда-зонда, ряд 1 / датчик 1 — неисправность цепи", "en": "Oxygen sensor heater bank 1 sensor 1 — circuit malfunction" },
                    { "code": "16555", "ru": "Ряд 1, топливоподача — смесь слишком бедная", "en": "Fuel trim bank 1 — system too lean" },
                    { "code": "16711", "ru": "Датчик детонации 1 G61 — низкий уровень сигнала", "en": "Knock sensor 1 G61 — signal too low" },
                    { "code": "16885", "ru": "Датчик скорости автомобиля — недостоверный сигнал", "en": "Vehicle speed sensor — implausible signal" },
                    { "code": "65535", "ru": "Блок управления — неисправен", "en": "Control module — defective" },
                    { "code": "00532", "ru": "Напряжение питания — слишком низкое", "en": "Supply voltage B+ — signal too low" }
                ]
            }"""
        )

        assertEquals("Cylinder 4 injector N33 — malfunction", lookup.find("1252")?.english)
        assertEquals("Fuel pump relay J17 — open circuit / short circuit", lookup.find("01259")?.english)
        assertEquals("Oxygen sensor heater bank 1 sensor 1 — circuit malfunction", lookup.find("16514")?.english)
        assertEquals("Fuel trim bank 1 — system too lean", lookup.find("16555")?.english)
        assertEquals("Knock sensor 1 G61 — signal too low", lookup.find("16711")?.english)
        assertEquals("Vehicle speed sensor — implausible signal", lookup.find("16885")?.english)
        // 65535 is already five digits — normalizeCode must pass it through.
        assertEquals("Control module — defective", lookup.find("65535")?.english)
        // 00532 regression lives alongside every extension.
        assertEquals("Напряжение питания — слишком низкое", lookup.find("532")?.russian)
    }

    @Test
    fun `bundled asset contains every v317 addition`() {
        val text = java.io.File("src/main/assets/vag_fault_code_lookup.json").readText()
        val added = listOf("01179", "01250", "01251", "01252", "01259", "16490", "16496",
            "16497", "16506", "16510", "16514", "16519", "16555", "16556", "16711", "16712",
            "16716", "16717", "16885", "65535")
        added.forEach { code ->
            assertTrue("bundled reference must contain $code", text.contains("\"code\": \"$code\""))
        }
    }
}
