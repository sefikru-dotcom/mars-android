package ru.mars.mobile

import android.app.Activity
import android.app.Application
import android.os.Bundle
import java.util.concurrent.atomic.AtomicInteger

/**
 * Учёт «приложение на экране» для политики уведомлений.
 *
 * Зачем: пока человек смотрит чат, уведомление о готовом ответе — шум, он и так
 * видит ответ в транскрипте. Push приходит и в foreground (сервер шлёт data-only,
 * клиент рисует сам), поэтому единственный надёжный признак — счётчик видимых
 * Activity процесса.
 *
 * Счётчик инкрементируется в `onActivityStarted`/декрементируется в
 * `onActivityStopped`: диалоги и оверлеи поверх чата не считаются «ушёл из
 * приложения», а свёрнутое приложение — считается. Решение «показывать или нет»
 * принимает чистая [PushDisplayPolicy]; здесь только факт.
 */
object AppForeground {

    private val visible = AtomicInteger(0)

    /** Приложение на экране (хотя бы одна Activity в started-состоянии). */
    val isForeground: Boolean get() = visible.get() > 0

    /** Подключает отслеживание к процессу. Повторный вызов — no-op. */
    fun attach(application: Application) {
        application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) { visible.incrementAndGet() }
            override fun onActivityStopped(activity: Activity) { visible.decrementAndGet() }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }
}
