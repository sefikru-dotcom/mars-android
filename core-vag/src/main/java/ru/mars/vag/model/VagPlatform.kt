package ru.mars.vag.model

/**
 * VAG vehicle platform definitions.
 * Each platform defines which modules are expected, their addresses,
 * and protocol details.
 */
data class VagPlatform(
    val id: String,
    val name: String,
    val description: String,
    val years: String,
    val protocols: List<ModuleProtocol>,
    /** Module addresses relevant to this platform */
    val scanAddresses: IntArray,
    /** Known module hints for this platform */
    val moduleHints: Map<Int, String> = emptyMap()
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is VagPlatform) return false
        return id == other.id
    }

    override fun hashCode(): Int = id.hashCode()
}

/**
 * All supported VAG platforms.
 */
object VagPlatforms {
    /** Golf 4 / Bora (Mk4 platform, 1997-2006) */
    val GOLF_4 = VagPlatform(
        id = "mk4",
        name = "Golf 4 / Bora",
        description = "Платформа PQ34: Golf 4, Bora, Beetle, Audi A3 (8L), TT (8N), Seat Leon/Toledo, Skoda Octavia",
        years = "1997–2006",
        protocols = listOf(ModuleProtocol.KWP1281),
        // Полная карта блоков шасси 1J (Golf/Bora IV) как в «Вася Диагност» (AutoScan.txt):
        // 01,02,03,08,15,16,17,19,22,29,35,36,37,39,46,47,55,56,57,75,76 — 21 адрес.
        // 0x25 (иммобилайзер) убран: его нет в AutoScan.txt Васи для 1J; на PQ34
        // иммо опрашивается через 0x17/0x25 опционально, но в авто-скан не входит.
        scanAddresses = intArrayOf(0x01, 0x02, 0x03, 0x08, 0x15, 0x16, 0x17, 0x19, 0x22, 0x29, 0x35, 0x36, 0x37, 0x39, 0x46, 0x47, 0x55, 0x56, 0x57, 0x75, 0x76),
        moduleHints = mapOf(
            0x01 to "Двигатель (ME7.x / EDC15 / 1.4/1.6/1.8T/1.9TDI)",
            0x03 to "ABS (MK20 / MK60)",
            0x15 to "Подушки безопасности",
            0x17 to "Приборная панель (IMMO-3)",
            0x19 to "CAN-шлюз (Gateway)",
            0x29 to "Радио/навигация",
            0x36 to "Сиденье водителя",
            0x37 to "Навигация",
            0x39 to "Парковочная система",
            0x46 to "Комфорт (стеклоподъёмники, ЦЗ)",
            0x47 to "Звуковая система",
            0x57 to "ТВ/телефон",
            0x75 to "Экстренный вызов (Telematik)"
        )
    )

    /** Golf 5 / Jetta (Mk5 platform, 2003-2009) */
    val GOLF_5 = VagPlatform(
        id = "mk5",
        name = "Golf 5 / Jetta / Passat B6",
        description = "Платформа PQ35: Golf 5/6, Jetta, Eos, Scirocco, Passat B6, Tiguan, Audi A3 (8P), TT (8J)",
        years = "2003–2014",
        protocols = listOf(ModuleProtocol.KWP1281, ModuleProtocol.KWP2000),
        scanAddresses = intArrayOf(0x01, 0x02, 0x03, 0x08, 0x09, 0x15, 0x16, 0x17, 0x19, 0x22, 0x25, 0x42, 0x44, 0x46, 0x52, 0x55, 0x56, 0x62, 0x72, 0x76),
        moduleHints = mapOf(
            0x09 to "Блок управления бортовой сети (BCM)",
            0x19 to "CAN-шлюз",
            0x42 to "Дверь водителя",
            0x44 to "Усилитель руля",
            0x52 to "Дверь пассажира"
        )
    )

    /** Audi A4 B6/B7 (2000-2008) */
    val AUDI_A4_B6 = VagPlatform(
        id = "audi_a4_b6",
        name = "Audi A4 (B6/B7)",
        description = "Платформа PL46: Audi A4 B6/B7, Audi A6 C5 рестайлинг",
        years = "2000–2008",
        protocols = listOf(ModuleProtocol.KWP1281, ModuleProtocol.KWP2000),
        scanAddresses = intArrayOf(0x01, 0x02, 0x03, 0x08, 0x09, 0x15, 0x16, 0x17, 0x19, 0x25, 0x34, 0x36, 0x37, 0x46, 0x55, 0x56, 0x57, 0x65, 0x75, 0x76),
        moduleHints = mapOf(
            0x34 to "Пневмоподвеска (A6)",
            0x36 to "Сиденье водителя",
            0x57 to "ТВ-тюнер",
            0x75 to "Экстренный вызов (Telematik)"
        )
    )

    /** Passat B5 / Audi A4 B5 (1996-2005) */
    val PASSAT_B5 = VagPlatform(
        id = "passat_b5",
        name = "Passat B5 / Audi A4 B5",
        description = "Платформа PL45/PL46: Passat B5/B5.5, Audi A4 B5, Audi A6 C5, Skoda Superb (1-е поколение)",
        years = "1996–2005",
        protocols = listOf(ModuleProtocol.KWP1281),
        scanAddresses = intArrayOf(0x01, 0x02, 0x03, 0x08, 0x15, 0x17, 0x22, 0x25, 0x35, 0x46, 0x55, 0x56, 0x76),
        moduleHints = mapOf(
            0x01 to "Двигатель (ME7.x / EDC15 / V6/V8)",
            0x03 to "ABS/ESP (Bosch 5.3/5.7)"
        )
    )

    /** Transporter T4/T5 */
    val TRANSPORTER = VagPlatform(
        id = "transporter",
        name = "Transporter / Multivan (T4/T5)",
        description = "Volkswagen Transporter T4, T5, Caravelle, Multivan, California",
        years = "1990–2015",
        protocols = listOf(ModuleProtocol.KWP1281, ModuleProtocol.KWP2000),
        scanAddresses = intArrayOf(0x01, 0x02, 0x03, 0x08, 0x09, 0x15, 0x17, 0x18, 0x19, 0x22, 0x25, 0x35, 0x46, 0x56, 0x76),
        moduleHints = mapOf(
            0x18 to "Автономный отопитель",
            0x22 to "Полный привод (Syncro/4Motion)"
        )
    )

    /** Skoda Octavia / Fabia */
    val SKODA = VagPlatform(
        id = "skoda",
        name = "Skoda (Octavia / Fabia / Superb)",
        description = "Skoda Octavia A4/A5, Fabia, Superb, Roomster, Yeti",
        years = "1999–2015",
        protocols = listOf(ModuleProtocol.KWP1281, ModuleProtocol.KWP2000),
        scanAddresses = intArrayOf(0x01, 0x02, 0x03, 0x08, 0x09, 0x15, 0x17, 0x19, 0x25, 0x35, 0x46, 0x55, 0x56, 0x76),
        moduleHints = emptyMap()
    )

    /** All platforms list */
    val ALL = listOf(GOLF_4, GOLF_5, PASSAT_B5, AUDI_A4_B6, TRANSPORTER, SKODA)

    /** Find platform by ID */
    fun find(id: String): VagPlatform? = ALL.find { it.id == id }

    /** Default platform */
    fun default(): VagPlatform = GOLF_4
}
