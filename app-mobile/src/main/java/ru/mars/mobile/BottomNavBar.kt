package ru.mars.mobile

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.core.content.ContextCompat
import androidx.core.graphics.toColorInt

/**
 * Нижний бар быстрых переходов (волна 37): 4 вкладки-иконки БЕЗ подписей
 * (решение владельца) с мягкой подсветкой активной.
 *
 * Состав и порядок вкладок, активная вкладка и видимость бара задаёт чистая
 * [NavBarPolicy]; здесь — только UI-обвязка: стеклянный фон
 * ([MarsTheme.GLASS_FILL]) с верхней hairline ([MarsTheme.BORDER_SUBTLE]),
 * иконки 22dp с тинтами [MarsTheme.NAV_ICON_ACTIVE]/[MarsTheme.NAV_ICON_IDLE],
 * круглая подложка 40dp ([MarsTheme.NAV_ACTIVE_BG]) плюс радиальный ореол
 * 44dp ([MarsTheme.NAV_ICON_GLOW] → прозрачный). Сплошной акцентной заливки
 * нет — бар читается как стекло поверх космоса.
 *
 * Зона нажатия каждой вкладки — не меньше 48dp: все четыре цели делят один
 * групповой делегат через [MarsTheme.expandTouchTarget] (одно поле
 * `parent.touchDelegate` на контейнер). Переход подсветки — ValueAnimator
 * 180ms, мгновенно при reduce-motion; scale не анимируется.
 */
class BottomNavBar(
    private val context: Context,
    private var activeTab: NavBarTab,
    private val onTabSelected: (NavBarTab) -> Unit,
) {

    private val tabViews = LinkedHashMap<NavBarTab, TabViews>()
    private var barAnimator: ValueAnimator? = null

    /** Корневая строка бара высотой 56dp для вставки вниз экрана. */
    fun build(): View {
        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(0) // прозрачный: стекло рисует фон-bar
            layoutParams = ViewGroup.LayoutParams(-1, dp(BAR_HEIGHT_DP))
        }
        val background = LayerDrawable(
            arrayOf(
                GradientDrawable().apply { setColor(MarsTheme.GLASS_FILL) },
                GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    setColor(MarsTheme.BORDER_SUBTLE)
                },
            ),
        ).apply {
            // Верхняя hairline 1dp поверх стеклянной заливки.
            setLayerInsetTop(1, dp(1))
            setLayerHeight(1, dp(1))
        }
        bar.background = background

        NavBarPolicy.tabs.forEach { tab ->
            bar.addView(buildTab(bar, tab), LinearLayout.LayoutParams(0, -1, 1f))
        }
        applyActiveState(instant = true)
        return bar
    }

    /** Переключить активную вкладку с плавным переходом подсветки. */
    fun setActiveTab(tab: NavBarTab) {
        if (tab == activeTab) return
        activeTab = tab
        applyActiveState(instant = false)
    }

    private fun buildTab(bar: ViewGroup, tab: NavBarTab): View {
        val label = TAB_LABELS.getValue(tab)
        val iconRes = context.resources
            .getIdentifier(NavBarPolicy.iconKeyFor(tab), "drawable", context.packageName)
            .takeIf { it != 0 } ?: R.drawable.mars_planet

        val glow = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            gradientType = GradientDrawable.RADIAL_GRADIENT
            gradientRadius = dp(GLOW_SIZE_DP).toFloat()
            setGradientCenter(0.5f, 0.5f)
            colors = intArrayOf(MarsTheme.NAV_ICON_GLOW, "#00000000".toColorInt())
        }
        val halo = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(MarsTheme.NAV_ACTIVE_BG)
        }
        val icon = ImageView(context).apply {
            setImageDrawable(ContextCompat.getDrawable(context, iconRes))
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            imageTintList = ColorStateList.valueOf(MarsTheme.NAV_ICON_IDLE)
        }
        val stack = FrameLayout(context).apply {
            layoutParams = FrameLayout.LayoutParams(dp(HALO_SIZE_DP), dp(HALO_SIZE_DP), Gravity.CENTER)
            addView(View(context).apply {
                layoutParams = FrameLayout.LayoutParams(dp(GLOW_SIZE_DP), dp(GLOW_SIZE_DP), Gravity.CENTER)
                background = glow
                visibility = View.GONE
            })
            addView(View(context).apply {
                layoutParams = FrameLayout.LayoutParams(dp(HALO_SIZE_DP), dp(HALO_SIZE_DP), Gravity.CENTER)
                background = halo
                visibility = View.GONE
            })
            addView(icon, FrameLayout.LayoutParams(dp(ICON_SIZE_DP), dp(ICON_SIZE_DP), Gravity.CENTER))
        }
        val tabView = FrameLayout(context).apply {
            isClickable = true
            isFocusable = true
            contentDescription = label
            val ripple = RippleDrawable(
                ColorStateList.valueOf(MarsTheme.RIPPLE),
                null,
                GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    setColor(MarsTheme.TEXT_STRONG)
                },
            )
            background = ripple
            addView(stack)
            setOnClickListener { onTabSelected(tab) }
            MarsTheme.expandTouchTarget(this)
        }
        tabViews[tab] = TabViews(tabView, stack.getChildAt(0), stack.getChildAt(1), icon)
        return tabView
    }

    private fun applyActiveState(instant: Boolean) {
        val reduced = isReducedMotion()
        barAnimator?.cancel()
        if (instant || reduced) {
            paintActiveState()
            return
        }
        // Плавный переход: альфа ореола/подложки и тинт иконки за 180ms.
        val from = HashMap<NavBarTab, Int>()
        tabViews.forEach { (tab, v) ->
            from[tab] = v.icon.imageTintList?.defaultColor ?: MarsTheme.NAV_ICON_IDLE
        }
        val anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = HIGHLIGHT_ANIM_MS
            addUpdateListener { a ->
                val t = a.animatedValue as Float
                tabViews.forEach { (tab, v) ->
                    val active = tab == activeTab
                    val alpha = if (active) t else 1f - t
                    v.glow.alpha = alpha
                    v.halo.alpha = alpha
                    val fromColor = from.getValue(tab)
                    val toColor = if (active) MarsTheme.NAV_ICON_ACTIVE else MarsTheme.NAV_ICON_IDLE
                    v.icon.imageTintList = ColorStateList.valueOf(blend(fromColor, toColor, t))
                }
            }
        }
        barAnimator = anim
        anim.start()
    }

    private fun paintActiveState() {
        tabViews.forEach { (tab, v) ->
            val active = tab == activeTab
            v.glow.visibility = if (active) View.VISIBLE else View.GONE
            v.glow.alpha = if (active) 1f else 0f
            v.halo.visibility = v.glow.visibility
            v.halo.alpha = v.glow.alpha
            v.icon.imageTintList = ColorStateList.valueOf(
                if (active) MarsTheme.NAV_ICON_ACTIVE else MarsTheme.NAV_ICON_IDLE
            )
        }
    }

    private fun blend(from: Int, to: Int, t: Float): Int {
        fun ch(f: Float, tt: Float) = (f + (tt - f) * t).toInt()
        return android.graphics.Color.argb(
            ch(android.graphics.Color.alpha(from).toFloat(), android.graphics.Color.alpha(to).toFloat()),
            ch(android.graphics.Color.red(from).toFloat(), android.graphics.Color.red(to).toFloat()),
            ch(android.graphics.Color.green(from).toFloat(), android.graphics.Color.green(to).toFloat()),
            ch(android.graphics.Color.blue(from).toFloat(), android.graphics.Color.blue(to).toFloat()),
        )
    }

    private fun isReducedMotion(): Boolean = MotionPolicy.isReducedMotion(
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        )
    )

    private fun dp(value: Int) = MarsTheme.dp(context, value)

    private data class TabViews(
        val root: View,
        val glow: View,
        val halo: View,
        val icon: ImageView,
    )

    private companion object {
        const val BAR_HEIGHT_DP = 56
        const val ICON_SIZE_DP = 22
        const val HALO_SIZE_DP = 40
        const val GLOW_SIZE_DP = 44
        const val HIGHLIGHT_ANIM_MS = 180L

        val TAB_LABELS: Map<NavBarTab, String> = mapOf(
            NavBarTab.HOME to "Главная",
            NavBarTab.CHAT to "Чат",
            NavBarTab.MUSIC to "Музыка",
            NavBarTab.MORE to "Ещё",
        )
    }
}

/**
 * Подключает нижний бар к корню экрана: создаёт [BottomNavBar] для раздела
 * [section], добавляет вниз [root] и возвращает. Навигацию выполняет колбэк
 * [onSelect] — сам переход по вкладке здесь не реализован (его подключает
 * архитектор).
 */
fun ComponentActivity.attachBottomNavBar(
    root: ViewGroup,
    section: AppDestination?,
    onSelect: (NavBarTab) -> Unit,
): BottomNavBar {
    val bar = BottomNavBar(this, NavBarPolicy.activeTabFor(section), onSelect)
    root.addView(
        bar.build(),
        ViewGroup.LayoutParams(-1, MarsTheme.dp(this, 56)),
    )
    return bar
}
