package ru.mars.mobile

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Выход из аккаунта стирает ВСЕ локальные файлы с пользовательским содержимым.
 *
 * Проверка — по фактическим источникам, а не по списку в голове: тест собирает имена
 * prefs-файлов, которые реально пишут пользовательские данные (текст ответа, заголовок
 * диалога, обрывок сообщения), и требует, чтобы каждый из них входил в
 * [AuthExitStores.PREFS_FILES]. Так новый экран не сможет завести приватный файл и
 * «забыть» его в cleanup-наборе — ровно этот дефект и случился с буфером прерванного
 * хода: его собственный KDoc обещал стирание через AuthExitStores, а файла там не было.
 */
class AuthExitCoverageTest {

    private fun source(relative: String): String {
        var dir: File? = File(".").absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.isFile) return candidate.readText()
            val nested = File(dir, "app-mobile/$relative")
            if (nested.isFile) return nested.readText()
            dir = dir.parentFile
        }
        throw AssertionError("Не найден исходник: $relative")
    }

    /**
     * Значение prefs-файла из исходника: либо строковый литерал, либо ссылка на
     * константу [AuthExitStores] (связанная форма — самая надёжная: расхождение имён
     * тогда ловит уже компилятор). Возвращает фактическое имя файла.
     */
    private fun prefsName(field: String, src: String, context: SourceContext): String {
        val regex = Regex("""$field\s*(?::\s*String)?\s*=\s*(.+)""")
        val raw = regex.find(src)?.groupValues?.get(1)?.trim()
            ?: throw AssertionError("${context.file}: не найдено поле $field")
        Regex(""""([^"]+)"""").find(raw)?.let { return it.groupValues[1] }
        val constant = Regex("""AuthExitStores\.([A-Z_]+)""").find(raw)?.groupValues?.get(1)
            ?: throw AssertionError("${context.file}: $field = $raw — ни литерал, ни константа AuthExitStores")
        return context.constantValue(constant)
    }

    private data class SourceContext(val file: String, val constantValue: (String) -> String)

    /**
     * Файлы, в которых лежит текст пользователя (не настройки и не кэш ключей):
     * буфер прерванного ответа и состояние виджета (заголовок диалога + обрывок сообщения).
     */
    @Test
    fun `буфер прерванного хода и состояние виджета входят в набор очистки`() {
        val stores = source("src/main/java/ru/mars/mobile/AuthExitStores.kt")
        val constants = Regex("""const val ([A-Z_]+)\s*=\s*"([^"]+)"""")
            .findAll(stores)
            .associate { it.groupValues[1] to it.groupValues[2] }

        val interruptedFile = "src/main/java/ru/mars/mobile/InterruptedTurnStore.kt"
        val widgetFile = "src/main/java/ru/mars/mobile/widget/MarsWidgetActionsPolicy.kt"

        val interruptedPrefs = prefsName(
            "PREFS_NAME", source(interruptedFile), SourceContext(interruptedFile, constants::getValue),
        )
        val widgetPrefs = prefsName(
            "STATE_PREFS", source(widgetFile), SourceContext(widgetFile, constants::getValue),
        )

        assertTrue(
            "Файл буфера прерванного ответа «$interruptedPrefs» содержит текст модели — " +
                "он обязан стираться при выходе из аккаунта",
            AuthExitStores.PREFS_FILES.contains(interruptedPrefs),
        )
        assertTrue(
            "Файл состояния виджета «$widgetPrefs» содержит заголовок диалога и обрывок " +
                "сообщения — он обязан стираться при выходе из аккаунта",
            AuthExitStores.PREFS_FILES.contains(widgetPrefs),
        )
    }

    @Test
    fun `в наборе очистки нет дублей и пустых имён`() {
        val files = AuthExitStores.PREFS_FILES
        assertTrue("имена файлов не должны повторяться", files.size == files.distinct().size)
        assertTrue("пустое имя файла очищать нечего", files.none { it.isBlank() })
    }
}
