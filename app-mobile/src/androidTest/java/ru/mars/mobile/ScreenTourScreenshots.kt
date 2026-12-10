package ru.mars.mobile

import android.os.SystemClock
import android.os.ParcelFileDescriptor
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.scrollTo
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withContentDescription
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import org.hamcrest.Matchers.allOf
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import ru.mars.mobile.UiTestHarness.waitUntilDisplayed
import ru.mars.mobile.UiTestHarness.waitUntilGone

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

    /** Экраны, для которых не удалось получить дамп иерархии (см. [captureHierarchy]). */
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
            waitUntilDisplayed(withText(HUB_LABEL))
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
        // Дампы — вход для замеров §3 (поля, тач-цели). Кадры без единого
        // дампа не дают измерить геометрию, поэтому это провал, а не warning.
        check(dumpFailures.isEmpty()) {
            "не удалось снять дамп иерархии на ${dumpFailures.size} экранах: $dumpFailures"
        }
    }

    // --- Навигация ---------------------------------------------------------------------------

    private fun openSection(section: Section) {
        // scrollTo() обязателен: последний ряд плиток («Настройки») лежит ниже
        // сгиба, а click() по невидимой View падает PerformException, а не
        // прокручивает экран сам.
        onView(withContentDescription(section.tile)).perform(scrollTo(), click())
        waitUntilGone(withText(HUB_LABEL))
        waitUntilDisplayed(withText(section.title))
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
                waitUntilDisplayed(withText(HUB_LABEL))
                return
            } catch (t: Throwable) {
                lastError = t
            }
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
     * полей и тач-целей (vision по уменьшенному кадру врёт).
     *
     * Почему не `uiautomator dump /sdcard/...`: на API 34 shell-процесс
     * `uiautomator` ждёт idle и при живых анимациях (staggered появление
     * плиток, ProgressBar) отдаёт ПУСТОЙ файл — в CI тур упал на первом же
     * экране ровно так. `UiDevice.dumpWindowHierarchy` снимает иерархию через
     * UiAutomation в процессе теста и idle не ждёт.
     *
     * Доставка в `/sdcard/screens` — чанками base64: приложение под scoped
     * storage не может писать в корень `/sdcard`, а shell не может читать
     * `/sdcard/Android/data/<чужой-пакет>`, поэтому единственный общий адрес —
     * `echo <b64> | base64 -d >> file` от shell.
     */
    private fun captureHierarchy(stem: String) {
        val dump = "$SCREENS_DIR/$stem.xml"
        val bytes = runCatching {
            java.io.ByteArrayOutputStream().use { out ->
                device.dumpWindowHierarchy(out)
                out.toByteArray()
            }
        }.getOrNull()
        if (bytes == null || bytes.isEmpty()) {
            dumpFailures.add(stem)
            return
        }
        shell(": > $dump")
        val encoded = android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
        encoded.chunked(B64_CHUNK).forEach { chunk ->
            shell("echo '$chunk' | base64 -d >> $dump")
        }
        val dumpSize = shellOutput("stat -c %s $dump").trim().toLongOrNull() ?: -1L
        if (dumpSize <= 0) {
            // Кадр важнее дампа: один экран без иерархии ещё позволяет смотреть
            // вид, а падение тура лишило бы нас всех остальных кадров. Но если
            // дампов нет НИ ОДНОГО, замеры по §3 невозможны — это проверяет
            // captureAllSections в конце.
            dumpFailures.add(stem)
        }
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
        const val HUB_LABEL = "Разделы"
        const val SETTLE_MS = 700L
        const val IDLE_TIMEOUT_MS = 5_000L

        /** Размер чанка base64 при доставке дампа через shell (лимит длины argv). */
        const val B64_CHUNK = 4000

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
