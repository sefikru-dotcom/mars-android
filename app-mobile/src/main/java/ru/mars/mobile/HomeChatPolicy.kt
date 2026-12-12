package ru.mars.mobile

import ru.mars.network.model.SessionItem
import java.time.ZoneId

/**
 * Чистая политика блока «Чат» на главной (без Android — JVM-тесты
 * `HomeChatPolicyTest`).
 *
 * Блок показывает несколько последних диалогов с заголовком и временем,
 * число диалогов всего и признак живого хода. Вся логика упорядочивания и
 * форматирования — здесь; экран только рисует готовые строки.
 *
 * Правила продуктового контракта:
 * - живые диалоги ([LiveSessionPick.isLive]) идут выше обычных, потому что
 *   туда надо вернуться первым;
 * - внутри группы порядок — по свежести ([SessionRecency]), а не по порядку
 *   сервера: сервер отдаёт `updated_at` и epoch-числом, и ISO-строкой, и
 *   посимвольное сравнение ставило бы старую ISO-дату выше свежего числа;
 * - строк показываем не больше [MAX_ROWS], остаток — счётчиком в шапке;
 * - время — только «HH:mm» ([MessageTimePolicy.clockLabel]); диалог без
 *   распознанной даты получает пустую подпись, а не выдуманное «00:00».
 */
object HomeChatPolicy {

    /** Сколько строк диалогов показываем в блоке (остальное — счётчиком). */
    const val MAX_ROWS = 4

    /** Пустота, потому что загрузка ещё идёт: «ещё не знаем», а не «ничего нет». */
    const val EMPTY_LOADING = "Загружаю диалоги…"

    /** Пустота, потому что список не загрузился: причина — связь, а не отсутствие данных. */
    const val EMPTY_OFFLINE = "Нет связи — диалоги не загружены"

    /** Пустота по факту: связь есть, загрузка прошла, диалогов нет. */
    const val EMPTY_NO_SESSIONS = "Диалогов пока нет — начните новый чат"

    /**
     * Факт загрузки списка диалогов.
     *
     * Нужен экрану, чтобы отличить «данных нет» от «данных не получили»:
     * [ru.mars.network.repository.SessionRepository.getSessions] на неудачном HTTP
     * возвращает ПУСТОЙ список, а не исключение, поэтому различие существует
     * только здесь, на уровне политики экрана.
     */
    enum class LoadState {
        /** Запрос в полёте (первый заход или ручное обновление). */
        LOADING,

        /** Загрузка отработала (успех или честный пустой ответ сервера). */
        LOADED,

        /** Загрузка не удалась: сеть, сервер, таймаут. */
        FAILED,
    }

    /** Одна строка блока «Чат» для отрисовки. */
    data class Row(
        val sessionId: String,
        val title: String,
        /** Подпись времени «HH:mm» либо пусто, если дату не распознали. */
        val timeLabel: String,
        /** Идёт ли сейчас ход (canReattach или isStreaming). */
        val live: Boolean,
    )

    /** Снимок блока «Чат»: заголовок, строки, счётчик, признак живого хода. */
    data class Block(
        val title: String,
        val rows: List<Row>,
        /** «5 диалогов» в шапке; пусто, если диалогов нет. */
        val countLabel: String,
        /** Есть ли среди показанных (и вообще) живой ход. */
        val hasLive: Boolean,
        /**
         * Текст вместо строк, когда показать нечего: называет ПРИЧИНУ пустоты.
         * Пусто, если строки есть — тогда экран его не рисует.
         */
        val emptyText: String = "",
    )

    /**
     * Строит блок из списка диалогов.
     *
     * [zone] — зона для подписей времени: параметр существует, чтобы JVM-тест
     * проверял формат детерминированно, а не зависел от зоны машины CI.
     * Порядок всегда считается по [SessionRecency.millis], зоны не касаясь.
     */
    fun block(
        sessions: List<SessionItem>,
        zone: ZoneId = ZoneId.systemDefault(),
        loadState: LoadState = LoadState.LOADED,
    ): Block {
        // Волна 39: на главной только КОРНЕВЫЕ диалоги. Воркеры субагентов живут
        // внутри родителя в дереве списка — отдельной строкой на главной их нет,
        // иначе один запрос даёт четыре одинаковые «Subagent Session».
        val rootOnly = sessions.filter { it.parentSessionId.isNullOrBlank() && !it.isSubagent }
        val ordered = rootOnly
            .filter { it.id.isNotBlank() }
            .sortedWith(
                compareByDescending<SessionItem> { LiveSessionPick.isLive(it) }
                    .thenByDescending { SessionRecency.millis(it) }
            )
        val rows = ordered.take(MAX_ROWS).map { it.toRow(zone) }
        val live = ordered.firstOrNull(LiveSessionPick::isLive)
        return Block(
            title = "Чат",
            rows = rows,
            countLabel = if (ordered.isEmpty()) "" else "${ordered.size} ${pluralDialogs(ordered.size)}",
            hasLive = live != null,
            // Пустоту объясняем ТОЛЬКО когда строк нет: причина зависит от факта
            // загрузки, а не от количества данных на сервере.
            emptyText = if (rows.isEmpty()) emptyReason(loadState) else "",
        )
    }

    /**
     * Текст пустого блока по факту загрузки.
     *
     * «Диалогов пока нет» в офлайне с пустым кэшем — ложь: список не загружен,
     * а не пуст. Разница важна: человек делает вывод, что диалоги пропали,
     * хотя достаточно вернуть связь.
     */
    fun emptyReason(loadState: LoadState): String = when (loadState) {
        LoadState.LOADING -> EMPTY_LOADING
        LoadState.FAILED -> EMPTY_OFFLINE
        LoadState.LOADED -> EMPTY_NO_SESSIONS
    }

    /** Строка диалога: заголовок без пустоты, время, признак живости. */
    fun row(session: SessionItem, zone: ZoneId = ZoneId.systemDefault()): Row =
        session.toRow(zone)

    private fun SessionItem.toRow(zone: ZoneId): Row = Row(
        sessionId = id,
        title = title?.takeIf { it.isNotBlank() } ?: "Диалог",
        timeLabel = MessageTimePolicy.clockLabel(SessionRecency.millis(this), zone) ?: "",
        live = LiveSessionPick.isLive(this),
    )

    /** Русское склонение «диалог/диалога/диалогов». */
    fun pluralDialogs(n: Int): String {
        val mod10 = Math.abs(n) % 10
        val mod100 = Math.abs(n) % 100
        return when {
            mod10 == 1 && mod100 != 11 -> "диалог"
            mod10 in 2..4 && mod100 !in 12..14 -> "диалога"
            else -> "диалогов"
        }
    }

    /** Подпись «живого хода» для бейджа в шапке блока. */
    fun liveBadgeLabel(): String = "Идёт ход"
}
