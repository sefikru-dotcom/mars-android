package ru.mars.mobile

/**
 * Дамп дерева View в XML — источник геометрии для аудита вёрстки.
 *
 * Зачем свой рендер вместо `uiautomator dump`: instrumentation держит
 * UiAutomation, и ЛЮБОЙ внешний вызов `uiautomator dump` падает с
 * `IllegalStateException: UiAutomationService ... already registered!`. Проверено
 * логом прогона 48969472703: кадры снимаются, а XML-дампов нет ни одного, из-за
 * чего все замеры приходилось делать по уменьшенному PNG — а там и модель, и
 * человек одинаково ошибаются в координатах.
 *
 * Поэтому дерево обходит сам тест (у него UiAutomation уже открыта), а этот класс
 * отвечает только за ФОРМАТ: чистая функция без Android-зависимостей, чтобы
 * покрыть её обычным JVM-тестом. Совместимость с `uiautomator dump` сознательная:
 * корень `<hierarchy>`, узлы `<node>`, bounds в пикселях экрана — такой файл
 * читается теми же инструментами разбора, что и прежние дампы.
 */
object UiTreeDumpPolicy {

    /** Сколько символов текста/описания оставлять в строке: дамп не должен раздуваться. */
    const val MAX_TEXT_CHARS = 160

    /** Отступ на уровень глубины, пробелов. */
    private const val INDENT = "  "

    /**
     * Один узел дерева.
     *
     * @param depth глубина от корня (0 — корень).
     * @param left/right/top/bottom координаты в пикселях экрана.
     * @param className полное имя класса; печатается без пакета.
     * @param text видимый текст; пустая строка — атрибут не печатается.
     * @param contentDescription описание для доступности; пустое — не печатается.
     * @param clickable узел принимает касания.
     * @param visible узел реально виден (не GONE/INVISIBLE и имеет ненулевую площадь).
     */
    data class Node(
        val depth: Int,
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int,
        val className: String,
        val text: String = "",
        val contentDescription: String = "",
        val clickable: Boolean = false,
        val visible: Boolean = true,
    )

    /** Готовый XML-документ с корнем `<hierarchy>`. */
    fun render(nodes: List<Node>): String = buildString {
        appendLine("<hierarchy>")
        nodes.forEach { node ->
            append(INDENT.repeat(node.depth.coerceAtLeast(0) + 1))
            append("<node ")
            append("class=\"").append(escape(shortName(node.className))).append("\" ")
            append("bounds=\"[").append(node.left).append(',').append(node.top)
            append("][").append(node.right).append(',').append(node.bottom).append("]\"")
            if (node.text.isNotEmpty()) append(" text=\"").append(escape(clip(node.text))).append("\"")
            if (node.contentDescription.isNotEmpty()) {
                append(" desc=\"").append(escape(clip(node.contentDescription))).append("\"")
            }
            if (node.clickable) append(" click=\"true\"")
            if (!node.visible) append(" hidden=\"true\"")
            appendLine("/>")
        }
        appendLine("</hierarchy>")
    }

    /** Имя класса без пакета: «android.widget.ImageButton» → «ImageButton». */
    private fun shortName(full: String): String = full.substringAfterLast('.')

    /** Усечение длинного текста с многоточием: одна новость не должна весить килобайты. */
    private fun clip(value: String): String =
        if (value.length <= MAX_TEXT_CHARS) value else value.take(MAX_TEXT_CHARS) + "…"

    /**
     * Экранирование под XML-атрибут. Порядок важен: сначала `&`, иначе готовые
     * сущности (`&quot;`) экранируются повторно и превращаются в мусор.
     */
    private fun escape(value: String): String = value
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("\n", " ")
}
