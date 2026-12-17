package ru.mars.mobile

import ru.mars.ui.MarsGradients
import ru.mars.ui.MarsPulsePolicy
import android.animation.ValueAnimator
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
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

/**
 * Фирменная заставка запуска: фон Марса на полной яркости, планета в неоновом
 * ореоле и слово «МАРС».
 *
 * Зачем отдельная Activity, а не `windowBackground` у `MainActivity`: при
 * сохранённом credential `MainActivity` не рисует ни одного кадра — сразу
 * `openChat()` + `finish()`, поэтому бренд-экран физически негде показать. Здесь
 * экран существует как самостоятельный шаг: он гарантированно попадает в кадр,
 * уважает нижнюю границу показа ([SplashPolicy.MIN_VISIBLE_MS]) и сам решает,
 * куда идти дальше.
 *
 * Тайминги, кривая и порог пульсации не дублируются в этом файле: решения
 * приходят из [SplashPolicy], режим анимации — из [MarsPulsePolicy] через
 * [StatusDotPulse.resolveMode]. Здесь только Android-обвязка: чтение системных
 * флагов, аниматор и жизненный цикл.
 *
 * Жизненный цикл аниматора: старт в [onStart], cancel в [onStop] и [onDestroy].
 * Заставка короткая, но пользователь может уйти домой в момент пульсации —
 * аниматор на отсоединённом окне продолжал бы тикать вхолостую (батарея, лишние
 * кадры), поэтому он живёт ровно столько, сколько экран видим.
 */
class SplashActivity : ComponentActivity() {

    private lateinit var store: AndroidKeyStoreCredentialStore
    private val handler = Handler(Looper.getMainLooper())

    /** Слой-ореол: альфой этого drawable и управляет пульсация. */
    private var haloDrawable: GradientDrawable? = null
    private var pulseAnimator: ValueAnimator? = null

    /**
     * Колонка «планета + слово»: гаснет при уходе. Ссылка нужна, чтобы гасить
     * контент, а не всё окно — фон обязан остаться до появления экрана цели.
     */
    private var contentColumn: View? = null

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
        readCredential()
    }

    override fun onStart() {
        super.onStart()
        startPulse()
    }

    override fun onStop() {
        stopPulse()
        super.onStop()
    }

    override fun onDestroy() {
        stopPulse()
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
     * ореолом). Раньше фоном окна был растровый снимок планеты
     * (`splash_window_bg` → `mars_bg`), и под живой сценой лежал второй,
     * неподвижный Марс: до первого GL-кадра пользователь видел растровый диск,
     * после — 3D-сцену с ДРУГОЙ планетой на том же месте. Теперь окно заставки
     * — чистый обсидиан ([MarsTheme.BG]), и единственная планета на экране та,
     * что рисует шейдер.
     *
     * Слово ставится НИЖЕ центра, а не по центру: в сцене диск планеты стоит
     * выше середины ([MarsSpaceShaderPolicy.PLANET_CENTER_Y] = 0.24 от короткой
     * стороны вверх), низ экрана — чистый обсидиан. Центрированный текст лёг бы
     * на освещённый лимб, где контраст белого падает; в нижней трети он
     * остаётся высоким.
     */
    private fun buildContent(): View {
        // Фон НЕ дублируется на корне: окно уже залито обсидианом из темы
        // (SplashTheme -> @color/mars_background), а живую сцену под контентом
        // поднимает wrap(). Второй слой фона стоил бы декодирования и мегабайт
        // на старте, не добавляя ни одного видимого пикселя.
        val root = FrameLayout(this)

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }

        // Ореол остаётся: он даёт «дыхание» бренда и пульсирует по существующей
        // политике. Размер — от ширины экрана, а не константой: на 20:9 и на
        // 18:9 свечение должно занимать одинаковую долю кадра.
        val haloSize = (resources.displayMetrics.widthPixels * HALO_WIDTH_FRAC).toInt()
        haloDrawable = haloDrawable(haloSize).also { halo ->
            column.addView(
                View(this).apply { background = halo },
                LinearLayout.LayoutParams(haloSize, haloSize)
            )
        }

        // @string/app_name в нижнем регистре («Марс») — на заставке нужен
        // капс-логотип, поэтому регистр поднимаем здесь, а не заводим вторую
        // строку-дубль с тем же смыслом.
        column.addView(TextView(this).apply {
            text = getString(R.string.app_name).uppercase()
            textSize = MarsTheme.TEXT_DISPLAY_SP
            setTextColor(MarsTheme.TEXT_STRONG)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            letterSpacing = 0.34f
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(WORD_TOP_MARGIN_DP) })

        // Нижняя треть: подпись живёт под планетой, на чистом обсидиане.
        root.addView(column, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM
        ).apply { bottomMargin = dp(WORD_BOTTOM_MARGIN_DP) })
        contentColumn = column
        return MarsSpaceBackgroundView.wrap(this, root)
    }

    /**
     * Ореол: радиальный градиент от акцентного красного к полной прозрачности.
     *
     * Цвет берётся из палитры ([MarsTheme.ACCENT]), а не литералом, и в самом
     * градиенте он НЕПРОЗРАЧНЫЙ: непрозрачность задаёт альфа drawable, которой
     * управляет пульсация. Если зашить полупрозрачность в цвета, аниматор
     * умножал бы её на свою — ореол стал бы тусклым и перестал читаться.
     */
    private fun haloDrawable(sizePx: Int): GradientDrawable {
        val radius = sizePx / 2
        return GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            gradientType = GradientDrawable.RADIAL_GRADIENT
            colors = intArrayOf(
                MarsTheme.ACCENT,
                MarsGradients.withAlpha(MarsTheme.ACCENT, 0)
            )
            gradientRadius = radius.toFloat()
            setGradientCenter(0.5f, 0.5f)
        }
    }

    // --- Пульсация --------------------------------------------------------------------

    /**
     * Запуск пульсации ореола по существующей политике.
     *
     * Аниматор линейный, потому что кривую (косинус) считает
     * [MarsPulsePolicy.alphaByteAt]; easing в аниматоре применился бы дважды и
     * превратил дыхание в рывок. Повторный вызов безопасен: на одном экране
     * живёт не больше одного цикла.
     */
    private fun startPulse() {
        val halo = haloDrawable ?: return
        if (pulseAnimator != null) return

        // Тёмная фаза выставляется всегда: в статичном режиме ореол должен
        // остаться в том же оттенке, что и в начале пульсации.
        halo.alpha = MarsPulsePolicy.alphaByteAt(0f, MarsPulsePolicy.ONLINE_MAX_ALPHA)

        val mode = StatusDotPulse.resolveMode(this)
        if (!SplashPolicy.shouldPulse(mode)) return
        val periodMs = SplashPolicy.pulsePeriodMs(reducedMotion)
        if (periodMs <= 0) return

        pulseAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = periodMs.toLong()
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener { animation ->
                halo.alpha = MarsPulsePolicy.alphaByteAt(
                    animation.animatedFraction,
                    MarsPulsePolicy.ONLINE_MAX_ALPHA
                )
            }
            start()
        }
    }

    /** Гашение аниматора; null означает «цикла нет» — повторный вызов no-op. */
    private fun stopPulse() {
        pulseAnimator?.cancel()
        pulseAnimator = null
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
     * Уход: гасим СОДЕРЖИМОЕ (планету и слово), а не всё окно, и только потом
     * открываем целевой экран.
     *
     * Раньше здесь анимировалась альфа `window.decorView` до нуля. Это давало
     * ровно тот чёрный провал, ради которого заставку и переделывали: пока
     * аниматор шёл к 0, за заставкой уже ничего не было — окно становилось
     * прозрачным и просвечивал пустой Surface (на HyperOS он чёрный), а
     * следующий экран появлялся только после finish(). Пользователь видел
     * «Марс -> чёрный экран -> чат».
     *
     * Теперь брендовый фон окна остаётся непрозрачным до самого конца, гаснет
     * только контент, а целевая Activity приходит перекрёстным фейдом
     * ([navigate]): её собственный windowBackground — тот же @drawable/mars_bg,
     * поэтому стык двух окон невидим.
     */
    private fun leave() {
        if (leaving) return
        leaving = true
        routeTick?.let(handler::removeCallbacks)
        routeTick = null

        val fadeMs = SplashPolicy.fadeOutMs(reducedMotion)
        if (fadeMs <= 0) {
            navigate()
            return
        }
        // Гасим column, а не decorView: фон рисует окно (SplashTheme), и оно
        // обязано остаться на экране, пока не появится окно цели.
        (contentColumn ?: window.decorView).animate()
            .alpha(0f)
            .setDuration(fadeMs.toLong())
            .setInterpolator(DecelerateInterpolator())
            .withEndAction { navigate() }
            .start()
        // Страховка: если окно ушло в фон и аниматор не доиграл, маршрут всё
        // равно выполняется. navigate() идемпотентен.
        handler.postDelayed({ navigate() }, fadeMs.toLong() + FADE_GUARD_MS)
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
        /**
         * Диаметр ореола как доля ширины экрана: 0.62 на 1080px даёт ~670px —
         * мягкое свечение, которое читается за словом «МАРС», но не спорит с
         * диском планеты из кадра.
         */
        const val HALO_WIDTH_FRAC = 0.62f

        /** Отступ слова «МАРС» от ореола. */
        const val WORD_TOP_MARGIN_DP = 18

        /**
         * Отступ слова от низа экрана: подпись живёт в чистой обсидиановой
         * трети ПОД планетой (низ диска в кадре ~67% высоты). Это и
         * композиция, и читаемость: на лимбе белый текст даёт 3.5:1, здесь —
         * больше 12:1.
         */
        const val WORD_BOTTOM_MARGIN_DP = 96

        /** Один кадр при 60 Гц — запас для переспроса политики. */
        const val FRAME_SLACK_MS = 16L

        /** Запас на случай, если анимация гашения не доиграла. */
        const val FADE_GUARD_MS = 400L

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
