package ru.mars.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Дамп иерархии экрана — источник геометрии для аудита вёрстки.
 *
 * Зачем политика, а не «просто обойти дерево»: `uiautomator dump` снаружи теста
 * НЕ работает — instrumentation уже держит UiAutomation, и внешний процесс
 * падает с `IllegalStateException: UiAutomationService ... already registered!`
 * (проверено логом прогона: кадры есть, XML-дампов нет ни одного). Поэтому дерево
 * обходит сам тест, а форматирование результата — чистая функция, покрытая здесь.
 *
 * Формат: строки с отступом по глубине, в каждой — bounds, класс, текст,
 * contentDescription. Именно bounds дают ответ «отрисован ли элемент и где»,
 * тогда как по уменьшенному PNG модель и человек одинаково ошибаются.
 */
class UiTreeDumpPolicyTest {

    private fun node(
        depth: Int = 0,
        left: Int = 0,
        top: Int = 0,
        right: Int = 100,
        bottom: Int = 50,
        cls: String = "android.widget.TextView",
        text: String = "",
        desc: String = "",
        clickable: Boolean = false,
        visible: Boolean = true,
    ) = UiTreeDumpPolicy.Node(
        depth = depth,
        left = left,
        top = top,
        right = right,
        bottom = bottom,
        className = cls,
        text = text,
        contentDescription = desc,
        clickable = clickable,
        visible = visible,
    )

    @Test
    fun `bounds печатаются в формате пикселей экрана`() {
        val out = UiTreeDumpPolicy.render(
            listOf(node(left = 10, top = 20, right = 210, bottom = 120, cls = "android.widget.ImageButton")),
        )
        assertTrue("bounds должны быть в строке: $out", out.contains("[10,20][210,120]"))
    }

    @Test
    fun `класс печатается без пакета`() {
        val out = UiTreeDumpPolicy.render(listOf(node(cls = "android.widget.ImageButton")))
        assertTrue("простое имя класса: $out", out.contains("ImageButton"))
        assertTrue("пакет не нужен: $out", !out.contains("android.widget.ImageButton"))
    }

    @Test
    fun `текст и описание печатаются, когда заданы`() {
        val out = UiTreeDumpPolicy.render(
            listOf(node(text = "Память Марса", desc = "Копировать секцию")),
        )
        assertTrue("текст в строке: $out", out.contains("text=\"Память Марса\""))
        assertTrue("описание в строке: $out", out.contains("desc=\"Копировать секцию\""))
    }

    @Test
    fun `пустые текст и описание не засоряют строку`() {
        val out = UiTreeDumpPolicy.render(listOf(node(text = "", desc = "")))
        assertTrue("нет пустого text=", !out.contains("text=\"\""))
        assertTrue("нет пустого desc=", !out.contains("desc=\"\""))
    }

    @Test
    fun `отступ отражает глубину узла`() {
        val out = UiTreeDumpPolicy.render(
            listOf(
                node(depth = 0, cls = "android.widget.FrameLayout"),
                node(depth = 2, cls = "android.widget.TextView"),
            ),
        )
        val lines = out.lines().filter { it.isNotBlank() }
        val rootIndent = lines[0].takeWhile { it == ' ' }.length
        val deepIndent = lines[1].takeWhile { it == ' ' }.length
        assertEquals("корень без отступа", 0, rootIndent)
        assertTrue("глубже — шире отступ: $out", deepIndent > rootIndent)
    }

    @Test
    fun `невидимые узлы помечаются`() {
        val visibleOut = UiTreeDumpPolicy.render(listOf(node(visible = true)))
        val hiddenOut = UiTreeDumpPolicy.render(listOf(node(visible = false)))
        assertTrue("видимый без пометки: $visibleOut", !visibleOut.contains("hidden"))
        assertTrue("невидимый помечен: $hiddenOut", hiddenOut.contains("hidden"))
    }

    @Test
    fun `кликабельные узлы помечаются`() {
        val out = UiTreeDumpPolicy.render(listOf(node(clickable = true, cls = "android.widget.ImageButton")))
        assertTrue("метка click: $out", out.contains("click"))
    }

    @Test
    fun `рамка — валидный XML с корнем hierarchy`() {
        val out = UiTreeDumpPolicy.render(listOf(node(text = "Привет")))
        assertTrue("открывающий корень: $out", out.startsWith("<hierarchy"))
        assertTrue("закрывающий корень: $out", out.trimEnd().endsWith("</hierarchy>"))
    }

    @Test
    fun `кавычки и угловые скобки в тексте не ломают XML`() {
        val out = UiTreeDumpPolicy.render(listOf(node(text = "a \"b\" <c> & d")))
        assertTrue("кавычка экранирована: $out", out.contains("&quot;"))
        assertTrue("скобка экранирована: $out", out.contains("&lt;"))
        assertTrue("амперсанд экранирован: $out", out.contains("&amp;"))
        assertTrue("сырая кавычка не попала в атрибут: $out", !out.contains("text=\"a \"b\""))
    }

    @Test
    fun `пустой список даёт валидный пустой корень`() {
        val out = UiTreeDumpPolicy.render(emptyList())
        assertTrue("корень на месте: $out", out.startsWith("<hierarchy"))
        assertTrue("закрыт: $out", out.trimEnd().endsWith("</hierarchy>"))
        assertTrue("без узлов: $out", !out.contains("<node"))
    }

    @Test
    fun `длинный текст усекается, чтобы дамп не раздувался`() {
        val long = "я".repeat(UiTreeDumpPolicy.MAX_TEXT_CHARS + 50)
        val out = UiTreeDumpPolicy.render(listOf(node(text = long)))
        assertTrue(
            "текст не длиннее лимита: ${out.length}",
            out.contains("…"),
        )
    }
}
