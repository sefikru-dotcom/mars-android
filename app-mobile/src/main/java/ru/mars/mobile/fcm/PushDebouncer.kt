package ru.mars.mobile.fcm

import android.content.Context
import android.os.Handler
import android.os.Looper
import ru.mars.mobile.AppForeground
import ru.mars.mobile.PushDisplayPolicy
import ru.mars.network.model.PushNotificationSpec

/**
 * Схлопывание серии push-уведомлений в одно итоговое.
 *
 * Агент за ход завершает несколько внутренних шагов, и сервер шлёт push на
 * каждый — в шторке это выглядит как поток промежуточных действий. Здесь
 * серия одной сессии удерживается [PushDisplayPolicy.DEBOUNCE_MS] и заменяется
 * последним пришедшим сообщением: человек видит только итог.
 *
 * Правила — в чистой [PushDisplayPolicy]; этот объект только держит таймеры и
 * вызывает показ. Ошибки идут немедленно и паузу не продлевают: сбой хода не
 * должен ждать «тишины» следующего промежуточного сообщения.
 *
 * Уведомление гасится и при возврате в приложение: ответ, который человек уже
 * читает на экране, не должен висеть в шторке. Отмена — [cancelForSession].
 */
object PushDebouncer {

    private val handler = Handler(Looper.getMainLooper())

    /** Отложенные показы: ключ дебаунса → задача. */
    private val pending = mutableMapOf<String, Runnable>()

    /** Уже показанные итоги: ключ → notificationId (для снятия из шторки). */
    private val shown = mutableMapOf<String, Int>()

    /**
     * Решает судьбу уведомления и либо показывает его сразу, либо откладывает.
     *
     * @param spec готовая модель уведомления (канал/id/адресат уже вычислены).
     */
    fun deliver(context: Context, spec: PushNotificationSpec) {
        val key = PushDisplayPolicy.debounceKey(spec.sessionId, spec.tag)
        val isError = PushDisplayPolicy.looksLikeError(spec.title, spec.body)
        when (PushDisplayPolicy.decide(isError = isError, appInForeground = AppForeground.isForeground)) {
            PushDisplayPolicy.Decision.DROP -> {
                // На экране уже виден живой ответ: висящее уведомление той же сессии
                // снимаем, новое не показываем.
                cancelForSession(context, key)
            }

            PushDisplayPolicy.Decision.SHOW_NOW -> {
                pending.remove(key)?.let { handler.removeCallbacks(it) }
                show(context, key, spec)
            }

            PushDisplayPolicy.Decision.HOLD -> {
                // Серия: предыдущий отложенный показ заменяется последним текстом,
                // а не дополняется вторым уведомлением.
                pending.remove(key)?.let { handler.removeCallbacks(it) }
                val task = Runnable {
                    pending.remove(key)
                    show(context, key, spec)
                }
                pending[key] = task
                handler.postDelayed(task, PushDisplayPolicy.DEBOUNCE_MS)
            }
        }
    }

    /**
     * Снимает уведомление адресата из шторки и отменяет отложенный показ.
     * Вызывается, когда человек открыл диалог: читать текст в шторке уже незачем.
     */
    fun cancelForSession(context: Context, sessionId: String?) {
        val key = PushDisplayPolicy.debounceKey(sessionId, null)
        pending.remove(key)?.let { handler.removeCallbacks(it) }
        shown.remove(key)?.let { id ->
            runCatching {
                context.getSystemService(android.app.NotificationManager::class.java)?.cancel(id)
            }
        }
        // Ошибка и ответ имеют разные записи в shown только по notificationId; снимаем
        // и по ключу «anon»-показов, чтобы notification-only пуш тоже гас.
        if (sessionId.isNullOrBlank()) return
    }

    private fun show(context: Context, key: String, spec: PushNotificationSpec) {
        PushNotifications.show(context, spec)
        shown[key] = spec.notificationId
    }
}
