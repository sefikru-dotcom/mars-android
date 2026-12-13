package ru.mars.vag.analysis

/**
 * Точка подключения анализа ошибок к серверу (AI-разбор DTC).
 *
 * В argo-unified эту роль играл `AiService`, который ходил напрямую через
 * `com.argo.common.ArgoHttpClient` + `HttpException` и брал endpoint/ключи из
 * `BuildConfig` приложения. В этом модуле ни argo-common, ни BuildConfig
 * хоста нет, поэтому сетевой слой сюда НЕ портирован: объявлен только
 * контракт. Реальная реализация (HTTP, ключи, провайдеры) — отдельная задача
 * на стороне mars-android, где уже есть свой сетевой стек (:core-network).
 *
 * Модуль работает без реализации: [NoopAnalysisClient] возвращает ошибку и
 * ничего не отправляет на сервер.
 */
interface VagAnalysisClient {

    /**
     * Разобрать ошибки одного блока.
     *
     * @param moduleName человекочитаемое имя блока (например «Двигатель»)
     * @param moduleAddress адрес блока KWP1281 (например 0x01)
     * @param dtcs ошибки блока в виде «код / OBD / статус / описание»
     * @param carInfo свободный текст про автомобиль (может быть пустым)
     * @return текст разбора либо ошибка; never-throw контракт — сбой сети
     *         должен приходить как [Result.failure], а не исключением.
     */
    suspend fun analyzeDtc(
        moduleName: String,
        moduleAddress: Int,
        dtcs: List<DtcInfo>,
        carInfo: String = ""
    ): Result<String>

    /** Разобрать текстовый дамп диагностики подключения. */
    suspend fun analyzeConnection(diagnostics: String): Result<String>

    /** Одна ошибка в терминах запроса к серверу. */
    data class DtcInfo(
        val code: String,
        val obd: String?,
        val status: String,
        val description: String?
    )
}

/**
 * Заглушка по умолчанию: анализатор не подключён. Ничего не пишет в сеть,
 * возвращает предсказуемую ошибку, чтобы UI показал «AI-разбор недоступен»
 * вместо падения.
 */
class NoopAnalysisClient : VagAnalysisClient {

    override suspend fun analyzeDtc(
        moduleName: String,
        moduleAddress: Int,
        dtcs: List<VagAnalysisClient.DtcInfo>,
        carInfo: String
    ): Result<String> = Result.failure(
        UnsupportedOperationException(
            "AI-анализ не подключён: назначьте VagAnalysisClient в VagCore.analysisClient"
        )
    )

    override suspend fun analyzeConnection(diagnostics: String): Result<String> = Result.failure(
        UnsupportedOperationException(
            "AI-анализ не подключён: назначьте VagAnalysisClient в VagCore.analysisClient"
        )
    )
}
