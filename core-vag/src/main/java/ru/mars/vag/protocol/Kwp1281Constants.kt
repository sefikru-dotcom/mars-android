package ru.mars.vag.protocol

/**
 * KWP1281 protocol constants for VAG vehicles.
 * Based on blafusel.de documentation and domnulvlad/KLineKWP1281Lib.
 */
object Kwp1281Constants {
    /** Block title (command) bytes — KWP1281 */
    object Kwp1281Titles {
        /** Connect / Read ECU identification */
        const val CONNECT = 0x00.toByte()
        /** Read ROM / EEPROM */
        const val READ_ROM = 0x03.toByte()
        /** Output test (actuator diagnostics) */
        const val OUTPUT_TEST = 0x04.toByte()
        /** Clear fault codes */
        const val CLEAR_FAULTS = 0x05.toByte()
        /** Disconnect (end communication) */
        const val DISCONNECT = 0x06.toByte()
        /** Read fault codes */
        const val READ_FAULTS = 0x07.toByte()
        /** ACK from module */
        const val ACK = 0x09.toByte()
        /** Refuse / NACK from module */
        const val REFUSE = 0x0A.toByte()
        /** Recode (change coding) */
        const val RECODE = 0x10.toByte()
        /** Basic setting (alternative) */
        const val BASIC_SETTING_ALT = 0x11.toByte()
        /** Group reading (alternative) */
        const val GROUP_READING_ALT = 0x12.toByte()
        /** Adaptation read */
        const val ADAPTATION_READ = 0x21.toByte()
        /** Adaptation test */
        const val ADAPTATION_TEST = 0x22.toByte()
        /** Basic setting */
        const val BASIC_SETTING = 0x28.toByte()
        /** Group reading (measuring blocks) */
        const val GROUP_READING = 0x29.toByte()
        /** Adaptation save */
        const val ADAPTATION_SAVE = 0x2A.toByte()
        /** Login (security access) */
        const val LOGIN = 0x2B.toByte()

        // Response titles from module
        const val RESPONSE_ID_DATA = 0xF6.toByte()
        const val RESPONSE_ROM = 0xFD.toByte()
        const val RESPONSE_OUTPUT_TEST = 0xF5.toByte()
        const val RESPONSE_FAULT_CODES = 0xFC.toByte()
        const val RESPONSE_BASIC_SETTING = 0xF4.toByte()
        const val RESPONSE_GROUP_READING = 0xE7.toByte()
        const val RESPONSE_ADAPTATION = 0xE6.toByte()
    }

    /** Control module addresses for VAG K-Line */
    object ModuleAddresses {
        const val ENGINE = 0x01
        const val TRANSMISSION = 0x02
        const val ABS = 0x03
        const val HVAC = 0x08
        const val RADIO_ALT = 0x0F
        const val AIRBAG = 0x15
        const val STEERING = 0x16
        const val CLUSTER = 0x17
        const val GATEWAY = 0x19
        const val HALDEX = 0x22
        const val IMMOBILIZER = 0x25
        const val CENTRAL_LOCK = 0x35
        const val NAVIGATION = 0x37
        const val DOOR_DRIVER = 0x42
        const val COMFORT = 0x46
        const val SOUND = 0x47
        const val HEADLIGHT = 0x55
        const val RADIO = 0x56
        const val TIRE_PRESSURE = 0x65
        const val REAR_CLIMATE = 0x6C
        const val PARK_ASSIST = 0x76
        const val TELEPHONE = 0x77
    }

    /** Possible baud rates */
    object BaudRates {
        const val BR_10400 = 10400
        const val BR_9600 = 9600
        const val BR_4800 = 4800
        val ALL = intArrayOf(BR_10400, BR_9600, BR_4800)
    }
}

/** KWP1281 session state */
enum class KwpSessionState {
    DISCONNECTED,
    INITIALIZING,
    CONNECTED
}
