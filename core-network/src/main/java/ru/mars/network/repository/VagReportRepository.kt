package ru.mars.network.repository

import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import ru.mars.network.http.HttpClients
import ru.mars.network.model.ConsumedDeviceCredential

/**
 * Отправка отчётов VAG-диагностики на сервер Марса.
 *
 * Серверный контракт (api/route_vag.py, POST /api/vag/report, device-Bearer):
 * тело — JSON-объект, ответ — `{"ok": true, "id": "...", "received_at": "...", "file": "..."}`.
 *
 * Отчёт уходит «сырым» текстом плюс структурированные данные (блоки, ошибки),
 * чтобы сервер мог и сохранить читаемый отчёт, и разобрать его машинно.
 *
 * Не бросает в UI: сбой сети возвращает [Result.failure], экран показывает
 * «отчёт не отправлен» и НЕ теряет локальную копию.
 */
class VagReportRepository(
    private val client: OkHttpClient = HttpClients.rest,
) {
    private val moshi = Moshi.Builder().build()
    private val mapType = Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    /**
     * @return серверный id принятого отчёта.
     */
    suspend fun sendReport(
        baseUrl: String,
        credential: ConsumedDeviceCredential,
        payload: VagReportPayload,
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val url = baseUrl.trimEnd('/') + "/api/vag/report"
            val body = moshi.adapter<Map<String, Any?>>(mapType)
                .toJson(payload.toWireMap())
                .toRequestBody(jsonMedia)
            val request = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer ${credential.accessToken}")
                .post(body)
                .build()
            client.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return@use Result.failure(
                        VagReportException("HTTP ${response.code}: ${text.take(200)}")
                    )
                }
                val id = parseReportId(text)
                    ?: return@use Result.failure(VagReportException("Сервер не вернул id отчёта"))
                Result.success(id)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /** Чистый разбор ответа — тестируется без сокета. */
    fun parseReportId(json: String): String? {
        val root = try {
            moshi.adapter<Map<String, Any?>>(mapType).fromJson(json)
        } catch (_: Exception) {
            null
        } ?: return null
        if (root["ok"] != true) return null
        return root["id"]?.toString()?.takeIf { it.isNotBlank() }
    }
}

class VagReportException(message: String) : Exception(message)

/**
 * Данные отчёта, независимые от Android: собираются экраном диагностики,
 * сериализуются в тело запроса.
 */
data class VagReportPayload(
    /** scan | faults | group | connection | log */
    val kind: String,
    val report: String,
    val platform: String = "",
    val carInfo: String = "",
    val moduleName: String = "",
    val moduleAddress: Int = 0,
    val appVersion: String = "",
    val klineMethod: String = "",
    val deviceModel: String = "",
    val generatedAt: String = "",
    val modules: List<VagModulePayload> = emptyList(),
    val dtcs: List<VagDtcPayload> = emptyList(),
    val groups: List<VagGroupPayload> = emptyList(),
) {
    fun toWireMap(): Map<String, Any?> = buildMap {
        put("kind", kind)
        put("report", report)
        put("platform", platform)
        put("carInfo", carInfo)
        put("moduleName", moduleName)
        put("moduleAddress", moduleAddress)
        put("appVersion", appVersion)
        put("klineMethod", klineMethod)
        put("deviceModel", deviceModel)
        put("generatedAt", generatedAt)
        put("modules", modules.map { it.toWireMap() })
        put("dtcs", dtcs.map { it.toWireMap() })
        put("groups", groups.map { it.toWireMap() })
    }
}

data class VagModulePayload(
    val address: Int,
    val name: String,
    val protocol: String = "",
    val partNumber: String = "",
    val identification: String = "",
    val coding: String = "",
    val wsc: String = "",
    val dtcs: List<VagDtcPayload> = emptyList(),
) {
    fun toWireMap(): Map<String, Any?> = mapOf(
        "address" to address,
        "name" to name,
        "protocol" to protocol,
        "partNumber" to partNumber,
        "identification" to identification,
        "coding" to coding,
        "wsc" to wsc,
        "dtcs" to dtcs.map { it.toWireMap() },
    )
}

data class VagDtcPayload(
    val code: String,
    val obd: String = "",
    val status: String = "",
    val description: String = "",
) {
    fun toWireMap(): Map<String, Any?> = mapOf(
        "code" to code,
        "obd" to obd,
        "status" to status,
        "description" to description,
    )
}

data class VagGroupPayload(
    val groupNumber: Int,
    val values: List<String> = emptyList(),
) {
    fun toWireMap(): Map<String, Any?> = mapOf(
        "group" to groupNumber,
        "values" to values,
    )
}
