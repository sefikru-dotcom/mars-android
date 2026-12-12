package ru.mars.mobile

import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.scrollTo
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withContentDescription
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import org.hamcrest.Matchers.allOf
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Тур по разделам приложения со съёмкой кадров — единственный доступный канал
 * живой приёмки визуала (волна 35, задача F1).
 *
 * Зачем отдельный тест, а не «посмотреть руками»: локальный AVD на хосте Aeza
 * мёртв (вложенная виртуализация), POCO-туннель закрыт. Рабочий эмулятор есть
 * только в CI (`instrumented.yml`), поэтому кадры снимаются здесь и выгружаются
 * артефактом. Кадр, собранный по коду или синтетическим рендером, приёмкой не
 * считается.
 *
 * Что делает тест:
 *  1. Поднимает хаб штатным путём ([HomeActivity]) и кликает плитки разделов —
 *     ровно теми tap-ами, которыми пользуется человек.
 *  2. На каждом экране дожидается ЗАГОЛОВКА раздела (а не просто «что-то
 *     отрисовалось»), затем снимает PNG и рядом кладёт `uiautomator`-дамп
 *     иерархии: по нему меряются поля и тач-цели в dp, потому что vision по
 *     уменьшенному кадру врёт про геометрию.
 *  3. Возвращается на хаб кнопкой шапки — системный BACK с хаба выходит из
 *     приложения (хаб — корень навигации).
 *
 * Куда пишет: `/sdcard/screens/` через shell-права instrumentation.
 *
 * Почему не в `getExternalFilesDir` приложения: на API 30+ `adb pull` от shell
 * не читает чужие `/sdcard/Android/data/<pkg>` — выгрузка кадров из CI падала бы
 * с permission denied. `screencap` и `uiautomator dump` сами по себе
 * исполняются как shell, поэтому пишут в `/sdcard/screens` напрямую, и CI
 * забирает каталог обычным `adb pull`.
 *
 * Гейт устройства: как и весь androidTest, тест собирается только под вариант
 * `uiTest` и запускается только на эмуляторе ([EmulatorOnlyTestRunner]).
 */
@RunWith(AndroidJUnit4::class)
class ScreenTourScreenshots {

    /** Раздел: плитка хаба и уникальный заголовок экрана назначения. */
    private data class Section(val key: String, val tile: String, val title: String)

    private val device: UiDevice by lazy {
        UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    }

    private var shotIndex = 0

    /** Экраны без дампа иерархии + ответ uiautomator (см. [captureHierarchy]). */
    private val dumpFailures = mutableListOf<String>()

    @Before
    fun setUp() {
        UiTestHarness.resetState()
        UiTestHarness.wakeAndUnlock()
        UiTestHarness.radioOff()
        UiTestHarness.grantRuntimePermissions()
        UiTestHarness.seedCredential()
        UiTestHarness.seedSessionCache()
        // Кадры предыдущего прогона не должны смешиваться с текущими: иначе
        // проверка «файл не нулевой» пройдёт по старому каталогу, а новый тур
        // упадёт на первом же экране.
        shell("rm -rf $SCREENS_DIR")
        shell("mkdir -p $SCREENS_DIR")
        check(shellOutput("ls -d $SCREENS_DIR").contains(SCREENS_DIR)) {
            "не удалось создать каталог кадров $SCREENS_DIR"
        }
    }

    @After
    fun tearDown() {
        UiTestHarness.radioOn()
    }

    @Test
    fun captureAllSections() {
        ActivityScenario.launch(HomeActivity::class.java).use {
            // Хаб — стартовый экран; ждём метку сетки разделов, а не «МАРС»
            // (этот заголовок есть и на экране входа).
            waitUntilText(HUB_LABEL)
            capture("hub")

            sections.forEach { section ->
                openSection(section)
                capture(section.key)
                backToHub(section)
            }

            // Последний кадр контракта — низ хаба после скролла: проверяет, что
            // последний ряд плиток не перекрыт FAB и не обрезан полями.
            scrollHubToBottom()
            capture("hub_bottom")
        }
        val expected = sections.size + 2
        check(shotIndex == expected) {
            "снято $shotIndex кадров, ожидалось $expected — часть экранов не открылась"
        }
        // Дампы — вход для замеров §3 (поля, тач-цели), но не предмет приёмки:
        // контракт F1 требует КАДРЫ. Неудачные дампы не валят тур (иначе
        // теряются все остальные кадры), однако их число обязано быть видно в
        // отчёте — по нему решается, можно ли мерить геометрию.
        println("[ScreenTour] кадров: $shotIndex, дампов не удалось: ${dumpFailures.size}")
        dumpFailures.forEach { println("[ScreenTour] дамп НЕ снят — $it") }
    }

    // --- Навигация ---------------------------------------------------------------------------

    /**
     * Открывает раздел через нижний бар «Ещё».
     *
     * Сетка «Разделы» с главной убрана (волна 32+): разделы живут списком на экране
     * «Ещё», и каждая строка подписана «<Раздел>. <пояснение>» — поэтому матчер идёт
     * по ПРЕФИКСУ описания, а не по точной строке плитки.
     *
     * Три раздела достижимы прямо из нижнего бара и в списке «Ещё» отсутствуют —
     * для них жмём вкладку бара.
     */
    private fun openSection(section: Section) {
        if (section.tile in DIRECT_TABS) {
            onView(withContentDescription(section.tile)).perform(click())
            waitUntilText(section.title)
            return
        }
        onView(withContentDescription("Ещё")).perform(click())
        waitUntilText(MORE_TITLE)
        // Строка списка: описание начинается с названия раздела — матчим по префиксу.
        val matcher = allOf(
            withContentDescription(org.hamcrest.Matchers.startsWith(section.tile)),
            isDisplayed(),
        )
        onView(matcher).perform(scrollTo(), click())
        waitUntilText(section.title)
    }

    /**
     * Возврат на хаб кнопкой шапки. Системный BACK не годится: у раздела он
     * может вести в другой раздел по [NavBackPolicy], а с хаба — вообще
     * выходить из приложения. У «Диалогов» кнопка подписана иначе — вход в хаб
     * там исторически называется «На главный экран».
     */
    private fun backToHub(section: Section) {
        val candidates = if (section.key == "chat") {
            listOf("На главный экран", "Назад")
        } else {
            listOf("Назад", "На главный экран")
        }
        var lastError: Throwable? = null
        for (description in candidates) {
            try {
                onView(allOf(withContentDescription(description), isDisplayed()))
                    .perform(click())
                waitUntilText(HUB_LABEL)
                return
            } catch (t: Throwable) {
                lastError = t
            }
        }
        // Из «Ещё» назад ведёт нижний бар: системный BACK может увести в другой
        // раздел по NavBackPolicy, а вкладка «Главная» ведёт ровно на хаб.
        try {
            onView(withContentDescription("Главная")).perform(click())
            waitUntilText(HUB_LABEL)
            return
        } catch (t: Throwable) {
            lastError = t
        }
        throw AssertionError("не удалось вернуться на хаб из раздела ${section.key}", lastError)
    }

    private fun scrollHubToBottom() {
        repeat(3) {
            device.swipe(
                device.displayWidth / 2,
                (device.displayHeight * 0.75f).toInt(),
                device.displayWidth / 2,
                (device.displayHeight * 0.25f).toInt(),
                10,
            )
        }
        waitForRender()
    }

    // --- Съёмка ------------------------------------------------------------------------------

    /**
     * Снимает кадр и дамп иерархии. [SystemClock.sleep] здесь осознанно: у
     * экранов есть staggered-анимация появления плиток и отложенный рендер
     * списков, а Espresso не знает про анимации, запущенные аниматором View.
     */
    private fun capture(name: String) {
        waitForRender()
        val stem = "%02d_%s".format(shotIndex, name)
        val png = "$SCREENS_DIR/$stem.png"

        shell("screencap -p $png")
        val pngSize = shellOutput("stat -c %s $png").trim().toLongOrNull() ?: -1L
        check(pngSize > 0) { "нулевой кадр: $png (stat вернул $pngSize)" }

        captureHierarchy(stem)

        shotIndex++
    }

    /**
     * Дамп иерархии — единственный достоверный источник геометрии для замеров
     * полей и тач-целей (vision по уменьшенному кадру врёт и занижает dp в ~1.75).
     *
     * Почему дерево обходит сам тест, а не `uiautomator dump`: instrumentation уже
     * держит UiAutomation, и внешний процесс падает с
     * `IllegalStateException: UiAutomationService ... already registered!`.
     * Проверено логом прогона 48969472703 — кадры снимались, а XML-дампов не
     * появилось НИ ОДНОГО, из-за чего все замеры делались по PNG. Обход изнутри
     * обходит это ограничение: UiAutomation у теста уже открыта.
     *
     * Дамп НЕ валит тур: кадр важнее, а без кадров разбирать нечего. Счётчик
     * неудач печатается в итоге теста.
     */
    private fun captureHierarchy(stem: String) {
        val dump = "$SCREENS_DIR/$stem.xml"
        val nodes = runCatching { collectNodes() }.getOrElse { error ->
            dumpFailures.add("$stem: обход дерева упал — ${error.javaClass.simpleName}: ${error.message}")
            return
        }
        val xml = UiTreeDumpPolicy.render(nodes)
        // Писать в поток, который вернул executeShellCommand, НЕЛЬЗЯ: это read-конец
        // stdout команды, а не её stdin — `cat > файл` получал пустой ввод и файл
        // не появлялся (14 кадров, 14 провалов дампа, причина молчала).
        //
        // Передаём содержимое через base64 внутри команды: алфавит base64
        // (A-Za-z0-9+/=) не содержит символов, опасных для shell, поэтому
        // экранирование не нужно вовсе. Пишем кусками: одна команда с дампом на
        // сотни килобайт рискует упереться в лимит длины аргументов.
        val payload = android.util.Base64.encodeToString(
            xml.toByteArray(Charsets.UTF_8),
            android.util.Base64.NO_WRAP,
        )
        val problem = runCatching {
            shellOutput(": > $dump")
            payload.chunked(PAYLOAD_CHUNK).forEach { chunk ->
                shellOutput("printf '%s' '$chunk' | base64 -d >> $dump")
            }
            val size = shellOutput("stat -c %s $dump").trim().toLongOrNull() ?: -1L
            "размер файла $size, ожидалось ${xml.toByteArray(Charsets.UTF_8).size}"
        }.exceptionOrNull()
        val size = runCatching { shellOutput("stat -c %s $dump").trim().toLongOrNull() }.getOrNull() ?: -1L
        if (problem != null) {
            dumpFailures.add("$stem: $problem")
        } else if (size <= 0) {
            dumpFailures.add("$stem: файл пуст ($dump)")
        }
    }

    /**
     * Обход живого дерева с координатами в пикселях экрана.
     *
     * Координаты берутся через `getLocationOnScreen` + размеры, а не через
     * `getGlobalVisibleRect`: последний обрезает узел по видимой части, и у
     * прокрученного за экран элемента получилась бы ложная «нулевая» рамка.
     */
    private fun collectNodes(): List<UiTreeDumpPolicy.Node> {
        val out = ArrayList<UiTreeDumpPolicy.Node>()
        val decor = activityDecorView() ?: return out
        val loc = IntArray(2)

        fun walk(view: android.view.View, depth: Int) {
            if (view.visibility != android.view.View.VISIBLE) return
            view.getLocationOnScreen(loc)
            val left = loc[0]
            val top = loc[1]
            val right = left + view.width
            val bottom = top + view.height
            val text = (view as? android.widget.TextView)?.text?.toString().orEmpty()
            out.add(
                UiTreeDumpPolicy.Node(
                    depth = depth,
                    left = left,
                    top = top,
                    right = right,
                    bottom = bottom,
                    className = view.javaClass.name,
                    text = text,
                    contentDescription = view.contentDescription?.toString().orEmpty(),
                    clickable = view.isClickable,
                    visible = view.isShown && view.width > 0 && view.height > 0,
                ),
            )
            if (view is android.view.ViewGroup) {
                for (i in 0 until view.childCount) walk(view.getChildAt(i), depth + 1)
            }
        }

        walk(decor, 0)
        return out
    }

    /**
     * Корневое View текущей активности.
     *
     * Через `ActivityLifecycleMonitorRegistry` — это единственный способ получить
     * decor из теста без ссылки на Activity в поле: тур живёт на ActivityScenario,
     * и прямой доступ потребовал бы тащить его в каждый метод съёмки.
     */
    private fun activityDecorView(): android.view.View? = runCatching {
        val registry = androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance()
        val resumed = registry.getActivitiesInStage(
            androidx.test.runner.lifecycle.Stage.RESUMED,
        ).firstOrNull()
        resumed?.window?.decorView
    }.getOrNull()

    /**
     * Ждёт, пока на экране появится видимый текст [text].
     *
     * Почему не Espresso `waitUntilDisplayed(withText(...))`: у части экранов
     * заголовок совпадает с подписью плитки хаба или с подписью карточки, и
     * Espresso падает на неоднозначном матчере (`AmbiguousViewMatcherException`)
     * вместо ожидания — именно так тур упал на «Проектах», хотя экран открылся
     * правильно. UiAutomator отдаёт ВСЕ совпадения, поэтому проверка остаётся
     * честной: нужен хотя бы один ВИДИМЫЙ узел с этим текстом.
     */
    private fun waitUntilText(text: String, timeoutMs: Long = 20_000) {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < deadline) {
            val visible = runCatching {
                device.findObjects(By.text(text)).any { it.visibleBounds.height() > 0 }
            }.getOrDefault(false)
            if (visible) return
            SystemClock.sleep(250)
        }
        throw AssertionError("текст «$text» не появился на экране за ${timeoutMs}мс")
    }

    /** Гасит анимации и ждёт, пока UI-поток закончит работу (IdlingResource приложения нет). */
    private fun waitForRender() {
        device.waitForIdle(IDLE_TIMEOUT_MS)
        SystemClock.sleep(SETTLE_MS)
        device.waitForIdle(IDLE_TIMEOUT_MS)
    }

    // --- Shell -------------------------------------------------------------------------------

    private fun shell(command: String) {
        shellOutput(command)
    }

    /** Выполняет shell-команду от имени instrumentation и возвращает её stdout. */
    private fun shellOutput(command: String): String {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        automation.executeShellCommand(command).use { pfd ->
            return ParcelFileDescriptor.AutoCloseInputStream(pfd).readBytes().toString(Charsets.UTF_8)
        }
    }

    private companion object {
        const val SCREENS_DIR = "/sdcard/screens"

        /** Размер куска base64 на одну shell-команду: дамп на сотни КБ не влезет в один аргумент. */
        const val PAYLOAD_CHUNK = 3000
        /**
         * Метка главной для тура кадров.
         *
         * Раньше ждали «Разделы» — сетку, которой на главной больше нет (переехала
         * в экран «Ещё»), из-за чего весь тур падал на первом же кадре.
         *
         * «МАРС» не подходит: бренд есть и на экране входа, поэтому ожидание
         * срабатывало бы мгновенно и кадр «hub» снимался бы до отрисовки блоков.
         * Ждём первый живой блок главной — он появляется только после того, как
         * экран действительно собрался.
         */
        const val HUB_LABEL = "Чат"

        /** Заголовок экрана «Ещё», где живёт список разделов. */
        const val MORE_TITLE = "Ещё"

        /**
         * Разделы, доступные прямо из нижнего бара: в списке «Ещё» их нет,
         * поэтому для них жмём вкладку, а не строку списка.
         */
        val DIRECT_TABS = setOf("Чат", "Музыка")
        const val SETTLE_MS = 700L
        const val IDLE_TIMEOUT_MS = 5_000L


        /**
         * Порядок и подписи — контракт навигации [AppDestination] и
         * [AppSectionsPolicy]. Заголовки берутся из живых экранов
         * (`SectionScaffold.create`), а не из плиток: у «Аналитики» экран
         * называется «Мониторинг», у «Памяти» — «Память Марса».
         */
        val sections = listOf(
            Section("chat", "Чат", "Диалоги"),
            Section("local", "Локально", "Локально"),
            Section("tasks", "Задачи", "Задачи агента"),
            Section("kanban", "Канбан", KanbanPolicy.SCREEN_TITLE),
            Section("scheduler", "Планировщик", "Планировщик"),
            Section("projects", "Проекты", "Проекты"),
            Section("music", "Музыка", "Музыка Марса"),
            Section("memory", "Память", "Память Марса"),
            Section("skills", "Скиллы", "Скиллы Марса"),
            Section("analytics", "Аналитика", InsightsPolicy.SCREEN_TITLE),
            Section("spaces", "Пространства", SpacesPolicy.SCREEN_TITLE),
            Section("settings", "Настройки", "Настройки"),
        )
    }
}
