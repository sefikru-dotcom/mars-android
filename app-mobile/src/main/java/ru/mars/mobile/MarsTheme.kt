package ru.mars.mobile

import ru.mars.ui.MarsGradients
import ru.mars.ui.MarsPulsePolicy
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * Mars WebUI Design System Parity.
 * Pure Obsidian Dark Theme (#07080B) with Ruby Mars (#EF4444) accents,
 * subtle micro-borders (#1E2433), floating glass capsules and zero emojis.
 *
 * Пульсирует ТОЛЬКО альфа ореол-слоя. У пульсирующих точек ореол строится из
 * НЕПРОЗРАЧНОГО тона, а его альфу несёт сам drawable (`GradientDrawable.alpha`):
 * `LayerDrawable.setLayerAlpha` — скрытый API платформы (в API 34 его нет), и
 * альфа самого слоя — единственный публичный путь. Непульсирующие тона идут
 * прежним путём ([MarsGradients.glowRing]) — их вид не меняется ни на байт.
 */
object MarsTheme {
    // Primary palette.
    // Поверхности экрана — полупрозрачное обсидиановое стекло: сквозь них мягко
    // просвечивает живой космос с красной планетой. Плотность (72–85%) подобрана
    // замером по худшему пикселю кадра, а не на глаз: на 66–77% стекла мелкий
    // TEXT_MUTED держит порог AA, ниже — проваливается на ярком лимбе.
    const val BG = 0xff07080b.toInt()
    /** Боковая шторка разделов: 85% стекла, читается как слой над кадром. */
    const val SIDEBAR = 0xd80a0d14.toInt()
    /** Панели, инпуты, кнопки шапки: 72% стекла. */
    const val SURFACE = 0xb810141e.toInt()
    /** Чипы, подложки, вторичные плашки: 66% стекла. */
    const val SURFACE_SUBTLE = 0xa8141926.toInt()
    /** Карточки диалогов, проектов, задач, мини-плеера: 77% стекла. */
    const val SURFACE_CARD = 0xc4151b28.toInt()

    // Borders
    const val BORDER = 0xff212634.toInt()
    const val BORDER_SUBTLE = 0xff171c26.toInt()
    const val BORDER_MUTED = 0xff283042.toInt()
    /** Thin hairline border for floating modal surfaces (dialogs, sheets). */
    const val BORDER_DIALOG = 0xff1e2433.toInt()
    
    // Accent Ruby
    const val ACCENT = 0xffef4444.toInt()
    const val ACCENT_HOVER = 0xfff87171.toInt()
    const val ACCENT_BG = 0x26ef4444.toInt() // 15% alpha
    /** 20%-alpha accent border for accent-tinted pills/buttons (WebUI `rgba(239,68,68,.2)`). */
    const val ACCENT_BORDER = 0x33ef4444.toInt()
    const val ACCENT_TEXT = 0xfffca5a5.toInt()

    /** Standard 20% white ripple for every interactive surface (buttons, icon buttons). */
    const val RIPPLE = 0x33ffffff.toInt()

    // ---- Мягкая подсветка активной навигации (волна 37) ----
    /**
     * Подложка АКТИВНОГО пункта нижнего бара быстрых переходов.
     *
     * 14% акцента, а не заливка: бар стоит на живом фоне и не должен спорить
     * с контентом. Глянцевый акцентный круг читается как «выбрано», но не
     * превращается в красную плашку под каждой иконкой.
     */
    const val NAV_ACTIVE_BG = 0x24ef4444.toInt()

    /**
     * Верхняя «дыхательная» линия активного пункта — 55% акцента.
     * Мягкое свечение вместо жёсткой рамки: подсветка идёт от иконки, а не от контура.
     */
    const val NAV_ACTIVE_GLOW = 0x8CEF4444.toInt()

    /**
     * Мягкий ореол вокруг иконки активного пункта (радиальный градиент,
     * 26% акцента в центре → прозрачность). Работает как подсветка снизу.
     */
    const val NAV_ICON_GLOW = 0x42ef4444.toInt()

    // ---- Композер: тёмный космический ореол кнопок (паритет с WebUI `.send-btn`) ----
    /**
     * Ореол второстепенных кнопок композера (скрепка, микрофон): глубокое тёмно-кобальтовое
     * стекло 72%, а не сплошная заливка. Кнопка на капсуле читается как отдельный слой над
     * космосом, но не спорит с акцентом: акцент в композере один — звезда отправки.
     */
    const val COMPOSER_ACTION_BG = 0xB8121620.toInt()
    /** Тонкая стеклянная грань второстепенных кнопок: 1dp, 15% белого. */
    const val COMPOSER_ACTION_BORDER = 0x26FFFFFF
    /**
     * Глубокий тёмный ореол звезды отправки — паритет с WebUI
     * `rgba(26, 16, 22, 0.85)`. Звезда живёт В тёмном ореоле: залитый ярко-красный круг
     * съедал иконку и делал отправку «кнопкой-плашкой», а не главным действием капсулы.
     */
    const val SEND_HALO_BG = 0xD81A1018.toInt()
    /** Деликатное рубиновое кольцо ореола звезды: 45% акцента, 1dp. */
    const val SEND_HALO_BORDER = 0x73EF4444
    /** Мягкое тёплое свечение самой звезды внутри тёмного ореола. */
    const val SEND_STAR_TINT = 0xFFFCA5A5.toInt()
    /** Ореол в фазе «останавливаю…»: тот же тёмный рубин, но плотнее и с акцентным кольцом. */
    const val SEND_HALO_STOPPING_BG = 0xD82A1215.toInt()

    // ---- Стекло (паритет с app-tv) ----
    /**
     * Подложка «стеклянной» карточки: 72% непрозрачности #10141E поверх кадра.
     * Те же значения, что у TV (mars_glass_fill), — один бренд, один токен.
     *
     * Почему не плотнее и не прозрачнее: 72% — замер по худшему пикселю фона
     * (яркий лимб планеты). На нём [TEXT_MUTED] держит 4.83:1, то есть проходит
     * WCAG AA для мелкого текста; при 55% тот же текст падает до 3.94:1 и
     * подписи в карточках, лежащих на освещённой части планеты, перестают
     * читаться. Плотнее — стекло превращается в глухую заливку и теряет смысл.
     */
    const val GLASS_FILL = 0xb810141e.toInt()
    /** Стекло под нажатием/фокусом: чуть светлее, геометрия та же. */
    const val GLASS_FILL_FOCUSED = 0xcc161c28.toInt()
    /** Hairline-рамка стекла: 20% белого. */
    const val GLASS_STROKE = 0x33ffffff.toInt()
    /**
     * Стеклянная панель модальных окон и шторок: 81% обсидиана.
     *
     * Плотнее карточек намеренно: диалог — поверхность, на которой принимают
     * решение, и лежит он поверх затемнения 55%, а не поверх чистого кадра.
     * 81% даёт космосу просвечивать по краям и держит контраст текста внутри.
     */
    const val GLASS_PANEL = 0xd010141e.toInt()
    /** Чипы композера и шапки: 66% стекла — мельче карточек, но читаемы. */
    const val GLASS_CHIP = 0xa8121723.toInt()
    /**
     * Приглушённый текст НА стекле. Обычный [TEXT_MUTED] (#8B95A5) на
     * полупрозрачной подложке даёт 4.83:1 на ярком лимбе, этот тон — 5.85:1.
     * Тот же приём и то же значение, что `mars_muted_on_glass` на TV.
     */
    const val TEXT_MUTED_ON_GLASS = 0xff9aa5b4.toInt()

    /**
     * Вуаль экрана поверх кадра: полупрозрачный обсидиан ПОД всем контентом.
     *
     * Прозрачного корня недостаточно. Оконный слой уже гасит кадр до 62%, но
     * часть текста лежит не в карточках, а прямо на фоне: подписи шапки,
     * статус-строки, чипы подсказок. На самом ярком участке лимба [TEXT_MUTED]
     * на голом кадре даёт 2.25:1 — вдвое ниже порога. С этой вуалью (22%)
     * тот же текст держит порог AA, [TEXT] — двузначный контраст, а планета
     * остаётся сочной: просвечивание есть, «мёртвой заливки» нет.
     *
     * Почему не решено одним цветом окна: окно рисует и заставку, где кадр
     * обязан быть на полной яркости. Вуаль — свойство экрана, не окна.
     *
     * 22%, а не 42%: контент теперь лежит на полупрозрачном стекле (66–81%),
     * и прежняя вуаль вместе с ним гасила кадр до «тёмного пятна» вместо
     * планеты. 22% — лёгкая вуаль: фон читается как глубокий космос, а текст
     * держат сами стеклянные подложки, а не затемнение экрана.
     */
    const val SCREEN_VEIL = 0x3805070c.toInt()
    
    // Text colors
    const val TEXT = 0xfff1f5f9.toInt()
    const val TEXT_STRONG = 0xffffffff.toInt()
    const val TEXT_MUTED = 0xff8b95a5.toInt()
    const val TEXT_EM = 0xffcbd5e1.toInt()

    // ---- Иконки нижнего бара быстрых переходов (волна 37) ----
    /**
     * Иконка активного пункта: акцент, но не «пламенеющий».
     *
     * Объявлено ПОСЛЕ [ACCENT] и [TEXT_MUTED]: константы-ссылки на ещё не
     * инициализированные `const val` не компилируются («must be initialized»),
     * а порядок в объекте читается сверху вниз.
     */
    const val NAV_ICON_ACTIVE = ACCENT

    /** Иконка неактивного пункта: приглушённый текст, а не серый «выключенный». */
    const val NAV_ICON_IDLE = TEXT_MUTED

    // Thoughts (blue subtle tone for reasoning accordion)
    const val THOUGHT_BG = 0x143b82f6.toInt()
    const val THOUGHT_BORDER = 0x333b82f6.toInt()
    
    // Chat & Code
    // Тона пузырей и карточек — тоже стекло: под ними живой кадр, поэтому
    // непрозрачных значений здесь больше нет.
    const val USER_BUBBLE = 0xff1c2436.toInt()
    const val USER_BORDER = 0xff2b374e.toInt()
    /** Карточка ответа Mars: 69% стекла, тон светлее кадра (иначе «плита»). */
    const val BOT_CARD = 0xb00f131c.toInt()
    const val BOT_BORDER = 0xff1b2230.toInt()
    /** Блок кода: 80% стекла — код читается на почти чёрном, но кадр виден. */
    const val CODE_BG = 0xcc080a10.toInt()
    const val CODE_BORDER = 0xff1c2331.toInt()

    // Quote & divider (WebUI blockquote grammar: подложка + вертикальный бар)
    /** Подложка строки цитаты — тот же тон, что у inline-кода (surface_subtle). */
    const val QUOTE_BG = 0xb0141822.toInt()
    /** Вертикальный бар слева от цитаты. */
    const val QUOTE_BAR = 0xffef4444.toInt()
    /** Горизонтальный разделитель блоков: рисуется View 1dp, не глифом. */
    const val DIVIDER = 0xff212634.toInt()
    
    // Status colors
    const val STATUS_ONLINE = 0xff22c55e.toInt()
    const val STATUS_ERROR = 0xffef4444.toInt()
    const val STATUS_WARNING = 0xfff59e0b.toInt()
    const val STATUS_INFO = 0xff38bdf8.toInt()

    fun dp(context: Context, value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics
        ).toInt()
    }

    // =====================================================================
    // Шкалы дизайн-системы: отступы, кегли, радиусы, тач-цели
    // =====================================================================
    /**
     * Горизонтальные поля экрана. Единственное значение для шапки, заголовков
     * секций, карточек и сеток: до появления шкалы «МАРС», «Разделы» и плитки
     * стояли на разных отступах (0 / 0 / 16 dp), и экран читался косым.
     */
    const val GUTTER_DP = 16

    /** Вертикальный ритм между блоками экрана и внутри карточек. */
    const val SPACE_XS_DP = 4
    const val SPACE_SM_DP = 8
    const val SPACE_MD_DP = 12
    const val SPACE_LG_DP = 16
    const val SPACE_XL_DP = 24

    /**
     * Кегли. До шкалы в экранах жило 19 разных размеров (11 / 11.5 / 12 / 12.5 /
     * 13 / 13.5 / 14 …), и иерархия заголовков разъезжалась между экранами.
     * Значения — ступени, а не произвольные числа: каждая следующая заметно
     * отличается от предыдущей, поэтому уровни читаются глазом.
     */
    const val TEXT_CAPTION_SP = 11f
    const val TEXT_LABEL_SP = 13f
    const val TEXT_BODY_SP = 15f
    const val TEXT_TITLE_SP = 17f
    const val TEXT_HEADLINE_SP = 22f
    const val TEXT_DISPLAY_SP = 28f
    /** Единственный дисплейный акцент крупнее заголовка: счётчик-герой. */
    const val TEXT_HERO_SP = 34f

    /** Радиусы: чип, карточка, крупная панель, «пилюля». */
    const val RADIUS_CHIP_DP = 8
    const val RADIUS_CARD_DP = 12
    const val RADIUS_PANEL_DP = 16
    const val RADIUS_PILL_DP = 999

    /**
     * Минимальная сторона тач-цели. Ниже 48 dp палец промахивается по кнопке;
     * до шкалы иконочные кнопки жили на 30–34 dp (25 штук на 34 dp).
     * Визуальный размер иконки может быть меньше — увеличивается ЗОНА нажатия.
     */
    const val TOUCH_TARGET_DP = 48

    /**
     * Гарантированно применяет боковые поля экрана вместе с системными inset.
     *
     * Почему отдельная функция: `setOnApplyWindowInsetsListener` ставит padding
     * только когда система пришлёт insets. Если слушатель навешен ПОСЛЕ первого
     * layout-прохода (или View пересоздана), padding остаётся нулевым, и весь
     * экран липнет к краям — именно это и случилось на хабе (замер: x=0…411 dp).
     * Здесь поля выставляются сразу, а insets только добавляют top/bottom.
     */
    fun applyScreenInsets(view: View, horizontalDp: Int = GUTTER_DP) {
        val context = view.context
        val h = dp(context, horizontalDp)
        val vMin = dp(context, SPACE_SM_DP)
        fun apply(top: Int, bottom: Int) {
            view.setPadding(h, vMin + top, h, vMin + bottom)
        }
        apply(systemTopInset(view), systemBottomInset(view))
        ViewCompat.setOnApplyWindowInsetsListener(view) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(h, vMin + bars.top, h, vMin + bars.bottom)
            insets
        }
        ViewCompat.requestApplyInsets(view)
    }

    private fun systemTopInset(view: View): Int {
        val rootInsets = ViewCompat.getRootWindowInsets(view) ?: return 0
        return rootInsets.getInsets(WindowInsetsCompat.Type.systemBars()).top
    }

    private fun systemBottomInset(view: View): Int {
        val rootInsets = ViewCompat.getRootWindowInsets(view) ?: return 0
        return rootInsets.getInsets(WindowInsetsCompat.Type.systemBars()).bottom
    }

    /** Минимальная зона нажатия для иконочной кнопки: визуал меньше, цель — 48 dp. */
    fun touchTarget(context: Context, visualDp: Int): Int =
        maxOf(visualDp, TOUCH_TARGET_DP).let { dp(context, it) }

    /**
     * Расширяет ЗОНУ НАЖАТИЯ до [TOUCH_TARGET_DP], не меняя визуальный размер.
     *
     * Почему не увеличить саму кнопку: круг 34 dp в шапке чата или в плеере
     * стоит в плотном ряду, и раздувание до 48 dp сдвигает соседей и ломает
     * компоновку. Material разрешает ровно обратное: визуал меньше, цель —
     * не меньше 48 dp. [android.view.TouchDelegate] транслирует касание,
     * попавшее в расширенный прямоугольник, в саму кнопку.
     *
     * Несколько кнопок в одном контейнере (шапка чата, панель плеера) делят
     * один групповой делегат: `parent.touchDelegate` — единственное поле, и
     * вторая установка молча стёрла бы первую.
     */
    fun expandTouchTarget(view: View) {
        view.post {
            val parent = view.parent as? ViewGroup ?: return@post
            val rect = Rect()
            view.getHitRect(rect)
            val min = dp(view.context, TOUCH_TARGET_DP)
            val dx = ((min - rect.width()) / 2).coerceAtLeast(0)
            val dy = ((min - rect.height()) / 2).coerceAtLeast(0)
            if (dx == 0 && dy == 0) return@post
            rect.inset(-dx, -dy)
            TouchTargetGroup.attach(parent, rect, view)
        }
    }

    /** Групповой TouchDelegate: одно поле на контейнер, много целей внутри. */
    private object TouchTargetGroup {
        fun attach(parent: ViewGroup, rect: Rect, view: View) {
            val current = parent.touchDelegate
            val group = current as? GroupTouchDelegate
                ?: GroupTouchDelegate(parent).also { parent.touchDelegate = it }
            group.add(rect, view)
        }
    }

    /**
     * Переносит касание в нужную кнопку. Выбор цели — в чистой
     * [TouchTargetPolicy] (покрыт JVM-тестом); здесь только Android-обвязка:
     * координаты и `dispatchTouchEvent`.
     */
    private class GroupTouchDelegate(private val host: ViewGroup) :
        android.view.TouchDelegate(Rect(), host) {

        private val rects = ArrayList<TouchTargetPolicy.Target>(4)
        private val views = ArrayList<View>(4)
        private var activeIndex = -1

        fun add(rect: Rect, view: View) {
            rects += TouchTargetPolicy.Target(rect.left, rect.top, rect.right, rect.bottom)
            views += view
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                activeIndex = TouchTargetPolicy.resolve(rects, event.x.toInt(), event.y.toInt())
            }
            if (activeIndex !in views.indices) return false
            val target = views[activeIndex]
            dispatchTranslated(host, target, event)
            if (event.actionMasked == MotionEvent.ACTION_UP ||
                event.actionMasked == MotionEvent.ACTION_CANCEL
            ) {
                activeIndex = -1
            }
            return true
        }

        /**
         * Пересчитывает координаты из системы контейнера в систему кнопки через
         * экранные позиции: вложенность контейнеров (строка → группа → кнопка)
         * делает арифметику по `left/top` неверной.
         */
        private fun dispatchTranslated(hostView: ViewGroup, target: View, event: MotionEvent) {
            val hostLoc = IntArray(2).also { hostView.getLocationOnScreen(it) }
            val targetLoc = IntArray(2).also { target.getLocationOnScreen(it) }
            val copy = MotionEvent.obtain(event)
            copy.offsetLocation(
                (hostLoc[0] - targetLoc[0]).toFloat(),
                (hostLoc[1] - targetLoc[1]).toFloat(),
            )
            try {
                target.dispatchTouchEvent(copy)
            } finally {
                copy.recycle()
            }
        }
    }

    // =====================================================================
    // Кэш шаблонов Drawable (горячий путь рендера чата)
    // =====================================================================
    /**
     * Кэшировать Drawable по параметрам безопасно ТОЛЬКО в форме «шаблон +
     * независимая копия»: один и тот же экземпляр Drawable нельзя разделять
     * между View — setBackground привязывает к нему callback и bounds
     * конкретной View, и при переиспользовании экземпляра bounds последних
     * layout-проходов перезаписывают предыдущие (артефакты отрисовки), а
     * callback удерживает View (утечка). setCallback(null) от bounds не
     * спасает, поэтому разделяемый экземпляр не кэшируется вообще.
     *
     * Вместо этого кэш хранит полностью настроенные «шаблоны» (GradientDrawable
     * не держит Context — dp() сводится к float-параметрам), а наружу
     * выдаётся копия `constantState.newDrawable().mutate()`: mutate() даёт
     * копии собственный GradientState, шаблон остаётся нетронутым, у каждой
     * View свой экземпляр — визуальных отличий от свежепостроенного drawable
     * нет. В ключ включён densityDpi: параметры зависят от плотности, кэш не
     * должен протекать между конфигурациями. Ограничение размера — LRU.
     *
     * RippleDrawable (button/circleIconButton) НЕ кэшируется даже шаблонами:
     * ripple хранит per-view состояние нажатия/hotspot, а эти фабрики
     * вызываются один раз на настройку контрола, а не на кадр стрима.
     */
    private const val TEMPLATE_CACHE_MAX = 32
    private const val KIND_PILL = 1
    private const val KIND_CARD = 2
    private const val KIND_GRADIENT_CARD = 3
    private const val KIND_OVAL = 4
    private const val KIND_GLOW_BACKDROP = 5
    private const val KIND_STATUS_BADGE = 6

    private data class DrawableKey(
        val kind: Int,
        val densityDpi: Int,
        val a: Int = 0,
        val b: Int = 0,
        val c: Int = 0,
        val d: Int = 0,
        val e: Int = 0,
        val f: Int = 0,
    )

    private val drawableTemplates = ThreadSafeLru<DrawableKey, GradientDrawable>(TEMPLATE_CACHE_MAX)

    private fun cachedGradient(
        key: DrawableKey,
        build: () -> GradientDrawable,
    ): GradientDrawable {
        val template = drawableTemplates.get(key) ?: build().also { drawableTemplates.put(key, it) }
        // Если платформа не отдаёт constantState (JVM unit-тесты с
        // returnDefaultValues), fallback — свежая сборка без кэша.
        val copy = template.constantState?.newDrawable()?.mutate() as? GradientDrawable
        return copy ?: build()
    }

    private fun densityKey(context: Context, kind: Int) =
        DrawableKey(kind, context.resources.displayMetrics.densityDpi)

    /** Floating rounded pill / capsule (for composer, model selector, quick chips) */
    fun pill(context: Context, bg: Int, strokeColor: Int = BORDER, strokeWidthDp: Int = 1): GradientDrawable {
        val key = densityKey(context, KIND_PILL).copy(a = bg, b = strokeColor, c = strokeWidthDp)
        return cachedGradient(key) {
            GradientDrawable().apply {
                setColor(bg)
                cornerRadius = dp(context, 999).toFloat()
                if (strokeWidthDp > 0) setStroke(dp(context, strokeWidthDp), strokeColor)
            }
        }
    }

    /** Rounded card with subtle border */
    fun card(context: Context, bg: Int, radiusDp: Int = RADIUS_CARD_DP, strokeColor: Int = BORDER, strokeWidthDp: Int = 1): GradientDrawable {
        val key = densityKey(context, KIND_CARD).copy(a = bg, b = radiusDp, c = strokeColor, d = strokeWidthDp)
        return cachedGradient(key) {
            GradientDrawable().apply {
                setColor(bg)
                cornerRadius = dp(context, radiusDp).toFloat()
                if (strokeWidthDp > 0) setStroke(dp(context, strokeWidthDp), strokeColor)
            }
        }
    }

    /** Interactive button with ripple effect and rounded corners */
    fun button(context: Context, bg: Int, radiusDp: Int = 10, strokeColor: Int = 0): RippleDrawable {
        val content = GradientDrawable().apply {
            setColor(bg)
            cornerRadius = dp(context, radiusDp).toFloat()
            if (strokeColor != 0) setStroke(dp(context, 1), strokeColor)
        }
        val mask = GradientDrawable().apply {
            setColor(TEXT_STRONG)
            cornerRadius = dp(context, radiusDp).toFloat()
        }
        val rippleColor = ColorStateList.valueOf(RIPPLE)
        return RippleDrawable(rippleColor, content, mask)
    }

    /**
     * Кликабельная карточка: та же геометрия, что у [card], но с волной нажатия.
     *
     * Зачем отдельно, а не [button]: карточки и плитки хаба рисуются `card()`,
     * у которого нет состояния нажатия. `isClickable = true` при этом стоит —
     * палец нажимает, ничего не подсвечивается, и элемент читается как «мёртвый».
     * Радиус и обводка повторяют [card] байт-в-байт, поэтому визуально это та же
     * карточка, отличающаяся только откликом.
     */
    fun clickableCard(
        context: Context,
        bg: Int,
        radiusDp: Int = RADIUS_CARD_DP,
        strokeColor: Int = BORDER,
    ): RippleDrawable {
        val content = GradientDrawable().apply {
            setColor(bg)
            cornerRadius = dp(context, radiusDp).toFloat()
            setStroke(dp(context, 1), strokeColor)
        }
        val mask = GradientDrawable().apply {
            setColor(TEXT_STRONG)
            cornerRadius = dp(context, radiusDp).toFloat()
        }
        return RippleDrawable(ColorStateList.valueOf(RIPPLE), content, mask)
    }

    /** Circular action icon button with ripple */
    fun circleIconButton(
        context: Context,
        drawableRes: Int,
        contentDesc: String,
        bg: Int = SURFACE_SUBTLE,
        iconTint: Int = TEXT,
        sizeDp: Int = 40,
        strokeColor: Int = BORDER
    ): ImageButton {
        return ImageButton(context).apply {
            contentDescription = contentDesc
            val normal = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(bg)
                if (strokeColor != 0) setStroke(dp(context, 1), strokeColor)
            }
            val mask = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(TEXT_STRONG)
            }
            background = RippleDrawable(ColorStateList.valueOf(RIPPLE), normal, mask)
            setImageDrawable(ContextCompat.getDrawable(context, drawableRes))
            imageTintList = ColorStateList.valueOf(iconTint)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            val pad = dp(context, 10)
            setPadding(pad, pad, pad, pad)
            // Визуальный круг остаётся компактным, но зона нажатия доводится до
            // 48 dp: до этого кнопки 30–34 dp промахивались под палец.
            expandTouchTarget(this)
        }
    }

    /**
     * Кнопка отправки: овальный ТЁМНЫЙ ореол со звездой внутри (паритет с WebUI
     * `.send-btn`: `rgba(26,16,22,.85)` + рубиновая грань `rgba(239,68,68,.45)`).
     *
     * Почему не [circleIconButton] с `bg = ACCENT`: залитый ярко-красный круг превращал
     * главное действие капсулы в «ещё одну красную плашку», а звезда внутри него терялась.
     * Тёмный ореол держит акцент кольцом и свечением иконки, поэтому звезда читается
     * как звезда в космосе, а не как пиктограмма на красной бляшке.
     *
     * Фаза `stopping` (ход уже отменён, ответ ещё доигрывает) — тот же тёмный ореол, но
     * плотнее ([SEND_HALO_STOPPING_BG]) и с акцентным кольцом [ACCENT]: кнопка обещает
     * остановку, но не заливается красным целиком.
     */
    fun sendHaloBackground(context: Context, stopping: Boolean = false): RippleDrawable {
        val fill = if (stopping) SEND_HALO_STOPPING_BG else SEND_HALO_BG
        val ring = if (stopping) ACCENT else SEND_HALO_BORDER
        val normal = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(fill)
            setStroke(dp(context, 1), ring)
        }
        val mask = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(TEXT_STRONG)
        }
        return RippleDrawable(ColorStateList.valueOf(RIPPLE), normal, mask)
    }

    /**
     * Small circular status dot, tinted with a STATUS_* color — replaces the `●` text glyph
     * (font-dependent metrics/color across OEM skins, same anti-pattern as emojis). The caller
     * sets the layout size (8 dp matches the WebUI status bullets).
     */
    fun statusDot(context: Context, color: Int): View {
        return View(context).apply {
            background = ovalDrawable(context, color)
        }
    }

    /** Кэшируемый шаблон круга: выдаёт независимую копию (см. [cachedGradient]). */
    private fun ovalDrawable(context: Context, color: Int): GradientDrawable =
        cachedGradient(densityKey(context, KIND_OVAL).copy(a = color)) {
            GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(color)
            }
        }

    // =====================================================================
    // Obsidian Depth — layered surfaces & gradient cards (see MarsGradients)
    // =====================================================================

    // Background depth layers: farthest -> nearest (Obsidian Deep Glass ramp).
    /** Deepest app background (obsidian). */
    const val DEPTH_BG = MarsGradients.BG
    /** Base surface layer (screens, panels). */
    const val SURFACE_0 = MarsGradients.SURFACE_0
    /** Raised layer (cards, lists). */
    const val SURFACE_1 = MarsGradients.SURFACE_1
    /** Higher layer (popovers, dialogs). */
    const val SURFACE_2 = MarsGradients.SURFACE_2
    /** Nearest layer (menus, floating capsules). */
    const val SURFACE_3 = MarsGradients.SURFACE_3

    /** Running/done status accents (online/error/warning/info live above). */
    const val STATUS_RUNNING = MarsGradients.STATUS_RUNNING
    const val STATUS_DONE = MarsGradients.STATUS_DONE

    /**
     * Подложка заблокированной карточки канбана: warn-тон 10% поверх поверхности.
     * Токен заведён здесь, а не литералом в экране, — иначе у канбана появляется
     * своя палитра и он расходится с остальными экранами при следующей правке темы.
     */
    val BLOCKED_CARD_BG = MarsGradients.withAlpha(STATUS_WARNING, MarsGradients.BADGE_BG_ALPHA)

    /** Затемнение под полноэкранным просмотром изображения (lightbox). 90% чёрного. */
    const val LIGHTBOX_SCRIM = 0xE6000000.toInt()

    /** Maps a pure [MarsGradients.Angle] onto the Android gradient orientation. */
    private fun orientationOf(angle: MarsGradients.Angle): GradientDrawable.Orientation = when (angle) {
        MarsGradients.Angle.TOP_BOTTOM -> GradientDrawable.Orientation.TOP_BOTTOM
        MarsGradients.Angle.TL_BR -> GradientDrawable.Orientation.TL_BR
        MarsGradients.Angle.LEFT_RIGHT -> GradientDrawable.Orientation.LEFT_RIGHT
    }

    /**
     * Builds the gradient card drawable for a [MarsGradients.GradientSpec]:
     * two-stop LINEAR_GRADIENT fill, hairline stroke, rounded corners (999 dp = capsule).
     */
    fun gradientCard(context: Context, spec: MarsGradients.GradientSpec): GradientDrawable {
        val key = densityKey(context, KIND_GRADIENT_CARD).copy(
            a = spec.startColor,
            b = spec.endColor,
            c = spec.angle.ordinal,
            d = spec.radiusDp,
            e = spec.strokeColor,
            f = spec.strokeWidthDp,
        )
        return cachedGradient(key) {
            val radius = if (spec.isCapsule) dp(context, 999).toFloat() else dp(context, spec.radiusDp).toFloat()
            GradientDrawable(
                orientationOf(spec.angle),
                intArrayOf(spec.startColor, spec.endColor)
            ).apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = radius
                if (spec.hasStroke) {
                    setStroke(dp(context, spec.strokeWidthDp), spec.strokeColor)
                }
            }
        }
    }

    /** User bubble: deep noble sapphire gradient with a thin rim light. */
    fun userBubble(context: Context): GradientDrawable = gradientCard(context, MarsGradients.USER_BUBBLE)

    /**
     * Стеклянная подложка: полупрозрачная заливка + hairline-рамка.
     *
     * ЭТО НЕ [card] с полупрозрачным цветом: там solid из одного тона, и на
     * ярком участке кадра такой прямоугольник читается как «вырезанная дыра» —
     * текст просвечивает вместе с планетой. Здесь верхний слой плотнее нижнего
     * (лёгкий градиент), поэтому стекло даёт и «просвечивание», и стабильный
     * контраст: замер по худшему пикселю кадра — [TEXT_MUTED] 4.83:1,
     * [TEXT_MUTED_ON_GLASS] 5.85:1, [TEXT] 13.3:1.
     */
    fun glassSurface(
        context: Context,
        radiusDp: Int = 14,
        fill: Int = GLASS_FILL,
        strokeColor: Int = GLASS_STROKE,
        strokeWidthDp: Int = 1,
    ): GradientDrawable = card(context, fill, radiusDp, strokeColor, strokeWidthDp)

    /** Bot message card: deep graphite gradient with a micro border. */
    fun botMessageCard(context: Context): GradientDrawable = gradientCard(context, MarsGradients.BOT_CARD)

    /** Thinking ("Мысли") card: translucent sapphire haze gradient. */
    fun thinkingCard(context: Context): GradientDrawable = gradientCard(context, MarsGradients.THINKING_CARD)

    /** Tool call card: matte technical graphite gradient. */
    fun toolCallCard(context: Context): GradientDrawable = gradientCard(context, MarsGradients.TOOL_CARD)

    /**
     * Капсула композера: полупрозрачное стекло с тонкой рамкой и мягким свечением.
     *
     * Спека [MarsGradients.COMPOSER_CAPSULE] остаётся непрозрачной и её держит
     * контракт глубины (`MarsThemeDepthTest`), но на экране капсула обязана быть
     * стеклом: сквозь неё видно кадр, иначе поле ввода читается как глухая плита
     * поверх космоса. Поэтому здесь собирается собственная стеклянная спека:
     * те же геометрия, угол и ореол, но заливка 78% и стеклянная рамка #55384664.
     */
    private val COMPOSER_GLASS = MarsGradients.GradientSpec(
        name = "composerGlass",
        startColor = 0xc8131722.toInt(),
        endColor = 0xc80d1017.toInt(),
        angle = MarsGradients.Angle.TOP_BOTTOM,
        radiusDp = MarsGradients.CAPSULE_RADIUS_DP,
        strokeColor = 0x55384664.toInt(),
        strokeWidthDp = 1,
        glowColor = MarsGradients.COMPOSER_GLOW,
        paddingDp = 12,
    )

    /** Composer capsule: floating glass pill with a thin frame and a soft glow color. */
    fun composerCapsule(context: Context): GradientDrawable = gradientCard(context, COMPOSER_GLASS)

    /**
     * Soft ambient glow behind a floating surface (e.g. composer): a translucent
     * tinted capsule drawn with an inset, meant as layer 0 of a LayerDrawable.
     */
    fun glowBackdrop(context: Context, glowColor: Int, radiusDp: Int = 999): GradientDrawable {
        val key = densityKey(context, KIND_GLOW_BACKDROP).copy(a = glowColor, b = radiusDp)
        return cachedGradient(key) {
            GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(context, radiusDp).toFloat()
                setColor(glowColor)
            }
        }
    }

    /**
     * Status dot with an ambient glow ring: solid core + translucent halo of the
     * same hue (vector shapes only — no glyphs). Size the host view 12–14 dp;
     * the core occupies the inner ~55%.
     *
     * Индикаторы живого состояния («выполняется», «онлайн») мягко пульсируют
     * альфой ореола — паритет с WebUI `mars-neon-pulse`. Период и амплитуда
     * берутся из [MarsPulsePolicy], анимация — из [StatusDotPulse]. Сигнатура и
     * габариты вьюхи не меняются; ядро всегда непрозрачно, геометрия и текст не
     * затрагиваются. При выключенных анимациях/экономии батареи/`reduce motion`
     * точка возвращается к прежнему статичному виду.
     */
    fun glowingStatusDot(context: Context, color: Int): View {
        // Овалы — из кэша шаблонов (копии независимы). LayerDrawable сознательно
        // НЕ кэшируется: он ставится background конкретной View, а bounds и
        // callback у Drawable принадлежат одной View — общий экземпляр дал бы
        // пересекающиеся bounds между точками. Сборка LayerDrawable из двух
        // готовых копий дешёвая (массив + insets).
        val role = MarsPulsePolicy.roleForColor(color)
        // У пульсирующей точки ореол — непрозрачный тон, а альфу несёт сам
        // Drawable (публичный `setAlpha`); у остальных — прежний полупрозрачный
        // glowRing, то есть вид непульсирующих точек не меняется.
        // mutate() поверх копии из cachedGradient: копия уже независима, но явный
        // mutate — страховка от общего ConstantState, иначе альфа одного индикатора
        // утекла бы на все точки списка (включая статичные).
        val glow = if (role != null) {
            ovalDrawable(context, color).mutate()
        } else {
            ovalDrawable(context, MarsGradients.glowRing(color))
        }
        val core = ovalDrawable(context, color)
        val inset = dp(context, 3)
        val layers = LayerDrawable(arrayOf(glow, core))
        layers.setLayerInset(1, inset, inset, inset, inset)
        val dot = View(context).apply { background = layers }
        // Пульсируют только живые состояния; остальные тона остаются статичными.
        if (role != null) StatusDotPulse.attach(context, dot, layers, role)
        return dot
    }

    /**
     * Status badge pill drawable for [MarsGradients.Status]: translucent tinted
     * background, hairline stroke of the same hue. Pair with [applyStatusBadge].
     */
    fun statusBadge(context: Context, status: MarsGradients.Status): GradientDrawable {
        val key = densityKey(context, KIND_STATUS_BADGE).copy(a = status.ordinal)
        return cachedGradient(key) {
            GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(context, 999).toFloat()
                setColor(status.badge.bg)
                setStroke(dp(context, 1), status.badge.stroke)
            }
        }
    }

    /**
     * Styles [view] as a status badge: ASCII label, contrasting opaque text,
     * translucent pill background and a comfortable tap-safe padding.
     */
    fun applyStatusBadge(view: TextView, status: MarsGradients.Status) {
        view.text = status.badge.label
        view.setTextColor(status.badge.text)
        view.background = statusBadge(view.context, status)
        val hPad = dp(view.context, 8)
        val vPad = dp(view.context, 3)
        view.setPadding(hPad, vPad, hPad, vPad)
        view.gravity = Gravity.CENTER
    }
}
