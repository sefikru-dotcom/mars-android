package ru.mars.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Контракт минимального accessibility-пакета чата (mobile): live-регионы статусных
 * строк, подпись кнопки композера по действию, button-role/состояние раскрывающихся
 * заголовков (thinking/tool/todo) и live-регион errorStrip в approval/clarify.
 *
 * Instrumented-слоя нет, поэтому проводка закреплена как source-контракт (стиль
 * [ChatClickPathContractTest]): тест читает РЕАЛЬНЫЙ production-исходник и проверяет,
 * что каждый a11y-атрибут действительно выставлен в view-коде, а решения о текстах
 * принимает чистая [ChatA11yPolicy] (поведение — в [ChatA11yPolicyTest]).
 * Протокол стрима не затрагивается: контракт фиксирует и сохранность drawer/back/
 * approval-проводки вокруг правок.
 */
class ChatAccessibilityContractTest {

    private fun source(relative: String): String {
        // Unit-тесты Gradle работают из каталога модуля app-mobile; подстраховка —
        // подъём вверх до корня репозитория (worktree/CI могут ставить другой cwd).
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

    private val chat by lazy { source("src/main/java/ru/mars/mobile/ChatActivity.kt") }

    /**
     * Секции-расширения Activity после разбиения файла (W2). Вынесенный код — тот же
     * production-код экрана, поэтому проверки доступности читают его вместе с Activity
     * и каркасом: набор требований не сужен, а расширен на новые файлы.
     */
    private val chatSections by lazy {
        listOf(
            "ChatInitSection.kt",
            "ChatShellSection.kt",
            "ChatComposerSection.kt",
            "ChatCardHostSection.kt",
            "ChatStatusSection.kt",
            "ChatTurnSection.kt",
            "ChatSlashCommandsSection.kt",
            "ChatSessionSection.kt",
            "ChatSessionLifecycleSection.kt",
            "ChatTranscriptSection.kt",
            "ChatSearchSection.kt",
            "ChatDraftSection.kt",
            "ChatModelSection.kt",
            "ChatUsageSection.kt",
            "ChatTodoSection.kt",
            "ChatMessageActionsSection.kt",
            "ChatOfflineQueueSection.kt",
            "ChatVoiceInputSection.kt",
            "ChatVoiceSpeechSection.kt",
        ).joinToString("\n") { source("src/main/java/ru/mars/mobile/$it") }
    }


    /** Карточку сообщения собирает вынесенный рендерер — заголовки thinking/tool/группы живут там. */
    private val messageCard by lazy { source("src/main/java/ru/mars/mobile/ChatMessageCardRenderer.kt") }

    /** Каркас экрана (шапка, баннеры, поиск, композер) собирает вынесенный [ChatScreenScaffold]. */
    private val scaffold by lazy { source("src/main/java/ru/mars/mobile/ChatScreenScaffold.kt") }

    /**
     * Исходники UI-слоя экрана чата: Activity (делегат + update*-методы) и каркас (создание
     * view). Live-регионы проверяются теми же регулярками, но читаются оба файла: контракт
     * не должен зависеть от того, в каком файле физически собирается view.
     */
    private val chatUi by lazy { chat + "\n" + scaffold + "\n" + chatSections }


    /**
     * Исходники обоих файлов рендер-слоя транскрипта: Activity (композер, todo-заголовок)
     * + рендерер карточки (thinking/tool/группа инструментов). Проверки те же, но покрывают
     * место, куда код переехал при разбиении ChatActivity.
     */
    private val transcriptSources by lazy { chat + "\n" + messageCard + "\n" + chatSections }
    private val dialog by lazy { source("src/main/java/ru/mars/mobile/MarsDialog.kt") }
    private val interactive by lazy { source("src/main/java/ru/mars/mobile/MarsInteractiveView.kt") }

    /** Проверка live-региона регуляркой с окном фиксированной длины (для функций-фабрик). */
    private fun liveRegionIn(blockRegex: Regex, src: String, what: String) {
        assertTrue(
            "$what обязан быть polite live region (TalkBack озвучивает смену текста)",
            blockRegex.containsMatchIn(src)
        )
    }

    /**
     * Проверка live-региона по ГРАНИЦЕ БЛОКА поля, а не по фиксированному окну
     * символов.
     *
     * Почему: окно `{0,300}` было рассчитано на короткие строки внутри `apply`.
     * После перевода отступов на токены шкалы (`dp(MarsTheme.SPACE_MD_DP)`)
     * объявление стало длиннее, атрибут доступности вышел за 300 символов —
     * и контракт покраснел на исправном коде. Увеличивать окно нельзя: тогда
     * проверка начнёт засчитывать live region СОСЕДНЕГО view и перестанет
     * ловить реальную потерю атрибута. Граница — до `addView(<поле>`, это
     * ровно блок создания этого view.
     */
    private fun liveRegionInField(src: String, field: String, what: String) {
        val start = src.indexOf("$field = TextView(")
        assertTrue("$what: не найдено создание view `$field = TextView(...)`", start >= 0)
        val addView = src.indexOf("addView($field", start)
        val end = if (addView < 0) src.length else addView
        val block = src.substring(start, end)
        assertTrue(
            "$what обязан быть polite live region (TalkBack озвучивает смену текста)",
            block.contains("accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE"),
        )
    }

    // --- Live-регионы статусных строк -------------------------------------------------------

    @Test
    fun `statusView is a polite live region`() {
        liveRegionInField(chatUi, "statusView", "statusView")
    }

    @Test
    fun `networkBanner is a polite live region`() {
        liveRegionInField(chatUi, "networkBanner", "networkBanner")
    }

    @Test
    fun `searchCounter is a polite live region`() {
        liveRegionInField(chatUi, "searchCounter", "searchCounter")
    }

    // --- Кнопка композера: подпись соответствует действию ------------------------------------

    @Test
    fun `sendButton description is refreshed from ChatA11yPolicy in updateControls`() {
        assertTrue(
            "updateControls обязан обновлять contentDescription кнопки через ChatA11yPolicy " +
                "(typing -> «Остановить», idle -> «Отправить»)",
            Regex("(?:private|internal) fun (?:ChatActivity\\.)?updateControls\\(\\)[\\s\\S]{0,600}?sendButton\\.contentDescription = ChatA11yPolicy\\.sendButtonDescription\\(active\\)")
                .containsMatchIn(chatUi)
        )
    }

    // --- Раскрывающиеся заголовки: button role + состояние ------------------------------------

    @Test
    fun `expandable header helper assigns button role and state description`() {
        assertTrue(
            "В ChatActivity обязан быть хелпер applyExpandableHeaderA11y",
            Regex("(?:private|internal) fun (?:ChatActivity\\.)?applyExpandableHeaderA11y\\(").containsMatchIn(chatUi)
        )
        assertTrue(
            "Хелпер обязан назначать button-role через AccessibilityDelegateCompat",
            chatUi.contains("AccessibilityDelegateCompat()") &&
                chatUi.contains("info.className = Button::class.java.name")
        )
        assertTrue(
            "Хелпер обязан выставлять stateDescription через ViewCompat",
            chatUi.contains("ViewCompat.setStateDescription(")
        )
    }

    @Test
    fun `thinking, tool and todo headers are wired through the a11y helper`() {
        assertTrue(
            "Thinking-заголовок обязан получать доступную подпись из ChatA11yPolicy",
            Regex("ChatA11yPolicy\\.expandableHeaderDescription\\(\\s*thinkingView\\.expanded").containsMatchIn(transcriptSources)
        )
        assertTrue(
            "Tool-заголовок обязан получать доступную подпись из ChatA11yPolicy",
            transcriptSources.contains("ChatA11yPolicy.expandableHeaderDescription(toolView.expanded, toolView.kindLabel, toolView.toolName, toolView.stateLabel)")
        )
        assertTrue(
            "Todo-заголовок обязан получать доступную подпись из ChatA11yPolicy",
            transcriptSources.contains("ChatA11yPolicy.expandableHeaderDescription(todoWidgetExpanded, card.title)")
        )
        // Заголовков со сворачиванием четыре: thinking / tool / todo / группа инструментов.
        // Группа — тоже раскрываемый заголовок, поэтому обязана идти через тот же хелпер;
        // считаем вызовы, чтобы новый сворачиваемый заголовок не проскочил без подписи.
        // 6 = 3 вызова в рендерере карточки (thinking/tool/группа) + объявление хелпера
        // + делегат [ChatMessageCardRenderer.Host.a11yHeader] + тело делегата Activity
        // (Activity пробрасывает хелпер в рендерер карточки, сам делегат заголовком не является).
        val calls = Regex("applyExpandableHeaderA11y\\(").findAll(transcriptSources).count()
        assertEquals(
            "Хелпер обязан вызываться в 4 заголовках (+1 объявление +1 делегат хоста)",
            6,
            calls
        )
        // Todo-заголовок после разбиения файла (W2) живёт в ChatTodoSection и попадает в тот
        // же приватный хелпер через делегат Activity: требование «через общий хелпер» сохранено.
        assertTrue(
            "Todo-заголовок обязан идти через общий a11y-хелпер (делегат Activity)",
            transcriptSources.contains("applyExpandableHeaderA11yFromSection(")
        )
    }

    // --- errorStrip в approval/clarify ----------------------------------------------------------

    @Test
    fun `errorStrip is a polite live region`() {
        liveRegionIn(
            Regex("fun errorStrip\\(context: Context\\): TextView \\{[\\s\\S]{0,600}?accessibilityLiveRegion = View\\.ACCESSIBILITY_LIVE_REGION_POLITE"),
            dialog,
            "errorStrip"
        )
    }

    @Test
    fun `approval and clarify dialogs still consume MarsDialog errorStrip`() {
        // Правка a11y не должна рвать проводку ошибок approval/clarify.
        val uses = Regex("MarsDialog\\.errorStrip\\(activity\\)").findAll(interactive).count()
        assertEquals("approval и clarify обязаны использовать общий errorStrip", 2, uses)
    }

    // --- Сохранность соседней семантики ----------------------------------------------------------

    @Test
    fun `hub, back and mini-player semantics are preserved`() {
        assertTrue("Кнопка меню обязана вести на хаб (волна 28)", chatUi.contains("HomeActivity::class.java"))
        assertTrue(
            "Back-навигация обязана оставаться на onBackPressedDispatcher",
            chatUi.contains("onBackPressedDispatcher")
        )
        assertTrue(
            "Кнопка мини-плеера обязана сохранять озвученный статус из MiniPlayerPresenter",
            // Волна 41: полосу рисует общий MusicMiniBarView; озвучку статуса держит он же.
            source("src/main/java/ru/mars/mobile/MusicMiniBarView.kt")
                .contains("playBtn.contentDescription = MusicA11yPolicy.playPauseAction(isPlaying)"),
        )
    }

    // --- Кольцо контекста, живой заголовок, лента чипов ---------------------------------

    private val contextRingView by lazy { source("src/main/java/ru/mars/mobile/ContextRingView.kt") }

    @Test
    fun `context ring announces fill percent and stays a touch target`() {
        // Кольцо — не картинка: без contentDescription TalkBack прочитает «View».
        assertTrue(
            "Кольцо обязано озвучивать заполнение окна из политики",
            contextRingView.contains("contentDescription = pill.contentDescription")
        )
        // Число в центре — только визуальный акцент; смысл несёт описание.
        assertTrue(
            "Видимый процент обязан совпадать с озвученным (percent из ContextPillView)",
            contextRingView.contains("label = percent.toString()")
        )
        assertTrue(
            "Кольцо обязано иметь минимальный размер 24dp (тап не по 8dp точке)",
            contextRingView.contains("minimumWidth = sizePx.toInt()")
        )
    }

    @Test
    fun `session title in header is a real text view with the session name`() {
        assertTrue(
            "Шапка обязана отдавать title наружу, а не прятать его в локальной переменной",
            scaffold.contains("val sessionTitle: TextView")
        )
        assertTrue(
            "Живой заголовок пишется в шапку одной точкой (текст + видимость)",
            chatUi.contains("view.text = text") && chatUi.contains("view.visibility = if (text.isEmpty()) View.GONE else View.VISIBLE")
        )
    }

    @Test
    fun `chip captions carry no typographic glyphs`() {
        // «·»/«•» в подписи — это потерянная иконка: на OEM-шрифте глиф подменяется
        // или рендерится эмодзи. Подпись чипа — только текст.
        val banned = listOf('\u00B7', '\u2022')
        val sources = listOf(
            "src/main/java/ru/mars/mobile/QuickChips.kt",
            "src/main/java/ru/mars/mobile/SmartSuggestionsPolicy.kt",
        ).map { source(it) }
        sources.forEach { src ->
            banned.forEach { glyph ->
                assertTrue(
                    "Подписи чипов не должны содержать глиф U+%04X".format(glyph.code),
                    !src.contains(glyph)
                )
            }
        }
    }

    @Test
    fun `clickable pill meets the touch target`() {
        // Кликабельная пилюля — кнопка, а не метка. При 13sp и padding 10 её
        // высота была 37.7 dp, палец промахивался (замер на «Скиллах»: пять
        // чипов фильтров). Некликабельные пилюли-бейджи остаются компактными.
        val pillBody = dialog.substringAfter("fun pill(").substringBefore("fun pillRow(")
        assertTrue(
            "кликабельная пилюля обязана иметь минимальную высоту 48 dp",
            pillBody.contains("minimumHeight = MarsTheme.dp(context, MarsTheme.TOUCH_TARGET_DP)"),
        )
        val clickable = pillBody.substringAfter("if (onClick != null) {").substringBefore("}")
        assertTrue(
            "подъём высоты должен жить в ветке onClick, а не у всех подряд",
            clickable.contains("minimumHeight"),
        )
    }
}
