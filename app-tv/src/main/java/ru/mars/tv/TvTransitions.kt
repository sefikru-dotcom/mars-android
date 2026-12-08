package ru.mars.tv

import android.app.Activity
import android.content.Intent

/**
 * Переходы между экранами ТВ — один ритм на весь клиент.
 *
 * До этой волны переходов не было ВООБЩЕ: экран менялся мгновенным щелчком, и на
 * 1080p это читалось как перезагрузка страницы, а не как перемещение внутри одного
 * приложения. Владелец отдельно просил «чтобы не уступало по технологичности».
 *
 * Что сделано и почему именно так:
 *
 * - **Кроссфейд, без сдвига.** Телевизор смотрят с дивана; любой слайд/push на
 *   большой панели читается как рывок камеры. Проявление объясняет смену контекста,
 *   не двигая мир.
 * - **Один ритм на вход и выход** ([DURATION_MS]) и он внутри стойки движения
 *   ([TvMotionTokens.fastMs] <= D <= [TvMotionTokens.slowMs]). Разные длительности
 *   входа и выхода при быстром проходе по разделам дают наложение двух ритмов.
 * - **Reduce motion выключает переход полностью.** Проверка не дублируется: она
 *   приходит из общего `ru.mars.ui.ReducedMotion` через [TvMotionPolicy], поэтому
 *   поведение совпадает с подъёмом фокуса и кроссфейдом стекла на телефоне.
 *
 * Почему глобально, а не в каждом экране: переход — свойство клиента, а не экрана.
 * Забудь один экран вызвать `overridePendingTransition`, и он будет щёлкать на фоне
 * плавных соседей; заметно это только при переходе именно в него.
 *
 * API: `TvTransitions.start(context, intent)` вместо `startActivity(intent)` и
 * `TvTransitions.finish(activity)` вместо `finish()` для кнопки «Назад».
 */
object TvTransitions {

    /** Длительность перехода: 200 мс — [TvMotionTokens.baseMs]. */
    const val DURATION_MS = 200

    /** Анимация входа экрана (res/anim). */
    val ANIM_IN = R.anim.tv_activity_in

    /** Анимация выхода экрана (res/anim). */
    val ANIM_OUT = R.anim.tv_activity_out

    /**
     * Запустить экран с переходом.
     *
     * @param reducedMotion читать из системной настройки на экране-источнике
     *   (`TvMotionPolicy.isReducedMotion(...)`); при `true` переход не ставится.
     */
    fun start(activity: Activity, intent: Intent, reducedMotion: Boolean) {
        activity.startActivity(intent)
        if (reducedMotion) return
        activity.overridePendingTransition(ANIM_IN, ANIM_OUT)
    }

    /**
     * Закрыть экран с переходом (кнопка «Назад», `onBackPressed`).
     *
     * Версия без аргументов оставлена намеренно: её зовёт системный обработчик,
     * где системную настройку заново не читают — экран уже прочитал её при старте.
     */
    fun finish(activity: Activity, reducedMotion: Boolean) {
        activity.finish()
        if (reducedMotion) return
        activity.overridePendingTransition(ANIM_IN, ANIM_OUT)
    }

    /**
     * Закрыть экран, прочитав системную настройку здесь же.
     *
     * Перегрузка существует для экранов, которые не держат флаг «уменьшить движение»
     * полем: кнопка «Назад» должна вести себя одинаково на всех экранах, и заставлять
     * каждую Activity ради одного вызова читать настройку самому — источник расхождений
     * (один экран забыл, другой прочитал в другое время).
     *
     * Чтение одно на вызов: `finish` случается по нажатию, не в кадре, поэтому
     * обращение к `Settings.Global` здесь не стоит ничего.
     */
    fun finish(activity: Activity) {
        finish(activity, isReducedMotion(activity))
    }

    /** Системная настройка «уменьшить движение» через общий `ru.mars.ui.ReducedMotion`. */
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
        return ru.mars.ui.ReducedMotion.isReducedMotion(scale)
    }
}
