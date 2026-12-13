package ru.mars.vag.service

import android.util.Log
import ru.mars.vag.model.MeasuringBlock
import ru.mars.vag.model.MeasuringBlocks
import ru.mars.vag.model.MeasuringValue
import ru.mars.vag.protocol.Kwp1281Interface
import ru.mars.vag.protocol.KwpSessionState

/**
 * Чтение групп измерений (Measuring Blocks) — аналог «Измеряемых групп» в
 * «Васе Диагносте».
 *
 * Работает поверх УЖЕ подключённого блока: подключение (initModule) —
 * обязанность экрана, потому что один и тот же сеанс используется и для
 * чтения ошибок, и для датчиков. Сервис только шлёт GROUP_READING и разбирает
 * ответ через [MeasuringBlocks].
 *
 * Важно: сырые байты ответа сохраняются в [MeasuringBlock.rawData] и попадают
 * в отчёт. Пока для блока нет проверенных определений полей, значения идут
 * позиционными метками A..D — так же, как в протоколе. Выдавать выдуманные
 * подписи вместо реальных запрещено: по ним ставят диагноз.
 */
class MeasuringService constructor(
    private val kwp1281: Kwp1281Interface
) {
    companion object {
        private const val TAG = "MeasuringService"

        /** Группы, которые есть у большинства ЭБУ VAG поколения Golf 4. */
        val COMMON_GROUPS: List<Int> = listOf(1, 2, 3, 4, 6, 10, 11, 13, 15, 16, 22, 115)

        /** Предел ширины одной группы — защита от мусорного ответа. */
        private const val MAX_PAYLOAD_BYTES = 32
    }

    /** Готов ли протокол к чтению (сессия установлена). */
    fun isReady(): Boolean = kwp1281.sessionState.value == KwpSessionState.CONNECTED

    /**
     * Прочитать одну группу.
     *
     * @return разобранный блок либо ошибка с человекочитаемой причиной.
     */
    suspend fun readGroup(groupNumber: Int): Result<MeasuringBlock> {
        if (groupNumber < 0 || groupNumber > 255) {
            return Result.failure(IllegalArgumentException("Группа вне диапазона 0..255: $groupNumber"))
        }
        if (!isReady()) {
            return Result.failure(IllegalStateException("Блок не подключён — датчики не прочитать"))
        }
        val payload = kwp1281.readGroup(groupNumber)
            ?: return Result.failure(IllegalStateException("Блок не ответил на запрос группы $groupNumber"))
        if (payload.isEmpty()) {
            return Result.failure(IllegalStateException("Пустой ответ на группу $groupNumber"))
        }
        if (payload.size > MAX_PAYLOAD_BYTES) {
            Log.w(TAG, "Group $groupNumber answered ${payload.size} bytes — обрезаю")
        }
        val trimmed = if (payload.size > MAX_PAYLOAD_BYTES) payload.copyOf(MAX_PAYLOAD_BYTES) else payload
        val values = MeasuringBlocks.parseGroupResponse(groupNumber, trimmed)
        return Result.success(MeasuringBlock(groupNumber = groupNumber, rawData = trimmed, values = values))
    }

    /**
     * Прочитать несколько групп подряд. Первая ошибка не обрывает остальные:
     * недоступная группа попадает в результат как [GroupReadResult.Failed].
     */
    suspend fun readGroups(groupNumbers: List<Int>): List<GroupReadResult> =
        groupNumbers.map { group ->
            if (!isReady()) {
                GroupReadResult.Failed(group, "Блок не подключён")
            } else {
                readGroup(group).fold(
                    onSuccess = { GroupReadResult.Ok(it) },
                    onFailure = { GroupReadResult.Failed(group, it.message ?: "Не удалось прочитать") },
                )
            }
        }

    /** Итог чтения одной группы в пачке. */
    sealed class GroupReadResult {
        abstract val group: Int

        data class Ok(val block: MeasuringBlock) : GroupReadResult() {
            override val group: Int get() = block.groupNumber
        }

        data class Failed(override val group: Int, val reason: String) : GroupReadResult()
    }
}

/**
 * Чистое форматирование значений группы в строки экрана и отчёта.
 * Вынесено из Activity: проверяется JVM-тестами без Android.
 */
object MeasuringFormat {

    /** «A: 840 об/мин» — подпись, значение с единицей. */
    fun line(value: MeasuringValue): String {
        val formatted = value.formatted
        val label = value.label.ifBlank { "Значение" }
        return if (formatted.isBlank()) "$label: —" else "$label: $formatted"
    }

    /** Строки группы целиком; пустой список значений даёт честное «нет данных». */
    fun lines(block: MeasuringBlock): List<String> =
        if (block.values.isEmpty()) listOf("Группа ${block.groupNumber}: блок вернул пустой ответ")
        else block.values.map(::line).let { listOf("Группа ${block.groupNumber}") + it }

    /** Текстовый снимок группы для отчёта на сервер. */
    fun reportText(block: MeasuringBlock): String {
        val head = "Группа ${block.groupNumber} — сырые байты: ${hex(block.rawData)}"
        if (block.values.isEmpty()) return "$head\n  (значений не разобрано)"
        return buildString {
            appendLine(head)
            block.values.forEach { appendLine("  ${line(it)} · raw ${hex(it.rawBytes)}") }
        }.trimEnd()
    }

    fun hex(bytes: ByteArray): String =
        if (bytes.isEmpty()) "—" else bytes.joinToString(" ") { "%02X".format(it) }
}
