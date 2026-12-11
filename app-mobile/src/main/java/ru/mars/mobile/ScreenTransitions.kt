package ru.mars.mobile

import android.app.Activity
import android.content.Intent
import ru.mars.ui.ReducedMotion

/**
 * Единый ритм перехода между Activity на телефоне: 260 мс кроссфейда
 * (`R.anim.mars_fade_in`/`mars_fade_out`), без translate/scale.
 *
 * Почему это влияет на «подтормаживание при переходах», а не только на красоту.
 * До этой правки `overridePendingTransition` стоял РОВНО в одном месте
 * ([SplashActivity]): заставка уходила кроссфейдом, а все остальные переходы шли
 * системной анимацией окна. Системная анимация Android 12+ втаскивает новое окно
 * сдвигом/масштабом ещё до того, как экран успел разложить контент: первый кадр
 * нового окна — это его `windowBackground` (брендовый кадр), и только через
 * несколько кадров поверх него появляется настоящая вёрстка. Глаз читает такую
 * последовательность как «экран дёрнулся и подвис», даже если main thread не
 * блокировался ни на миллисекунду.
 *
 * Кроссфейд честнее по той же причине, по которой он выбран на ТВ: оба экрана
 * рисуют ОДИН фон ([ru.mars.ui.MarsSpaceBackgroundView] поверх того же
 * `windowBackground`), поэтому затухание старого окна под проявление нового
 * читается как непрерывный кадр, а не как провал в чёрное или сдвиг камеры.
 *
 * Длительность не изобретается здесь: [DURATION_MS] равен
 * [SplashPolicy.FADE_OUT_MS] и совпадает с `android:duration` в
 * `res/anim/mars_fade_*.xml`. Новых анимаций нет — используются существующие.
 */
object ScreenTransitions {

    /**
     * Длительность перехода, мс. Источник — политика заставки: если поменять
     * фейд в одном месте, расхождение «заставка 260, разделы 200» станет
     * видно глазом, поэтому значение берётся из [SplashPolicy.FADE_OUT_MS],
     * а XML-анимации обязаны держать ту же цифру (это проверяет
     * [ScreenTransitionsContractTest]).
     */
    const val DURATION_MS: Int = SplashPolicy.FADE_OUT_MS

    /**
     * Открыть экран с общим ритмом.
     *
     * `overridePendingTransition` действует на ПЕРЕХОД, который запускает этот
     * вызов, поэтому его достаточно поставить в точках старта (нижний бар, хаб,
     * вход) — переписывать сами Activity-экраны не нужно.
     */
    fun start(activity: Activity, intent: Intent) {
        activity.startActivity(intent)
        applyFade(activity)
    }

    /**
     * Закрыть экран с тем же ритмом.
     *
     * Отдельный вход нужен экранам, которые вызывают `finish()` сами (вход,
     * заставка): системная анимация закрытия отличается от открытия, и экран
     * без этого вызова «щёлкает» на фоне остальных.
     */
    fun finish(activity: Activity) {
        activity.finish()
        applyFade(activity)
    }

    /**
     * Поставить кроссфейд на ближайший переход.
     *
     * Reduce motion («удалить анимации» в системе) подавляет переход целиком:
     * это общая трактовка [ReducedMotion], а не собственная копия условия —
     * иначе один экран уважал бы настройку, а другой нет.
     */
    @Suppress("DEPRECATION") // overrideActivityTransition требует API 34, minSdk 28
    fun applyFade(activity: Activity) {
        if (isReducedMotion(activity)) return
        activity.overridePendingTransition(R.anim.mars_fade_in, R.anim.mars_fade_out)
    }

    /**
     * Системная настройка «уменьшить движение».
     *
     * Читается на нажатие (не в кадре), поэтому обращение к `Settings.Global`
     * здесь ничего не стоит; сбой чтения трактуется как «анимации включены» —
     * ровно так же, как это делает [ru.mars.tv.TvTransitions] на ТВ.
     */
    fun isReducedMotion(activity: Activity): Boolean {
        val scale = try {
            android.provider.Settings.Global.getFloat(
                activity.contentResolver,
                android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            )
        } catch (e: Exception) {
            1f
        }
        return ReducedMotion.isReducedMotion(scale)
    }
}
