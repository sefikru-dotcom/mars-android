package ru.mars.mobile

import android.os.SystemClock
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.Espresso.pressBack
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.closeSoftKeyboard
import androidx.test.espresso.action.ViewActions.replaceText
import androidx.test.espresso.action.ViewActions.typeText
import androidx.test.espresso.assertion.ViewAssertions.doesNotExist
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.intent.Intents
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withClassName
import androidx.test.espresso.matcher.ViewMatchers.withContentDescription
import androidx.test.espresso.matcher.ViewMatchers.withHint
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.hamcrest.Matchers.allOf
import org.hamcrest.Matchers.equalTo
import org.hamcrest.Matchers.not
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import ru.mars.mobile.UiTestHarness.waitUntilDisplayed
import ru.mars.mobile.UiTestHarness.waitUntilGone

/**
 * UI-тесты уровня «Диалоги» ([ChatSessionsActivity]) на seeded офлайн-кэше:
 * запуск, шторка разделов, поиск, parent/subagent-дерево, кнопка раскрытия,
 * клик карточки и системный Back ([NavBackPolicy]).
 */
@RunWith(AndroidJUnit4::class)
class ChatSessionsUiTest {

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

    /** Запускает экран и ждёт, пока офлайн-снимок списка отрисуется. */
    private fun launchAndWaitForList(): ActivityScenario<ChatSessionsActivity> {
        val scenario = ActivityScenario.launch(ChatSessionsActivity::class.java)
        waitUntilDisplayed(withText(UiTestHarness.PARENT_TITLE))
        return scenario
    }

    @Test
    fun launch_showsHeaderAndCachedSessionsWithoutCollapsedChildren() {
        launchAndWaitForList().use {
            onView(withText("Диалоги")).check(matches(isDisplayed()))
            onView(withText(UiTestHarness.OTHER_TITLE)).check(matches(isDisplayed()))
            // Subagent-ребёнок скрыт под свёрнутым родителем.
            onView(withText(org.hamcrest.Matchers.containsString(ru.mars.mobile.SubagentWorkLabelPolicy.FALLBACK_GOAL))).check(doesNotExist())
            // Кнопка раскрытия воркеров у родителя.
            onView(withContentDescription("Развернуть воркеры")).check(matches(isDisplayed()))
        }
    }

    @Test
    fun menuButton_opensHomeHub() {
        launchAndWaitForList().use {
            // Волна 28: кнопка меню ведёт на «живой хаб» (HomeActivity) вместо шторки.
            // Сетка «Разделы» переехала в «Ещё»: на главной её нет, поэтому ждём бренд
            // (подстрокой — letterSpacing бренда ломает точное withText).
            onView(withContentDescription("На главный экран")).perform(click())
            waitUntilDisplayed(withText(org.hamcrest.Matchers.containsString("МАРС")))
            // Блок музыки на главной рисуется только когда состояние плеера пришло
            // с сервера; в офлайн-прогоне его нет, и ждать его — значит валить тест
            // на среде, а не на навигации. Достаточно факта перехода на хаб.
        }
    }

    @Test
    fun back_fromSessionList_opensHomeHub() {
        launchAndWaitForList().use {
            // NavBackPolicy волны 28: SESSION_LIST без оверлеев → GO_TO_HOME (хаб).
            //
            // Ждём бренд «МАРС», а не «Разделы»: сетка «Разделы» переехала в отдельный
            // экран «Ещё», и на главной её больше нет. letterSpacing бренда ломает
            // withText (это уже ловили в 64d3d70), поэтому сверяем подстроку.
            pressBack()
            waitUntilDisplayed(withText(org.hamcrest.Matchers.containsString("МАРС")))
        }
    }

    @Test
    fun search_filtersList_andShowsEmptyStateOnNoMatch() {
        launchAndWaitForList().use {
            // Волна 40-B: строки поиска больше нет на экране по умолчанию — её заменила
            // лупа в шапке. Поле существует только после раскрытия панели, поэтому
            // сначала жмём лупу; дальше логика фильтра прежняя.
            onView(withContentDescription("Поиск диалогов")).perform(click())
            waitUntilDisplayed(withHint("Поиск диалогов…"))
            // replaceText, а не typeText: IME эмулятора не умеет транслировать кириллицу
            // в key events, и typeText падает с «Failed to get key events for string».
            onView(withHint("Поиск диалогов…")).perform(
                replaceText(UiTestHarness.OTHER_TITLE), closeSoftKeyboard()
            )
            // Заголовок «Отдельный чат» совпадает ДВАЖДЫ: карточка списка (Button) и поле
            // поиска (EditText) с введённым текстом. Ожидание привязано к карточке по
            // классу, иначе Espresso падает на AmbiguousViewMatcher.
            waitUntilDisplayed(allOf(
                withClassName(equalTo(android.widget.Button::class.java.name)),
                withText(UiTestHarness.OTHER_TITLE),
            ))
            // Рендер списка отложен дебаунсом (RENDER_DEBOUNCE_MS), поэтому проверка
            // «родителя больше нет» должна ДОЖДАТЬСЯ перерисовки, а не читать иерархию
            // мгновенно: иначе тест видит старый список и падает не на фильтре.
            waitUntilGone(withText(UiTestHarness.PARENT_TITLE))

            onView(withHint("Поиск диалогов…")).perform(
                replaceText("zzz-такого-диалога-нет"), closeSoftKeyboard()
            )
            waitUntilDisplayed(withText("Ничего не найдено"))
        }
    }

    @Test
    fun expandWorkersButton_revealsSubagentChild_andHidesItAgain() {
        launchAndWaitForList().use {
            onView(withContentDescription("Развернуть воркеры")).perform(click())
            waitUntilDisplayed(withText(org.hamcrest.Matchers.containsString(ru.mars.mobile.SubagentWorkLabelPolicy.FALLBACK_GOAL)))
            // Строка ребёнка подписана темой его работы («Субагент» по умолчанию, если
            // worker_status без goal) — паритет с WebUI. Английское «Subagent» в UI
            // больше не рисуется, поэтому ожидание привязано к политике подписи.
            onView(withText(org.hamcrest.Matchers.containsString(
                ru.mars.mobile.SubagentWorkLabelPolicy.FALLBACK_GOAL
            ))).check(matches(isDisplayed()))
            // Тумблер переключился на «Свернуть воркеры».
            onView(withContentDescription("Свернуть воркеры")).check(matches(isDisplayed()))

            onView(withContentDescription("Свернуть воркеры")).perform(click())
            // Рендер списка пересоздаёт строки — свёрнутый ребёнок исчезает из иерархии.
            onView(withText(org.hamcrest.Matchers.containsString(ru.mars.mobile.SubagentWorkLabelPolicy.FALLBACK_GOAL))).check(doesNotExist())
        }
    }

    @Test
    fun cardClick_opensChatWithOfflineTranscriptCopy() {
        launchAndWaitForList().use {
            // Реальный переход: клик по заголовку карточки → ChatActivity c EXTRA_OPEN_SESSION_ID;
            // радио выключено → детали не загрузились → показана сохранённая копия транскрипта.
            onView(withText(UiTestHarness.PARENT_TITLE)).perform(click())
            waitUntilDisplayed(withText("МАРС"))
            waitUntilDisplayed(withText(UiTestHarness.CACHED_MESSAGE_TEXT))
            onView(withText(org.hamcrest.Matchers.containsString("сохранённая копия диалога")))
                .check(matches(isDisplayed()))
        }
    }

    @Test
    fun expandWorkersButton_doesNotOpenSession() {
        launchAndWaitForList().use {
            // Intents включены ПОСЛЕ запуска экрана, чтобы стартовый intent не учитывался.
            Intents.init()
            try {
                onView(withContentDescription("Развернуть воркеры")).perform(click())
                waitUntilDisplayed(withText(org.hamcrest.Matchers.containsString(ru.mars.mobile.SubagentWorkLabelPolicy.FALLBACK_GOAL)))
                Intents.assertNoUnverifiedIntents()
            } finally {
                Intents.release()
            }
        }
    }
}
