package ru.mars.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Контракт правок волны 40-B: композер, транскрипт, поиск.
 *
 * Instrumented-слоя на чистой JVM нет, поэтому здесь тот же приём, что у
 * [ContextCaptionContractTest] и [ChatMiniPlayerRemoteContractTest]: тест читает
 * РЕАЛЬНЫЙ production-исходник и проверяет, что требование не описано словами, а
 * выполнено в коде. Формулировки намеренно привязаны к ступеням шкалы и именам
 * политик, а не к номерам строк: правка форматирования не должна ронять контракт.
 */
class ChatComposerGeometryContractTest {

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

    private val scaffold by lazy { source("src/main/java/ru/mars/mobile/ChatScreenScaffold.kt") }
    private val sessions by lazy { source("src/main/java/ru/mars/mobile/ChatSessionsActivity.kt") }
    private val shell by lazy { source("src/main/java/ru/mars/mobile/ChatShellSection.kt") }

    /** Блок кода от [start] до [end]: проверяем содержимое конкретного view. */
    private fun block(src: String, start: String, end: String): String {
        val from = src.indexOf(start)
        assertTrue("Не найден блок: $start", from >= 0)
        val to = src.indexOf(end, from)
        assertTrue("Не найден конец блока: $end", to > from)
        return src.substring(from, to)
    }

    // --- 1. Композер: скругление капсулы и вертикальные поля --------------------------

    @Test
    fun `composer capsule is no longer a full oval`() {
        val composer = block(scaffold, "val composer = LinearLayout(context).apply {", "// Верхний уровень")
        assertTrue(
            "Радиус капсулы обязан приходить ступенью шкалы, а не полным овалом: полный овал\n" +
                "срезает первую и последнюю строки многострочного поля",
            composer.contains("cornerRadius") &&
                composer.contains("MarsTheme.RADIUS_PANEL_DP"),
        )
        assertFalse(
            "Капсула не должна остаться полным овалом (radius = половине высоты)",
            composer.contains("MarsGradients.CAPSULE_RADIUS_DP"),
        )
    }

    @Test
    fun `composer input keeps vertical air inside the rounded capsule`() {
        val input = block(scaffold, "val input = EditText(context).apply {", "composer.addView(input")
        // Верхний отступ поля — SPACE_MD (12), нижний — SPACE_SM (8): первая и последняя
        // строки не касаются скругления карточной капсулы.
        assertTrue(
            "Верхний отступ поля — ступень SPACE_MD_DP",
            input.contains("setPadding(dp(MarsTheme.SPACE_MD_DP), dp(MarsTheme.SPACE_MD_DP), dp(MarsTheme.SPACE_MD_DP), dp(MarsTheme.SPACE_SM_DP))"),
        )
        assertTrue(
            "Пиксельный потолок высоты обязан считать те же вертикальные отступы (12 + 8)",
            input.contains("verticalPaddingPx = dp(MarsTheme.SPACE_MD_DP) + dp(MarsTheme.SPACE_SM_DP)"),
        )
        // maxLines по-прежнему последним: setSingleLine(false) сбрасывает его в MAX_VALUE.
        val singleLineAt = input.indexOf("isSingleLine = false")
        val maxLinesAt = input.indexOf("maxLines = ComposerInputTypePolicy.maxLines()")
        assertTrue("maxLines ставится после isSingleLine (иначе сбрасывается)", singleLineAt in 0 until maxLinesAt)
    }

    @Test
    fun `composer caption budget comes from the policy not a literal`() {
        assertTrue(
            "Потолок подписи контекста обязан считаться политикой от ширины экрана",
            scaffold.contains("ComposerBottomBarPolicy.captionBudgetDp("),
        )
        assertTrue(
            "Ширина подписи берётся из бюджета",
            scaffold.contains("maxWidth = dp(captionBudgetDp)"),
        )
        assertFalse(
            "Литеральный потолок 150dp больше не используется",
            scaffold.contains("maxWidth = dp(150)"),
        )
    }

    @Test
    fun `composer action row keeps its own width on narrow screens`() {
        // Ряд действий — фиксированная ширина по контенту, распорка забирает остаток:
        // капсула контекста не может вытеснить кнопки за правый край.
        assertTrue(
            "actionsRow добавляется как WRAP_CONTENT, а не с весом",
            scaffold.contains("composerBottomBar.addView(actionsRow, LinearLayout.LayoutParams(-2, -2))"),
        )
        assertTrue(
            "Распорка между капсулой и рядом действий остаётся с весом 1",
            scaffold.contains("composerBottomBar.addView(View(context), LinearLayout.LayoutParams(0, dp(1), 1f))"),
        )
    }

    @Test
    fun `composer buttons keep 48 dp touch targets without growing`() {
        // Визуал 36dp у кнопок действий, 30dp у капсулы контекста: зону нажатия
        // расширяет фабрика/явный expandTouchTarget, а не размер view.
        assertTrue(
            "Капсула контекста расширяет зону нажатия до 48dp, не раздувая визуал",
            scaffold.contains("MarsTheme.expandTouchTarget(contextCapsule)"),
        )
        listOf("attachBtn", "voiceButton", "sendButton").forEach { name ->
            assertTrue(
                "$name остаётся визуально 36dp",
                Regex("actionsRow\\.addView\\(\\s*$name,\\s*LinearLayout\\.LayoutParams\\(dp\\(36\\), dp\\(36\\)\\)")
                    .containsMatchIn(scaffold),
            )
        }
    }

    // --- 2. Транскрипт: воздух сверху/снизу, insets ровно один раз --------------------

    @Test
    fun `transcript scroll has real vertical air on both ends`() {
        val scroll = block(scaffold, "val scroll = ScrollView(context).apply {", "// Feed live scroll positions")
        assertTrue(
            "Верхний отступ транскрипта — ступень SPACE_MD_DP, а не 4dp",
            scroll.contains("setPadding(0, dp(MarsTheme.SPACE_MD_DP), 0, dp(MarsTheme.SPACE_MD_DP))"),
        )
        assertTrue("clipToPadding сохраняется: карточки видны под полями", scroll.contains("clipToPadding = false"))
    }

    @Test
    fun `bottom safe area is applied exactly once on the root`() {
        val insets = block(scaffold, "ViewCompat.setOnApplyWindowInsetsListener(root)", "// Шапка")
        assertTrue(
            "Корень каркаса — единственный владелец нижнего safe-area",
            insets.contains("systemBars.bottom"),
        )
        assertTrue(
            "Поля корня выставляются и в теле apply (до слушателя), иначе до первого кадра экран без полей",
            scaffold.contains("setPadding(dp(MarsTheme.GUTTER_DP), dp(MarsTheme.SPACE_SM_DP), dp(MarsTheme.GUTTER_DP), dp(MarsTheme.SPACE_SM_DP))"),
        )
        assertTrue(
            "insets запрашиваются сразу, не дожидаясь первого системного кадра",
            scaffold.contains("ViewCompat.requestApplyInsets(root)"),
        )
        // Внутри скролла и композера второго слушателя insets быть не должно.
        val scrollBlock = block(scaffold, "val scroll = ScrollView(context).apply {", "val messages = LinearLayout")
        assertFalse("Скролл транскрипта не трогает системные insets", scrollBlock.contains("WindowInsetsCompat"))
        val composerBlock = block(scaffold, "val composer = LinearLayout(context).apply {", "// Верхний уровень")
        assertFalse("Композер не трогает системные insets", composerBlock.contains("WindowInsetsCompat"))
    }

    @Test
    fun `auto scroll and the jump-to-latest fab stay wired`() {
        assertTrue(
            "Скролл по-прежнему питает автоскролл и видимость FAB через хост",
            scaffold.contains("scroll.setOnScrollChangeListener { _, _, _, _, _ -> host.onTranscriptScrolled() }"),
        )
        assertTrue(
            "FAB «к последнему сообщению» на месте и зовёт хост",
            scaffold.contains("\"К последнему сообщению\"") && scaffold.contains("host.onJumpToLatest()"),
        )
        assertTrue(
            "Автоскролл не сломан: после рендера скролл решает политика",
            source("src/main/java/ru/mars/mobile/ChatTranscriptSection.kt")
                .contains("if (autoScroll.shouldScrollOnContentChanged()) scrollToBottom() else syncScrollToBottomFab()"),
        )
    }

    // --- 3. Поиск: лупа в шапке диалога и скрываемая строка в списке -------------------

    @Test
    fun `dialog header carries a visible search magnifier`() {
        val headerSearch = block(scaffold, "val searchHeaderBtn = MarsTheme.circleIconButton(", "header.addView(searchHeaderBtn")
        assertTrue("Лупа в шапке диалога рисуется иконкой поиска", headerSearch.contains("R.drawable.ic_search"))
        assertTrue("Тап открывает существующую панель поиска", headerSearch.contains("host.openTranscriptSearch()"))
        assertFalse("Кнопка в шапке НЕ скрыта", headerSearch.contains("visibility = View.GONE"))
        assertTrue(
            "Кнопка реально добавлена в шапку справа",
            scaffold.contains("header.addView(searchHeaderBtn, LinearLayout.LayoutParams(dp(40), dp(40)))"),
        )
    }

    @Test
    fun `composer search entry stays hidden and the search plate mechanics are untouched`() {
        assertTrue(
            "Прежняя кнопка поиска в композере остаётся GONE (вход теперь в шапке)",
            block(scaffold, "val searchEntryBtn = MarsTheme.circleIconButton(", "actionsRow.addView(searchEntryBtn")
                .contains("visibility = View.GONE"),
        )
        // Панель поиска переиспользуется как есть: поле, счётчик, навигация, закрытие.
        assertTrue("Панель поиска и её поле на месте", scaffold.contains("val searchInput = EditText(context).apply {"))
        assertTrue("Счётчик «N из M» на месте", scaffold.contains("val searchCounter = TextView(context).apply {"))
        assertTrue(
            "Навигация по совпадениям не переписана",
            scaffold.contains("host.navigateTranscriptSearch(forward = true)") &&
                scaffold.contains("host.navigateTranscriptSearch(forward = false)"),
        )
    }

    @Test
    fun `session list search bar is collapsed behind a header magnifier`() {
        val searchBox = block(sessions, "val searchBox = LinearLayout(this).apply {", "searchBox.addView(")
        assertTrue(
            "Строка поиска по диалогам скрыта по умолчанию — места не занимает",
            searchBox.contains("visibility = View.GONE"),
        )
        val toggle = block(sessions, "val searchToggleBtn = MarsTheme.circleIconButton(", "header.addView(searchToggleBtn")
        assertTrue("Лупа в шапке списка зовёт переключатель", toggle.contains("toggleSessionSearch()"))
        assertTrue(
            "Переключатель прячет/показывает панель и сохраняет логику фильтра",
            sessions.contains("private fun toggleSessionSearch()") &&
                sessions.contains("box.visibility = View.VISIBLE") &&
                sessions.contains("box.visibility = View.GONE"),
        )
        // Логика фильтрации не тронута: локальный фильтр + отложенный серверный поиск.
        assertTrue("Ввод по-прежнему пишет filterQuery", sessions.contains("filterQuery = s?.toString().orEmpty()"))
        assertTrue("Рендер отложен, а не на каждый символ", sessions.contains("scheduleRender()"))
        assertTrue("Серверный поиск отложен", sessions.contains("scheduleServerSearch(filterQuery)"))
        assertTrue("Фильтр попадает в дерево сессий", sessions.contains("query = filterQuery"))
        assertTrue(
            "Фокус и клавиатура при раскрытии сохраняются",
            sessions.contains("filterInput.requestFocus()") && sessions.contains("showSoftInput(filterInput"),
        )
        assertTrue(
            "Сворачивание очищает поле и фильтр",
            sessions.contains("filterInput.setText(\"\")") && sessions.contains("filterQuery = \"\""),
        )
    }

    // --- Мини-плеер чата: обложка и сердечко (фундамент run/wave40) --------------------

    @Test
    fun `chat mini player carries cover and heart like the shared bar`() {
        // Волна 41: полоса чата — это ТОТ ЖЕ MusicMiniBarView, что и в списке диалогов.
        // Поэтому обложка, заглушка, сердечко и загрузка по смене URL проверяются в
        // самом компоненте, а каркас обязан лишь построить его.
        val bar = source("src/main/java/ru/mars/mobile/MusicMiniBarView.kt")
        assertTrue(
            "Каркас чата строит общий компонент полосы, а не свою копию",
            scaffold.contains("val miniBar = MusicMiniBarView("),
        )
        assertTrue(
            "В полосе есть обложка 40dp со скруглением",
            bar.contains("LinearLayout.LayoutParams(dp(context, 40), dp(context, 40))"),
        )
        assertTrue(
            "Заглушка-нота видна, пока обложки нет",
            bar.contains("coverPlaceholder = ImageView(context).apply {"),
        )
        assertTrue(
            "Сердечко зовёт хост, а не решает лайк само",
            block(bar, "heartBtn = MarsTheme.circleIconButton(", "row.addView(heartBtn")
                .contains("onToggleFavorite(track)"),
        )
        assertTrue(
            "Хост лайкает через общий кэш MusicSession",
            shell.contains("MusicSession.toggleFavorite(track)"),
        )
        assertTrue(
            "Обложка грузится только при смене URL",
            bar.contains("if (cover.tag != url)") && bar.contains("ImageLoader.load(url, cover)"),
        )
        assertTrue(
            "Состояние сердечка приходит из политики (isFavorite), а не из собственного кэша view",
            bar.contains("if (state.isFavorite) R.drawable.ic_favorite else R.drawable.ic_favorite_border"),
        )
    }
}
