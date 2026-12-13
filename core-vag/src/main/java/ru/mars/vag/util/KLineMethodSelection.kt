package ru.mars.vag.util

/**
 * Pure K-line control-method logic — no Android/USB dependencies so the
 * selection rules are unit-testable on the JVM.
 */

/**
 * One low-assertion observation of a candidate control line.
 *
 * [provesLow] is the ONLY accepted proof that a control line actually drives
 * the K-line down: a real break byte (0x00) must arrive on RX while the line
 * is held low.
 *
 * [ctrlChanged] (USB modem-status flags changed) and "some bytes arrived"
 * are deliberately NOT proof. Observed live on an FT232R KKL cable: RTS
 * flipped CTS/DSR (`ctrlChanged=true`) while RX stayed empty (0B) — the
 * cable's RTS pin is not wired to the K-line driver, yet the weak criterion
 * selected RTS and the whole scan produced 21 timeouts.
 */
class LineProbeResult(
    /** Bytes collected on RX while the line was asserted LOW. */
    val rxBytes: ByteArray,
    /** Modem-status input flags differed before/after the assertion (diagnostic only). */
    val ctrlChanged: Boolean
) {
    /** True only when real break bytes (0x00) were seen on RX. */
    val provesLow: Boolean
        get() = rxBytes.any { (it.toInt() and 0xFF) == 0x00 }

    fun preview(): String =
        rxBytes.take(4).joinToString(" ") { "%02X".format(it) }
}

/**
 * Chooses which control line is used for the 5-baud init.
 *
 * Strict priority: BREAK → DTR → DTR_INV → RTS → TX (echo).
 * BREAK goes first because on genuine FTDI KKL cables it is the only pin that
 * holds TX low through the transceiver, and the TX echo test has confirmed
 * the TX→K-line→RX path.
 *
 * If nothing is confirmed the decision is a failure — NOT a blind DTR
 * fallback. A blind fallback hides a dead cable behind 21 "ECU not
 * responding" timeouts.
 */
object KLineMethodSelector {

    /** Candidate lines in strict priority order (verified against RX break bytes). */
    val STRICT_ORDER: List<String> = listOf("BREAK", "DTR", "DTR_INV", "RTS")

    /** TX-emulated init: the only method that needs the TX echo test, not a held-low line. */
    const val TX_METHOD: String = "TX"

    /** User-facing reason when no control line reacts at all. */
    const val FAILURE_REASON: String = "кабель не реагирует: ни одна линия не тянет K-line вниз"

    sealed class Decision {
        /** [verified] is always true today — kept so the state model stays explicit. */
        data class Chosen(val method: String, val verified: Boolean) : Decision()

        /** Nothing confirmed: the scan must not be attempted. */
        data class Failed(val reason: String) : Decision()
    }

    /**
     * @param results per-method verdict from the strict cable self-test
     *        (keys: BREAK / DTR / DTR_INV / RTS / TX), see [STRICT_ORDER] and [TX_METHOD].
     */
    fun decide(results: Map<String, Boolean>): Decision {
        for (method in STRICT_ORDER) {
            if (results[method] == true) return Decision.Chosen(method, verified = true)
        }
        if (results[TX_METHOD] == true) return Decision.Chosen(TX_METHOD, verified = true)
        return Decision.Failed(FAILURE_REASON)
    }
}
