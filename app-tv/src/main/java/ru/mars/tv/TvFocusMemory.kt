package ru.mars.tv

import android.content.Context
import android.view.View
import android.view.ViewGroup

/**
 * Память позиции D-pad по экранам.
 *
 * Дефект, который это лечит: Activity пересоздаётся при каждом переходе, и фокус
 * всегда встаёт на первый элемент. На телевизоре это особенно заметно — чтобы
 * вернуться к пятой строке списка, надо снова нажать вниз пять раз. На телефоне
 * такого нет: там список прокручивается пальцем и остаётся на месте.
 *
 * Устройство:
 * - ключ — имя экрана (по умолчанию `javaClass.simpleName`), поэтому два экрана с
 *   одинаковыми id не перетирают позицию друг друга;
 * - значение — [View.getId] сфокусированного элемента: id стабилен между запусками,
 *   а индекс в дереве — нет (список может стать короче);
 * - сохранение — в [onPause] экрана (не в `onSaveInstanceState`: тот нужен для
 *   поворота и не переживает полное закрытие), восстановление — после того как
 *   разметка построена.
 *
 * Чего здесь СОЗНАТЕЛЬНО нет: восстановления «по индексу», если id больше не
 * существует. Тогда фокус остаётся там, куда его поставил экран (обычно шапка):
 * прыгать на случайный элемент списка хуже, чем начать с начала.
 *
 * Ключевое ограничение Android: `requestFocus()` на невидимой или не прикреплённой
 * View молча ничего не делает. Поэтому [restore] вызывается после `setContentView`
 * и построения списка, а не в `onCreate` до разметки.
 */
object TvFocusMemory {

    private const val PREFS = "tv-focus-memory"

    /** Сохранить текущий фокус экрана. Вызывать в `onPause`. */
    fun save(root: View, key: String = keyFor(root)) {
        val focused = root.findFocus() ?: return
        val id = focused.id
        if (!TvFocusMemoryPolicy.shouldSave(id)) return
        prefs(root.context).edit().putInt(key, id).apply()
    }

    /**
     * Вернуть фокус на запомненный элемент.
     *
     * @param fallback что фокусировать, если позиция не сохранена или элемент пропал
     *   (обычно «Чат»: при первом входе человек начинает сверху)
     */
    fun restore(root: View, fallback: View?, key: String = keyFor(root)) {
        val savedId = prefs(root.context).getInt(key, TvFocusMemoryPolicy.NO_ID)
        val targetId = TvFocusMemoryPolicy.resolve(
            savedId = savedId,
            availableIds = focusableIds(root),
            fallbackId = fallback?.id ?: TvFocusMemoryPolicy.NO_ID,
        )
        if (targetId != TvFocusMemoryPolicy.NO_ID) {
            root.findViewById<View>(targetId)?.requestFocus()
        }
        // Если ни запомненного, ни fallback нет — фокус остаётся там, куда его поставил
        // сам экран: прыгать на случайный элемент хуже, чем начать с начала.
    }

    /** Забыть позиции всех экранов (выход из аккаунта). */
    fun clear(context: Context) {
        prefs(context).edit().clear().apply()
    }

    /** Ключ экрана: имя Activity, чтобы экраны с одинаковыми id не перетирали позиции. */
    fun keyFor(view: View): String = view.context.javaClass.simpleName

    /** id всех фокусируемых и видимых элементов поддерева. */
    private fun focusableIds(root: View): Set<Int> {
        val ids = mutableSetOf<Int>()
        fun walk(view: View) {
            // Скрытый элемент не восстанавливаем: requestFocus на GONE Android игнорирует,
            // и экран снова откроется без курсора.
            if (view.visibility != View.VISIBLE) return
            if (view.isFocusable && TvFocusMemoryPolicy.shouldSave(view.id)) ids += view.id
            if (view is ViewGroup) {
                for (i in 0 until view.childCount) walk(view.getChildAt(i))
            }
        }
        walk(root)
        return ids
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

/**
 * Восстановить фокус по id-префиксу для экранов, которые собирают строки программно.
 *
 * Списки на ТВ часто строятся в Kotlin ([ViewGroup.addView]), и запомненный id
 * существует только если строка пересоздана с тем же id. [restore] это учитывает:
 * если элемента нет — фокус уходит на [fallback], а не в никуда.
 */
fun ViewGroup.restoreFocusFrom(root: View, fallback: View?) {
    TvFocusMemory.restore(root, fallback)
}
