package ru.mars.mobile

import ru.mars.network.model.SessionItem

/**
 * Заголовок строки диалога в списке (волна 39, паритет с WebUI).
 *
 * У субагента в базе `title` = NULL, поэтому сервер отдаёт всем воркерам
 * одинаковое служебное имя «Subagent Session» — в списке получался ряд
 * неотличимых строк. Настоящая тема работы ребёнка лежит в
 * `worker_status.goal` (её же показывает подпись [SubagentWorkLabelPolicy]);
 * заголовок строки обязан брать именно её.
 *
 * Политика чистая (без Android) и покрыта JVM-тестами: решение о тексте
 * строки не должно зависеть от того, какая Activity её рисует.
 */
object SessionRowTitle {

    /** Служебный серверный заголовок воркера: на экран не попадает. */
    const val SERVER_PLACEHOLDER = "Subagent Session"

    /** Нейтральная подпись, когда темы работы нет (глифов и английского не добавляем). */
    const val WORKER_FALLBACK = "Воркер"

    /** Пустой заголовок обычного диалога. */
    const val DIALOG_FALLBACK = "Новый диалог"

    /** Предел длины заголовка строки: дальше обрезаем, чтобы строка не разъезжалась. */
    const val MAX_CHARS = 64

    /**
     * Текст заголовка строки [session].
     *
     * - воркер ([SessionItem.isSubagent]) → тема из `worker_status.goal`,
     *   иначе [WORKER_FALLBACK]; служебное «Subagent Session» не показывается;
     * - обычный диалог → его `title`, пустой → [DIALOG_FALLBACK].
     */
    fun of(session: SessionItem): String {
        if (session.isSubagent) {
            val goal = session.workerStatus?.goal?.trim().orEmpty()
            if (goal.isNotEmpty()) return goal.take(MAX_CHARS).trim()
            return WORKER_FALLBACK
        }
        val title = session.title?.trim().orEmpty()
        if (title.isEmpty() || title.equals(SERVER_PLACEHOLDER, ignoreCase = true)) {
            return DIALOG_FALLBACK
        }
        return title
    }

    /** «1 воркер / 2 воркера / 5 воркеров»; 0 и меньше — пустая подпись. */
    fun workersLabel(count: Int): String {
        if (count <= 0) return ""
        return "$count ${pluralWorkers(count)}"
    }

    /** Есть ли что показывать в подписи счётчика. */
    fun showsWorkers(count: Int): Boolean = count > 0

    /** Русское склонение слова «воркер» (тот же алгоритм, что у [HomeChatPolicy.pluralDialogs]). */
    private fun pluralWorkers(n: Int): String {
        val mod10 = Math.abs(n) % 10
        val mod100 = Math.abs(n) % 100
        return when {
            mod10 == 1 && mod100 != 11 -> "воркер"
            mod10 in 2..4 && mod100 !in 12..14 -> "воркера"
            else -> "воркеров"
        }
    }
}
