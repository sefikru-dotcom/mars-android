package ru.mars.tv

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.DrawableRes
import ru.mars.ui.MarsSpaceBackgroundView
import ru.mars.ui.MarsSpaceShaderPolicy

/**
 * Подключение живого фона к ТВ-экрану — одной строкой после `setContentView`.
 *
 * До этой волны телевизор рисовал статичную фотографию планеты
 * (`@drawable/bg_tv_root`, JPEG 1080p), а телефон — GPU-сцену: звёзды, туманность,
 * планету с атмосферным лимбом и параллакс к скроллу. На большом экране разница
 * читается сразу: ТВ выглядел «скриншотом» приложения, а не приложением.
 *
 * Что делает [attach]:
 *  1. Снимает с корня layout его `android:background` — иначе непрозрачный JPEG
 *     остался бы верхним слоем и закрыл шейдер целиком.
 *  2. Оборачивает корень в [MarsSpaceBackgroundView] (общий модуль `core-ui` — тот же
 *     код, что на телефоне, а не копия).
 *  3. Кладёт прежний кадр подложкой ПОД шейдер: пока GPU не выдал первый кадр
 *     (единицы миллисекунд, но на медленном SoC заметно), экран не мигает чёрным.
 *     Как только шейдер нарисовал сцену, подложка не видна — она непрозрачно перекрыта.
 *
 * Двойного затемнения при этом нет: `bg_tv_root` больше не лежит поверх кадра, он
 * лежит ПОД непрозрачной GL-поверхностью. Гейт `TvBackgroundLayerTest` продолжает
 * проверять сам файл слоёв (порядок bitmap до затемнения, альфы не выше 0.40).
 *
 * Идемпотентно: повторный вызов (пересоздание layout в том же окне) ничего не делает.
 */
object TvLiveBackground {

    /**
     * @param activity экран после `setContentView`
     * @param fallback фон до первого кадра шейдера; по умолчанию прежний кадр планеты
     */
    @JvmStatic
    @JvmOverloads
    fun attach(
        activity: Activity,
        @DrawableRes fallback: Int = R.drawable.bg_tv_root,
    ) {
        val content = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        if (content.childCount != 1) return
        val root = content.getChildAt(0) ?: return
        // Уже обёрнут этим слоем — второй GL-контекст на экране не нужен.
        if (isWrapped(root)) return

        content.removeViewAt(0)
        // Фон layout'а снимаем: он непрозрачный и лёг бы поверх шейдера.
        root.background = null

        val wrapped = MarsSpaceBackgroundView.wrap(
            activity,
            root,
            MarsSpaceShaderPolicy.RenderProfile.TV,
        )
        // Подложка под GL-поверхностью: видна только до первого кадра.
        wrapped.setBackgroundResource(fallback)
        content.addView(
            wrapped,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
    }

    private fun isWrapped(view: View): Boolean =
        view is FrameLayout &&
            view.childCount == 2 &&
            view.getChildAt(0) is MarsSpaceBackgroundView
}
