package ru.mars.mobile

import android.content.Intent
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * Единая навигация нижнего бара (волна 38): бар стоит на КАЖДОМ экране, а не
 * только на главной — он заменил прежний правый бар как быстрый доступ.
 *
 * Здесь одно место, где вкладка превращается в переход. Экраны не дублируют
 * `when` по вкладкам: расхождение в одном экране давало бы разное поведение
 * одной и той же иконки (та же причина, что у [AppDestination]).
 *
 * Правила:
 * - тап по вкладке своего экрана НЕ открывает второй экземпляр: экран передаёт
 *   [onReselect] (главная прокручивается наверх) либо получает [Reselect.NONE];
 * - переход на другой раздел закрывает промежуточный экран, чтобы «Назад» не
 *   возвращал в покинутый раздел по кругу.
 */
object NavBarNavigation {

    /**
     * Что делать при тапе по УЖЕ активной вкладке. Отдельный тип, чтобы
     * вызывающий код не гадал, что значит `null`: «ничего» — это решение, а не
     * отсутствие решения.
     */
    enum class Reselect { NONE, SCROLL_TOP }

    /**
     * Вставляет бар вниз [root] и подключает переходы.
     *
     * Бар лежит в собственном контейнере, который забирает нижний safe-area:
     * иначе на жестовой навигации полоса уходит под системную панель, а если
     * safe-area отдавали и корню, и бару — получался двойной отступ.
     *
     * @param section текущий раздел экрана (null — главная);
     * @param onScrollTop действие при тапе по активной «Главной».
     */
    fun attach(
        activity: ComponentActivity,
        root: ViewGroup,
        section: AppDestination?,
        reselect: Reselect = Reselect.NONE,
        onScrollTop: (() -> Unit)? = null,
    ): BottomNavBar {
        val active = NavBarPolicy.activeTabFor(section)
        val dp = { v: Int -> MarsTheme.dp(activity, v) }
        val bar = BottomNavBar(activity, active) { tab ->
            when {
                // Переход по вкладке идёт через ОДИН ритм клиента ([ScreenTransitions]):
                // без него система берёт свою анимацию окна (на HyperOS — «всплытие»
                // с затемнением), и переход между экранами с новым GL-фоном читается
                // как рывок: первое, что видно у нового окна, — windowBackground, а
                // вёрстка появляется через несколько кадров.
                tab != active -> ScreenTransitions.start(activity, intentFor(activity, tab))
                reselect == Reselect.SCROLL_TOP && tab == NavBarTab.HOME -> onScrollTop?.invoke()
                // Своя вкладка без действия: переоткрытие дало бы второй экземпляр в стеке.
                else -> Unit
            }
        }
        val holder = FrameLayout(activity)
        holder.addView(bar.build(), FrameLayout.LayoutParams(-1, dp(NAV_BAR_HEIGHT_DP)))
        ViewCompat.setOnApplyWindowInsetsListener(holder) { view, insets ->
            val bottom = insets.getInsets(WindowInsetsCompat.Type.systemBars()).bottom
            view.setPadding(0, 0, 0, bottom)
            insets
        }
        ViewCompat.requestApplyInsets(holder)
        root.addView(holder, ViewGroup.LayoutParams(-1, -2))
        return bar
    }

    /** Переход по вкладке. Вынесен отдельно — проверяется тестом политики. */
    fun intentFor(activity: ComponentActivity, tab: NavBarTab): Intent = when (tab) {
        NavBarTab.HOME -> Intent(activity, HomeActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        NavBarTab.CHAT -> AppNavIntents.sessionListIntent(activity)
        NavBarTab.MUSIC -> AppNavIntents.sectionIntent(activity, AppDestination.MUSIC)
        NavBarTab.MORE -> Intent(activity, MoreActivity::class.java)
    }

    /** Высота бара — общая для всех экранов: 56dp (без safe-area снизу). */
    const val NAV_BAR_HEIGHT_DP = 56
}
