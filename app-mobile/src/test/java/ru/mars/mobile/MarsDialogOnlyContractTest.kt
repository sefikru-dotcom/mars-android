package ru.mars.mobile

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Единый слой диалогов: в `app-mobile` не должно быть системных `AlertDialog`.
 *
 * Правило владельца: «Никаких нативных alert/confirm/prompt — единый слой диалогов
 * проекта (нижний лист на телефоне, красный только для опасного)». Системный
 * `android.app.AlertDialog` на HyperOS приходит чужой плитой поверх живого фона,
 * не слушает палитру Марса и не даёт нужных тач-целей — это дефект вида, а не стиля.
 *
 * Тест сканирует production-исходники модуля. Маркер в комментарии («... а не
 * системный AlertDialog») допустим — ищем именно СОЗДАНИЕ `AlertDialog.Builder`,
 * то есть настоящий вызов, а не упоминание в тексте.
 */
class MarsDialogOnlyContractTest {

    private fun moduleSources(): List<File> {
        var dir: File? = File(".").absoluteFile
        while (dir != null) {
            val candidate = File(dir, "app-mobile/src/main")
            if (candidate.isDirectory) {
                return candidate.walkTopDown()
                    .filter { it.isFile && it.extension == "kt" }
                    .toList()
            }
            val nested = File(dir, "src/main")
            if (nested.isDirectory) {
                return nested.walkTopDown()
                    .filter { it.isFile && it.extension == "kt" }
                    .toList()
            }
            dir = dir.parentFile
        }
        throw AssertionError("Не найден каталог app-mobile/src/main")
    }

    @Test
    fun `в мобильном модуле нет системных AlertDialog`() {
        val offenders = moduleSources()
            .filter { source ->
                source.readLines().any { line ->
                    val code = line.substringBefore("//")
                    code.contains("AlertDialog.Builder") && !code.contains("MarsDialog")
                }
            }
            .map { it.name }
        assertTrue(
            "Системные AlertDialog запрещены — используй MarsDialog.show. Нарушения: $offenders",
            offenders.isEmpty(),
        )
    }
}
