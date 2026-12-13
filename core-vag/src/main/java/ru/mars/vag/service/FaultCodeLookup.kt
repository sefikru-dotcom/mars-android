package ru.mars.vag.service

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** A bilingual, local-only reference entry for a common VAG fault code. */
data class FaultCodeEntry(
    val code: String,
    val russian: String,
    val english: String
)

/**
 * Searchable local reference table used by the Diagnostic Console.
 *
 * This is intentionally separate from [DtcDatabase]: that database enriches ECU
 * responses with one concise description, while this table offers a deterministic
 * user-entered code lookup in Russian and English without a network connection.
 */
class FaultCodeLookup private constructor(
    private val databaseSource: () -> String,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    constructor(context: Context) : this({
        context.assets.open(DATABASE_FILE).bufferedReader(Charsets.UTF_8).use { it.readText() }
    })

    /**
     * Test-only and offline-parser constructor: avoids Android asset plumbing.
     *
     * Uses [Dispatchers.Unconfined] by default so unit tests stay deterministic and do not
     * touch the shared `Dispatchers.IO` pool (which is subject to order-dependent coroutine
     * contamination when a whole test suite shares one JVM). The production path keeps
     * `Dispatchers.IO`.
     */
    internal constructor(
        jsonText: String,
        ioDispatcher: CoroutineDispatcher = Dispatchers.Unconfined
    ) : this({ jsonText }, ioDispatcher)

    companion object {
        private const val TAG = "FaultCodeLookup"
        private const val DATABASE_FILE = "vag_fault_code_lookup.json"
        private val json = Json { ignoreUnknownKeys = true }

        /** Convert a VAG numeric code to its canonical five-digit representation. */
        fun normalizeCode(query: String): String? {
            val candidate = query.trim()
            if (!candidate.matches(Regex("\\d{1,5}"))) return null
            return candidate.toIntOrNull()?.toString()?.padStart(5, '0')
        }
    }

    private val loadMutex = Mutex()
    private var entries: Map<String, FaultCodeEntry> = emptyMap()
    private var isLoaded = false

    suspend fun find(query: String): FaultCodeEntry? {
        val code = normalizeCode(query) ?: return null
        ensureLoaded()
        return entries[code]
    }

    private suspend fun ensureLoaded() {
        if (isLoaded) return
        loadMutex.withLock {
            if (isLoaded) return
            entries = withContext(ioDispatcher) {
                try {
                    val root = json.parseToJsonElement(databaseSource()).jsonObject
                    val codes = root["codes"]?.jsonArray ?: JsonArray(emptyList())
                    codes.mapNotNull { item ->
                        val entry = item.jsonObject
                        val code = normalizeCode(entry["code"]?.jsonPrimitive?.content ?: return@mapNotNull null)
                            ?: return@mapNotNull null
                        val russian = entry["ru"]?.jsonPrimitive?.content ?: return@mapNotNull null
                        val english = entry["en"]?.jsonPrimitive?.content ?: return@mapNotNull null
                        FaultCodeEntry(code, russian, english)
                    }.associateBy(FaultCodeEntry::code)
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to load local fault-code lookup: ${e.message}")
                    emptyMap()
                }
            }
            isLoaded = true
            Log.d(TAG, "Loaded ${entries.size} local fault-code entries")
        }
    }
}
