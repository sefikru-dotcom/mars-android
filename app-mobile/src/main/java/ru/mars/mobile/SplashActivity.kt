package ru.mars.mobile

import ru.mars.ui.MarsGradients
import ru.mars.ui.MarsPulsePolicy
import android.animation.ValueAnimator
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.mars.network.credential.AndroidKeyStoreCredentialStore
import ru.mars.network.repository.PushTapRouting
import kotlin.math.roundToInt

/**
 * Фирменная заставка запуска: живая 3D-сцена Марса, «дышащее» атмосферное гало
 * вокруг диска планеты и слово «МАРС» в нижней трети.
 *
 * Зачем отдельная Activity, а не `windowBackground` у `MainActivity`: при
 * сохранённом credential `MainActivity` не рисует ни одного кадра — сразу
 * `openChat()` + `finish()`, поэтому бренд-экран физически негде показать. Здесь
 * экран существует как самостоятельный шаг: он гарантированно попадает в кадр,
 * уважает нижнюю границу показа ([SplashPolicy.MIN_VISIBLE_MS]) и сам решает,
 * куда идти дальше.
 *
 * Композиция (все числа и геометрия — в [SplashIntroPolicy]):
 *  - сцена поднимается не рывком: [MarsSpaceBackgroundView.playSceneReveal]
 *    кладёт поверх GL-слоя вуаль цвета обсидиана, первый кадр шейдера её гасит
 *    и сцена слегка наезжает 0.96 → 1.0 вокруг диска планеты;
 *  - гало центрировано на диске планеты шейдера (не в колонке с текстом, как
 *    раньше — тогда оно пульсировало в пустоте, не касаясь планеты) и пульсирует
 *    с фазы пика: за 0.6–0.86 с жизни заставки виден яркий «выдох», а не
 *    тусклая четверть трёхсекундного цикла;
 *  - слово проявляется с лёгким подъёмом; его центровка компенсирует хвостовой
 *    трекинг `letterSpacing`, иначе «МАРС» визуально съезжает влево;
 *  - если ожидание credential затянулось, под словом появляется тонкая полоса
 *    заполнения — признак, что экран живой;
 *  - уход — один кроссфейд 260 мс ([ScreenTransitions.applyFade]): отдельного
 *    гашения содержимого больше нет, иначе получалось «погасло → подождали →
 *    проявилось».
 *
 * Тайминги, кривая и порог пульсации не дублируются в этом файле: решения
 * приходят из [SplashPolicy], [SplashIntroPolicy] и [MarsPulsePolicy] через
 * [StatusDotPulse.resolveMode]. Здесь только Android-обвязка: чтение системных
 * флагов, аниматоры и жизненный цикл.
 *
 * Жизненный цикл аниматоров: старт в [onStart], cancel в [onStop] и [onDestroy].
 * Заставка короткая, но пользователь может уйти домой в момент пульсации —
 * аниматор на отсоединённом окне продолжал бы тикать вхолостую (батарея, лишние
 * кадры), поэтому он живёт ровно столько, сколько экран видим.
 */
class SplashActivity : ComponentActivity() {

    private lateinit var store: AndroidKeyStoreCredentialStore
    private val handler = Handler(Looper.getMainLooper())

    /** Гало: его альфой управляет пульсация. */
    private var haloView: View? = null
    private var pulseAnimator: ValueAnimator? = null

    /** Слово «МАРС»: проявляется с подъёмом. */
    private var wordView: TextView? = null

    /** Полоса ожидания: дорожка и заполнение. */
    private var progressBox: FrameLayout? = null
    private var progressFill: View? = null
    private var progressAnimator: ValueAnimator? = null
    private var progressShown = false

    private var credentialJob: Job? = null
    private var routeTick: Runnable? = null

    private var startedAtMs: Long = 0L
    private var targetReady = false
    private var hasCredential = false
    private var reducedMotion = false
    private var leaving = false
    private var navigated = false

    /**
     * Диалог, о котором сообщил тап по push-уведомлению; null — обычный запуск.
     *
     * FCM-сообщение с блоком `notification` в фоне показывает системный трей, и
     * тап по нему запускает LAUNCHER-активность (эту) со ВСЕМИ ключами `data` в
     * `intent.extras`: `session_id`, `url = "session/<sid>"`,
     * `tag = "hermes-<sid>"`. Адресат считается один раз в [onCreate] через
     * [PushTapRouting.extractSessionId] и дальше используется и для мгновенного
     * маршрута, и для переноса в целевой Intent.
     */
    private var pushSessionId: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Тема приходит из манифеста (SplashTheme). Бары перекрашиваем в фон
        // заставки: на API 28–30 тема не задаёт цвет окон, и над картинкой
        // осталась бы полоса дефолтного цвета, ломающая «бесшовный» бренд-экран.
        window.statusBarColor = MarsTheme.BG
        window.navigationBarColor = MarsTheme.BG

        reducedMotion = MotionPolicy.isReducedMotion(animatorDurationScale())
        store = AndroidKeyStoreCredentialStore(this)
        pushSessionId = pushSessionIdFrom(intent)
        setContentView(buildContent())

        startedAtMs = SystemClock.elapsedRealtime()
        // Дедлайн на случай, если чтение credential не вернётся вовсе (зависший
        // keystore): политика умеет сказать Go по MAX_VISIBLE_MS, но её нужно
        // переспросить — без этого тика заставка осталась бы на экране навсегда.
        handler.postDelayed({ scheduleRoute() }, SplashPolicy.MAX_VISIBLE_MS + FRAME_SLACK_MS)
        // Полоса ожидания показывается по своему сроку, а не по тикам политики:
        // между MIN и MAX тик один, и без этого таймера полоса появилась бы
        // только на 600-й мс.
        handler.postDelayed({
            updateProgress(SystemClock.elapsedRealtime() - startedAtMs)
        }, SplashIntroPolicy.PROGRESS_DELAY_MS.toLong())
        readCredential()
    }

    override fun onStart() {
        super.onStart()
        startPulse()
        playWordIntro()
    }

    override fun onStop() {
        stopPulse()
        stopProgressFill()
        progressShown = false
        // Слово доводим до конечного состояния: прерванная на середине анимация
        // оставила бы его полупрозрачным насовсем (повторный запуск смотрит на alpha).
        wordView?.animate()?.cancel()
        wordView?.alpha = 1f
        wordView?.translationY = 0f
        super.onStop()
    }

    override fun onDestroy() {
        stopPulse()
        stopProgressFill()
        routeTick?.let(handler::removeCallbacks)
        routeTick = null
        credentialJob?.cancel()
        super.onDestroy()
    }

    // --- Разметка ---------------------------------------------------------------------

    /**
     * Экран собирается кодом, как и остальной UI модуля.
     *
     * Планета НЕ рисуется отдельным ImageView и не приходит растром из темы:
     * её рисует живой GPU-шейдер [MarsSpaceBackgroundView.wrap] — та же сцена,
     * что на главной и в чате (звёзды, туманность, кометы, Марс с атмосферным
     * ореолом). Окно заставки — чистый обсидиан ([MarsTheme.BG]), и единственная
     * планета на экране та, что рисует шейдер.
     *
     * Гало — отдельный слой в корне, а не в колонке с текстом: его центр
     * считается от фактического размера экрана и констант шейдера
     * ([SplashIntroPolicy.haloCenterX]/[haloCenterY]) в [layoutHalo], то есть
     * совпадает с диском планеты в любой ориентации.
     *
     * Слово — в нижней трети (низ диска ~67 % высоты, там чистый обсидиан):
     * на лимбе белый текст давал бы 3.5:1, здесь — больше 12:1. Левый padding
     * равен хвосту трекинга ([SplashIntroPolicy.trackingCompensationPx]) — без
     * него слово визуально съезжает влево от центра.
     */
    private fun buildContent(): View {
        // Фон НЕ дублируется на корне: окно уже залито обсидианом из темы
        // (SplashTheme -> @color/mars_background), а живую сцену под контентом
        // поднимает wrap(). Второй слой фона стоил бы декодирования и мегабайт
        // на старте, не добавляя ни одного видимого пикселя.
        val root = FrameLayout(this)

        val halo = View(this).apply {
            background = HaloDrawable()
            alpha = staticHaloAlpha()
        }
        root.addView(halo, FrameLayout.LayoutParams(0, 0, Gravity.TOP or Gravity.START))
        haloView = halo
        root.addOnLayoutChangeListener { _, l, t, r, b, _, _, _, _ ->
            layoutHalo(halo, (r - l).toFloat(), (b - t).toFloat())
        }

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }

        val textSizeSp = MarsTheme.TEXT_DISPLAY_SP
        val spacing = WORD_LETTER_SPACING
        // Размер в px через TypedValue: учитывает и плотность, и fontScale, и не
        // тянет deprecated scaledDensity (API 34).
        val textPx = android.util.TypedValue.applyDimension(
            android.util.TypedValue.COMPLEX_UNIT_SP, textSizeSp, resources.displayMetrics
        )
        val trackComp = SplashIntroPolicy.trackingCompensationPx(
            textSizeSp, spacing, textPx / textSizeSp
        ).roundToInt()
        // @string/app_name в нижнем регистре («Марс») — на заставке нужен
        // капс-логотип, поэтому регистр поднимаем здесь, а не заводим вторую
        // строку-дубль с тем же смыслом.
        val word = TextView(this).apply {
            text = getString(R.string.app_name).uppercase()
            textSize = textSizeSp
            setTextColor(MarsTheme.TEXT_STRONG)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            letterSpacing = spacing
            gravity = Gravity.CENTER
            setPadding(trackComp, 0, 0, 0)
            alpha = if (reducedMotion) 1f else 0f
            translationY = if (reducedMotion) 0f else dp(SplashIntroPolicy.WORD_RISE_DP).toFloat()
        }
        wordView = word
        column.addView(word)

        // Полоса ожидания: место в колонке зарезервировано всегда (иначе слово
        // прыгало бы при появлении), видимость — только альфой.
        val trackHeight = dp(SplashIntroPolicy.PROGRESS_THICKNESS_DP)
        val trackWidth = dp(SplashIntroPolicy.PROGRESS_WIDTH_DP)
        val box = FrameLayout(this).apply {
            alpha = 0f
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = trackHeight / 2f
                setColor(MarsTheme.BORDER_SUBTLE)
            }
        }
        val fill = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = trackHeight / 2f
                setColor(MarsTheme.ACCENT)
            }
        }
        box.addView(fill, FrameLayout.LayoutParams(0, trackHeight))
        progressBox = box
        progressFill = fill
        column.addView(box, LinearLayout.LayoutParams(trackWidth, trackHeight).apply {
            topMargin = dp(WORD_PROGRESS_GAP_DP)
        })

        // Нижняя треть: подпись живёт под планетой, на чистом обсидиане.
        root.addView(column, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM
        ).apply { bottomMargin = dp(WORD_BOTTOM_MARGIN_DP) })

        // Сцена всплывает сама: wrap() вызывает playSceneReveal() — вуаль над
        // GL-слоем гаснет по первому кадру шейдера.
        return MarsSpaceBackgroundView.wrap(this, root)
    }

    /** Поставить гало ровно на центр диска планеты для фактического размера экрана. */
    private fun layoutHalo(halo: View, width: Float, height: Float) {
        if (width <= 0f || height <= 0f) return
        val minDim = minOf(width, height)
        val diameter = SplashIntroPolicy.haloDiameterPx(minDim).roundToInt()
        if (diameter <= 0) return
        val lp = halo.layoutParams as? FrameLayout.LayoutParams ?: return
        if (lp.width == diameter && lp.height == diameter) return
        lp.width = diameter
        lp.height = diameter
        lp.leftMargin = (SplashIntroPolicy.haloCenterX(width, height) - diameter / 2f).roundToInt()
        lp.topMargin = (SplashIntroPolicy.haloCenterY(width, height) - diameter / 2f).roundToInt()
        halo.layoutParams = lp
    }

    /**
     * Атмосферное гало — та же радиальная спека, которой рисует Canvas-фоллбэк
     * (`CanvasBackdrop.drawMars`): прозрачный центр до 0.66 радиуса, затем
     * внешний ореол, внутренний и снова прозрачность на 1.0. Цвета — токены
     * [MarsGradients], не литералы; итоговую непрозрачность задаёт `View.alpha`
     * (её ведёт пульсация).
     */
    private class HaloDrawable : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        override fun onBoundsChange(bounds: Rect) {
            val radius = minOf(bounds.width(), bounds.height()) / 2f
            if (radius <= 0f) return
            paint.shader = RadialGradient(
                bounds.exactCenterX(), bounds.exactCenterY(), radius,
                intArrayOf(
                    Color.TRANSPARENT,
                    MarsGradients.ATMOSPHERE_HALO_OUTER,
                    MarsGradients.ATMOSPHERE_HALO_INNER,
                    Color.TRANSPARENT,
                ),
                floatArrayOf(0f, 0.66f, 0.80f, 1f),
                Shader.TileMode.CLAMP,
            )
        }

        override fun draw(canvas: Canvas) {
            val radius = minOf(bounds.width(), bounds.height()) / 2f
            if (radius <= 0f) return
            canvas.drawCircle(bounds.exactCenterX(), bounds.exactCenterY(), radius, paint)
        }

        override fun setAlpha(alpha: Int) {
            paint.alpha = alpha
            invalidateSelf()
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            paint.colorFilter = colorFilter
            invalidateSelf()
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    // --- Пульсация --------------------------------------------------------------------

    /**
     * Пиковая (и стартовая) альфа гало: фаза пульса на 0 мс — пик
     * ([SplashIntroPolicy.haloPulsePhase]), потолок — онлайн-точка клиента.
     */
    private fun staticHaloAlpha(): Float =
        MarsPulsePolicy.alphaByteAt(
            SplashIntroPolicy.haloPulsePhase(0L), MarsPulsePolicy.ONLINE_MAX_ALPHA
        ) / 255f

    /**
     * Запуск пульсации гало по существующей политике.
     *
     * Аниматор линейный, потому что кривую (косинус) считает
     * [MarsPulsePolicy.alphaByteAt]; easing в аниматоре применился бы дважды и
     * превратил дыхание в рывок. Фаза идёт от пика вниз: период равен
     * [SplashPolicy.PULSE_PERIOD_MS], поэтому `animatedFraction × период` — то же
     * время, что отсчёт от старта экрана. Повторный вызов безопасен: на одном
     * экране живёт не больше одного цикла.
     */
    private fun startPulse() {
        val halo = haloView ?: return
        if (pulseAnimator != null) return

        // Статичная фаза выставляется всегда: в режиме без анимации гало должно
        // остаться в том же ярком оттенке, что и в первом кадре пульсации.
        halo.alpha = staticHaloAlpha()

        val mode = StatusDotPulse.resolveMode(this)
        if (!SplashPolicy.shouldPulse(mode)) return
        val periodMs = SplashPolicy.pulsePeriodMs(reducedMotion)
        if (periodMs <= 0) return

        pulseAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = periodMs.toLong()
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener { animation ->
                val phase = SplashIntroPolicy.haloPulsePhase(
                    (animation.animatedFraction * periodMs).toLong()
                )
                halo.alpha = MarsPulsePolicy.alphaByteAt(
                    phase, MarsPulsePolicy.ONLINE_MAX_ALPHA
                ) / 255f
            }
            start()
        }
    }

    /** Гашение аниматора; null означает «цикла нет» — повторный вызов no-op. */
    private fun stopPulse() {
        pulseAnimator?.cancel()
        pulseAnimator = null
    }

    // --- Интро слова и полоса ожидания ------------------------------------------------

    /**
     * Проявление слова: альфа 0 → 1 и подъём на [SplashIntroPolicy.WORD_RISE_DP] dp
     * за [SplashIntroPolicy.WORD_FADE_IN_MS] мс с задержкой
     * [SplashIntroPolicy.WORD_START_DELAY_MS]. При reduce motion слово уже стоит
     * на месте — аниматора нет.
     */
    private fun playWordIntro() {
        val word = wordView ?: return
        if (reducedMotion || word.alpha == 1f) return
        word.animate()
            .alpha(1f)
            .translationY(0f)
            .setStartDelay(SplashIntroPolicy.wordStartDelayMs(reducedMotion).toLong())
            .setDuration(SplashIntroPolicy.wordFadeInMs(reducedMotion).toLong())
            .start()
    }

    /**
     * Полоса ожидания: показывается, только пока ждём credential и прошло
     * [SplashIntroPolicy.PROGRESS_DELAY_MS]; заполняется монотонно к
     * [SplashPolicy.MAX_VISIBLE_MS]. Появление — фейдом; место в колонке
     * зарезервировано (см. [buildContent]), поэтому слово не дёргается.
     */
    private fun updateProgress(elapsedMs: Long) {
        val box = progressBox ?: return
        val fill = progressFill ?: return
        val visible = SplashIntroPolicy.progressVisible(elapsedMs, targetReady, reducedMotion)
        if (!visible) {
            if (progressShown) {
                progressShown = false
                stopProgressFill()
                box.animate().cancel()
                box.animate().alpha(0f).setDuration(PROGRESS_FADE_MS).start()
            }
            return
        }
        if (progressShown) return
        progressShown = true
        box.animate().cancel()
        box.animate().alpha(1f).setDuration(PROGRESS_FADE_MS).start()
        val from = SplashIntroPolicy.progressFraction(elapsedMs, reducedMotion)
        val remaining = (SplashPolicy.MAX_VISIBLE_MS - elapsedMs).coerceAtLeast(1L)
        val trackWidth = dp(SplashIntroPolicy.PROGRESS_WIDTH_DP)
        stopProgressFill()
        progressAnimator = ValueAnimator.ofFloat(from, 1f).apply {
            duration = remaining
            interpolator = LinearInterpolator()
            addUpdateListener { animation ->
                val lp = fill.layoutParams as? FrameLayout.LayoutParams ?: return@addUpdateListener
                val w = (trackWidth * (animation.animatedValue as Float))
                    .roundToInt().coerceIn(0, trackWidth)
                if (lp.width != w) {
                    lp.width = w
                    fill.layoutParams = lp
                }
            }
            start()
        }
    }

    private fun stopProgressFill() {
        progressAnimator?.cancel()
        progressAnimator = null
    }

    // --- Маршрут ----------------------------------------------------------------------

    /**
     * Чтение credential в IO-диспетчере: `AndroidKeyStoreCredentialStore.read()`
     * — блокирующая операция (Binder + AES-GCM), и в UI-потоке она съела бы
     * первый кадр заставки, то есть ровно тот, ради которого экран и заведён.
     */
    private fun readCredential() {
        credentialJob = lifecycleScope.launch {
            hasCredential = withContext(Dispatchers.IO) { store.read() } != null
            targetReady = true
            scheduleRoute()
        }
    }

    /**
     * Переспрашивает [SplashPolicy.decisionFor] и либо назначает следующий тик,
     * либо уходит. Тик ставится на остаток из решения, а не на фиксированный
     * шаг: политика сама знает и нижнюю границу, и дедлайн ожидания.
     */
    private fun scheduleRoute() {
        if (leaving) return
        routeTick?.let(handler::removeCallbacks)
        routeTick = null
        // Тап по пушу конкретного диалога: адресат уже известен, credential
        // прочитан — ждать нижнюю границу показа (MIN_VISIBLE_MS) незачем.
        // Человек выбрал экран тапом по уведомлению, и заставка для него сейчас
        // только задержка: переходим сразу, без фейда.
        if (hasPushTarget() && hasCredential && targetReady) {
            leaveForPush()
            return
        }
        val elapsed = SystemClock.elapsedRealtime() - startedAtMs
        updateProgress(elapsed)
        when (val decision = SplashPolicy.decisionFor(elapsed, targetReady, reducedMotion)) {
            is SplashPolicy.Decision.Hold -> {
                val tick = Runnable { scheduleRoute() }
                routeTick = tick
                // Запас в один кадр: Hold(remaining) отсчитывается от «сейчас», а
                // кадр придёт позже; без запаса Go сработает на кадр позже срока.
                handler.postDelayed(tick, decision.remainingMs.toLong() + FRAME_SLACK_MS)
            }
            SplashPolicy.Decision.Go -> leave()
        }
    }

    /**
     * Немедленный уход по тапу на пуш: без фейда и без нижней границы показа.
     *
     * Отдельно от [leave], потому что там длительность гашения — решение
     * [SplashPolicy.fadeOutMs]; здесь маршрут уже принят тапом пользователя, и
     * любая анимация только откладывает нужный диалог.
     */
    private fun leaveForPush() {
        if (leaving) return
        leaving = true
        routeTick?.let(handler::removeCallbacks)
        routeTick = null
        navigate()
    }

    /**
     * Уход — один кроссфейд 260 мс, который ставит [navigate] через
     * [ScreenTransitions.applyFade]. Отдельного гашения содержимого больше нет:
     * раньше колонка гасла 260 мс и только потом начинался переход 260 мс, то
     * есть «погасло → подождали → проявилось». Сцена остаётся на месте до конца,
     * целевой экран проявляется поверх неё тем же ритмом, что и в остальном
     * клиенте ([ScreenTransitions.DURATION_MS]).
     */
    private fun leave() {
        if (leaving) return
        leaving = true
        routeTick?.let(handler::removeCallbacks)
        routeTick = null
        navigate()
    }

    /**
     * Открывает целевой экран по [SplashRoute]; повторный вызов игнорируется.
     *
     * Ветка [SplashRoute.Destination.HOME] неоднородна: тап по пуш-уведомлению
     * ([hasPushTarget]) ведёт прямо в конкретный диалог ([ChatActivity] с
     * [ChatActivity.EXTRA_OPEN_SESSION_ID]), а обычный запуск приложения — на
     * главную ([HomeActivity]). Только так выполняется продуктовое правило:
     * приложение открывается на главной, а чат — по уведомлению.
     *
     * Перекрёстный фейд задаётся явно: без него система берёт дефолтную
     * анимацию перехода темы (на HyperOS — «всплытие» с затемнением), и стык
     * двух брендовых экранов читается как рывок.
     */
    @Suppress("DEPRECATION") // overrideActivityTransition требует API 34, minSdk 28
    private fun navigate() {
        if (navigated) return
        navigated = true
        val target = when (SplashRoute.destinationFor(hasCredential)) {
            // Тап по пуш-уведомлению ведёт сразу в конкретный диалог; обычный
            // запуск приложения открывает главную ([HomeActivity]) — хаб.
            // Список диалогов остаётся уровнем внутри раздела «Чат».
            SplashRoute.Destination.HOME ->
                if (hasPushTarget()) ChatActivity::class.java else HomeActivity::class.java
            SplashRoute.Destination.LOGIN -> MainActivity::class.java
        }
        startActivity(targetIntent(target))
        // Тот же helper, что у остальных экранов: он же гасит переход при reduce motion
        // (раньше системная настройка действовала только на гашение контента заставки, а
        // окно всё равно «всплывало» системной анимацией).
        ScreenTransitions.applyFade(this)
        finish()
    }

    /**
     * Есть ли адресат push-тапа: известная сессия из data-payload либо наше действие
     * «Ответить». Обе ветки означают, что человек уже выбрал диалог уведомлением, и
     * маршрут обязан идти в [ChatActivity], а не в список диалогов.
     */
    private fun hasPushTarget(): Boolean =
        pushSessionId != null || PushReplyPolicy.matchesAction(intent?.action)

    /**
     * Целевой Intent с перенесённым контекстом запуска.
     *
     * Пустой `Intent(this, target)` выбрасывал всё, с чем приложение запустили:
     * при тапе по системному FCM-уведомлению адресат диалога лежит в
     * `intent.extras` (`session_id`, `url`, `tag`) и в `intent.data` (deep-link),
     * и без переноса чат открывался бы как «Новый чат». Поэтому extras и data
     * копируются как есть, а распознанный адресат дополнительно кладётся в
     * [ChatActivity.EXTRA_OPEN_SESSION_ID] — по этому ключу
     * `restoreOpenSession` открывает нужный диалог.
     */
    private fun targetIntent(target: Class<*>): Intent {
        val outgoing = Intent(this, target)
        intent?.extras?.let { outgoing.putExtras(it) }
        intent?.data?.let { outgoing.data = it }
        pushSessionId?.let { outgoing.putExtra(ChatActivity.EXTRA_OPEN_SESSION_ID, it) }
        return outgoing
    }

    /**
     * Адресат push-тапа из интента запуска; null — обычный старт.
     *
     * Ключи читаются «сырыми»: системный трей переносит data-payload FCM в
     * extras без переименования, а `PushReplyPolicy.EXTRA_SESSION_ID` покрывает
     * случай, когда интент собран нашей же кнопкой «Ответить».
     */
    private fun pushSessionIdFrom(src: Intent?): String? = PushTapRouting.extractSessionId(
        explicitExtra = src?.getStringExtra(ChatActivity.EXTRA_OPEN_SESSION_ID),
        sessionId = src?.getStringExtra(KEY_SESSION_ID)
            ?: src?.getStringExtra(PushReplyPolicy.EXTRA_SESSION_ID),
        url = src?.getStringExtra(KEY_URL) ?: src?.dataString,
        tag = src?.getStringExtra(KEY_TAG),
    )

    /** Системный масштаб анимаций — тот же источник reduce motion, что у остального UI. */
    private fun animatorDurationScale(): Float = Settings.Global.getFloat(
        contentResolver,
        Settings.Global.ANIMATOR_DURATION_SCALE,
        1f
    )

    private fun dp(value: Int) = MarsTheme.dp(this, value)

    private companion object {
        /** Трекинг капс-слова «МАРС» на брендовом экране. */
        const val WORD_LETTER_SPACING = 0.34f

        /**
         * Отступ слова от низа экрана: подпись живёт в чистой обсидиановой
         * трети ПОД планетой (низ диска в кадре ~67% высоты). Это и
         * композиция, и читаемость: на лимбе белый текст даёт 3.5:1, здесь —
         * больше 12:1.
         */
        const val WORD_BOTTOM_MARGIN_DP = 96

        /** Промежуток между словом и полосой ожидания, dp. */
        const val WORD_PROGRESS_GAP_DP = 16

        /** Длительность фейда полосы ожидания, мс. */
        const val PROGRESS_FADE_MS = 120L

        /** Один кадр при 60 Гц — запас для переспроса политики. */
        const val FRAME_SLACK_MS = 16L

        /**
         * Ключи data-payload FCM как их переносит системный трей в extras
         * LAUNCHER-интента: сервер (`api/push_fcm.py`) шлёт `session_id`, `url`
         * (`session/<sid>`) и `tag` (`hermes-<sid>`) без переименования.
         */
        const val KEY_SESSION_ID = "session_id"
        const val KEY_URL = "url"
        const val KEY_TAG = "tag"
    }
}
