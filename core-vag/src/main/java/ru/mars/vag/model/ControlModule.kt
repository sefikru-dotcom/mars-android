package ru.mars.vag.model

/**
 * Represents a control module (ECU/block) in the vehicle.
 */
data class ControlModule(
    /** KWP1281 module address byte (e.g. 0x01 = Engine) */
    val address: Int,
    /** Human-readable name */
    val name: String,
    /** Protocol type used by this module */
    val protocol: ModuleProtocol = ModuleProtocol.KWP1281,
    /** Whether the module responded during scan */
    val isPresent: Boolean = false,
    /** Module identification string (from CONNECT response) */
    val identification: String? = null,
    /** Part number (e.g. "06A 906 032") */
    val partNumber: String? = null,
    /** Coding value (e.g. "00031") */
    val coding: String? = null,
    /** Workshop code */
    val wsc: String? = null,
    /** Extra identification data */
    val extraId: String? = null,
    /** Whether we are currently connected to this module */
    val isConnected: Boolean = false
)

enum class ModuleProtocol {
    KWP1281,
    KWP2000
}

/**
 * Predefined module names for known VAG addresses.
 */
fun moduleNameForAddress(address: Int): String = when (address) {
    0x01 -> "Двигатель"
    0x02 -> "Коробка передач"
    0x03 -> "ABS"
    0x08 -> "Климат-контроль"
    0x15 -> "Подушки безопасности"
    0x16 -> "Рулевая колонка"
    0x17 -> "Приборная панель"
    0x22 -> "Полный привод (Haldex)"
    0x25 -> "Иммобилайзер"
    0x35 -> "Центральный замок"
    0x46 -> "Система комфорта"
    0x55 -> "Корректор фар"
    0x56 -> "Радио"
    0x65 -> "Давление в шинах"
    0x76 -> "Парктроник"
    else -> "Блок 0x%02X".format(address)
}
