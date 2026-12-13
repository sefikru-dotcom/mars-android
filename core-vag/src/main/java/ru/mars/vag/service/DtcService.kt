package ru.mars.vag.service

import android.util.Log
import ru.mars.vag.model.DtcRecord
import ru.mars.vag.model.parseDtcRecords
import ru.mars.vag.protocol.Kwp1281Constants
import ru.mars.vag.protocol.Kwp1281Interface
import ru.mars.vag.protocol.KwpSessionState
import ru.mars.vag.protocol.ParseResult

/**
 * Service for reading and clearing Diagnostic Trouble Codes (DTCs)
 * from VAG control modules via KWP1281.
 */
class DtcService constructor(
    private val kwp1281: Kwp1281Interface,
    private val dtcDatabase: DtcDatabase
) {
    companion object {
        private const val TAG = "DtcService"
    }

    /**
     * Read fault codes from the currently connected module.
     * Requires an active KWP1281 session.
     *
     * @return List of parsed DTC records, or empty list if none/no session
     */
    suspend fun readFaults(): Result<List<DtcRecord>> {
        if (kwp1281.sessionState.value != KwpSessionState.CONNECTED) {
            return Result.failure(IllegalStateException("Not connected to module"))
        }

        try {
            val result = kwp1281.sendBlock(Kwp1281Constants.Kwp1281Titles.READ_FAULTS)

            return when (result) {
                is ParseResult.Data -> {
                    val dtcs = parseDtcRecords(result.payload)
                    val enriched = dtcDatabase.enrich(*dtcs.toTypedArray())
                    Log.d(TAG, "Read ${enriched.size} fault codes")
                    Result.success(enriched)
                }
                is ParseResult.Error -> {
                    Result.failure(Exception(result.message))
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error reading faults: ${e.message}")
            return Result.failure(e)
        }
    }

    /**
     * Clear all fault codes from the currently connected module.
     * Requires an active KWP1281 session.
     *
     * @return true if clear command was sent successfully
     */
    suspend fun clearFaults(): Result<Boolean> {
        if (kwp1281.sessionState.value != KwpSessionState.CONNECTED) {
            return Result.failure(IllegalStateException("Not connected to module"))
        }

        try {
            val result = kwp1281.sendBlock(Kwp1281Constants.Kwp1281Titles.CLEAR_FAULTS)

            return when (result) {
                is ParseResult.Data -> {
                    Log.d(TAG, "Faults cleared successfully")
                    Result.success(true)
                }
                is ParseResult.Error -> {
                    // Some modules may NACK clear command — treat as failure
                    Log.w(TAG, "Faults clear rejected: ${result.message}")
                    Result.failure(Exception(result.message))
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error clearing faults: ${e.message}")
            return Result.failure(e)
        }
    }
}
