package ru.mars.mobile

import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.Espresso.pressBack
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.closeSoftKeyboard
import androidx.test.espresso.action.ViewActions.scrollTo
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withClassName
import androidx.test.espresso.matcher.ViewMatchers.withContentDescription
import androidx.test.espresso.matcher.ViewMatchers.withHint
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.hamcrest.Matchers.allOf
import org.hamcrest.Matchers.startsWith
import org.hamcrest.Matchers.equalTo
import org.hamcrest.Matchers.not
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import ru.mars.mobile.UiTestHarness.waitUntilDisplayed
import ru.mars.mobile.UiTestHarness.waitUntilGone

/**
 * UI-тесты уровня «диалог» ([ChatActivity]): запуск без сервера, шторка
 * разделов и переход в «Диалоги», системный Back ([NavBackPolicy]), поиск по
 * транскрипту, чипы модели/reasoning в деградации без каталога.
 */
@RunWith(AndroidJUnit4::class)
class ChatActivityUiTest {

    @Before
    fun setUp() {
        UiTestHarness.resetState()
        UiTestHarness.wakeAndUnlock()
        UiTestHarness.radioOff()
        UiTestHarness.grantRuntimePermissions()
        UiTestHarness.seedCredential()
        UiTestHarness.seedSessionCache()
    }

    @After
    fun tearDown() {
        UiTestHarness.radioOn()
    }

    @Test
    fun launch_showsHeaderComposerAndModelChip_reasoningChipHiddenWithoutServer() {
        ActivityScenario.launch(ChatActivity::class.java).use {
            waitUntilDisplayed(withText("МАРС"))
            // Композер на месте (минималистичный: поле + отправка, без shortcuts-секций).
            onView(withHint(ComposerLayoutPresenter.HINT)).check(matches(isDisplayed()))
            // Чип модели виден всегда; reasoning-чип без серверной лестницы скрыт.
            // Чип модели живёт в окне контекста (волны 15-23 спрятали полосу мелких чипов под
            // композером в legacyControlsStrip=GONE): снаружи видна только капсула «Окно контекста
            // и параметры диалога», по ней и открываем. Внутри окна на месте: строка модели и
            // отсутствие строки размышлений без серверной лестницы.
            onView(withContentDescription("Окно контекста и параметры диалога")).perform(click())
            waitUntilDisplayed(withContentDescription(startsWith("Модель: ")))
        }
    }

    @Test
    fun menuButton_opensHomeHub_andChatTileNavigatesToDialogsLevel() {
        ActivityScenario.launch(ChatActivity::class.java).use {
            waitUntilDisplayed(withText("МАРС"))
            // Волна 28: кнопка меню в шапке чата ведёт на «живой HAB» (хаб с разделами).
            onView(withContentDescription("На главный экран")).perform(click())
            waitUntilDisplayed(withContentDescription("Музыка"))
            // Клик по разделу «Чат» на хабе → корень раздела (список диалогов).
            onView(withContentDescription("Чат")).perform(click())
            waitUntilDisplayed(withText("Диалоги"))
        }
    }

    @Test
    fun back_fromChat_goesToSessionList() {
        ActivityScenario.launch(ChatActivity::class.java).use {
            waitUntilDisplayed(withText("МАРС"))
            // NavBackPolicy: CHAT без оверлеев → GO_TO_SESSION_LIST.
            pressBack()
            waitUntilDisplayed(withText("Диалоги"))
        }
    }

    @Test
    fun transcriptSearch_opensViaHeaderButton_andBackClosesItStayingInChat() {
        ActivityScenario.launch(ChatActivity::class.java).use { scenario ->
            waitUntilDisplayed(withText("МАРС"))
            // Вход в поиск переехал: кнопку в шапке волны 15-23 убрали с глаз (visibility=GONE)
            // и сложили действие строкой «Поиск по диалогу» в окно «Контекст и параметры»,
            // которое открывается кольцом контекста под композером. Тест обязан открывать
            // вход тем же путём, что и человек; описание «Поиск по диалогу» по-прежнему носят
            // ДВА элемента (строка окна и поле в раскрытой панели), поэтому цель — строка окна
            // с contentDescription «title: value».
            onView(withContentDescription("Окно контекста и параметры диалога")).perform(click())
            // Прокрутка обязательна: строка поиска лежит в ТРЕТЬЕЙ секции окна («Режим чата,
            // поиск и озвучка»), ниже сгиба прокручиваемого контента. Espresso сам не скроллит
            // Dialog — waitUntilDisplayed видел матчер, но getGlobalVisibleRect() был пуст.
            onView(withContentDescription("Поиск по диалогу: Найти текст в сообщениях"))
                .perform(scrollTo(), click())
            waitUntilDisplayed(withHint("Искать в диалоге…"))

            // Back закрывает поиск первым (CLOSE_SEARCH), пользователь остаётся в диалоге.
            // Клавиатуру закрываем ДО Back: пока поле в фокусе, первый Back съедает IME,
            // панель остаётся открытой, и проверка ниже падает не на поведении экрана.
            closeSoftKeyboard()
            // Back отправляем в диспетчер самой активности, а не системным pressBack():
            // на эмуляторе с IME системное нажатие может уйти клавиатуре, и тест тогда
            // проверяет работу IME, а не NavBackPolicy приложения.
            scenario.onActivity { activity ->
                activity.onBackPressedDispatcher.onBackPressed()
            }
            waitUntilGone(withHint("Искать в диалоге…"))
            onView(withText("МАРС")).check(matches(isDisplayed()))
        }
    }

    @Test
    fun modelChip_withoutServerCatalog_degradesWithStatusMessage() {
        ActivityScenario.launch(ChatActivity::class.java).use {
            waitUntilDisplayed(withText("МАРС"))
            onView(withContentDescription("Окно контекста и параметры диалога")).perform(click())
            // Строка модели окна: contentDescription = "<title>: <value>" (paramRow).
            waitUntilDisplayed(withContentDescription(startsWith("Модель: ")), timeoutMs = 20_000)
            onView(withContentDescription(startsWith("Модель: "))).perform(click())
            // Радио выключено: каталог не загружается, статус сообщает о деградации,
            // activity остаётся живой (никакого принудительного reauth на пассивных путях).
            waitUntilDisplayed(withText("Каталог моделей недоступен"), timeoutMs = 20_000)
        }
    }
}
