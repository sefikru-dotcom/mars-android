package ru.mars.vag.service

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.InputStreamReader

/**
 * Loads and caches the DTC (Diagnostic Trouble Code) description database.
 * The database is a JSON file in assets/dtc_database.json.
 */
class DtcDatabase constructor(
    private val context: Context
) {
    companion object {
        private const val TAG = "DtcDatabase"
        private const val DATABASE_FILE = "dtc_database.json"
        private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    }

    private var dtcMap: Map<String, String> = emptyMap()
    private var isLoaded = false

    /**
     * Load the DTC database from assets on IO dispatcher.
     * Thread-safe: only loads once, subsequent calls return cached data.
     */
    suspend fun load(): Map<String, String> {
        if (isLoaded) return dtcMap

        return withContext(Dispatchers.IO) {
            if (isLoaded) return@withContext dtcMap // Double-check under synchronization
            try {
                val inputStream = context.assets.open(DATABASE_FILE)
                val reader = InputStreamReader(inputStream, "UTF-8")
                val text = reader.readText()
                reader.close()
                val root = json.parseToJsonElement(text).jsonObject
                val dtcsObj = root["dtcs"]?.jsonObject ?: JsonObject(emptyMap())
                dtcMap = dtcsObj.mapValues { it.value.jsonPrimitive.content }
                isLoaded = true
                Log.d(TAG, "Loaded ${dtcMap.size} DTC descriptions")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to load DTC database: ${e.message}")
                dtcMap = emptyMap()
                isLoaded = true
            }
            dtcMap
        }
    }

    /**
     * Get description for a VAG DTC code from already-loaded cache.
     * Returns null if database hasn't been loaded yet — call load() first.
     */
    fun getDescription(vagCode: String): String? {
        val normalized = vagCode.trim().toIntOrNull()
            ?.takeIf { it in 0..99999 }
            ?.toString()
            ?.padStart(5, '0')
            ?: vagCode.trim()
        return dtcMap[normalized]
    }

    /**
     * Get description for an integer VAG code from cache.
     */
    fun getDescription(vagCode: Int): String? {
        return getDescription(vagCode.toString())
    }

    /**
     * Enrich DTC records with descriptions from the database.
     * Suspends to load the database on IO dispatcher if needed.
     */
    suspend fun enrich(vararg dtcRecords: ru.mars.vag.model.DtcRecord): List<ru.mars.vag.model.DtcRecord> {
        if (!isLoaded) load()
        return dtcRecords.map { dtc ->
            dtc.copy(description = dtc.description ?: getDescription(dtc.vagCode))
        }
    }

    /**
     * Reload the database (useful after updates).
     */
    suspend fun reload(): Map<String, String> {
        isLoaded = false
        return load()
    }
}
