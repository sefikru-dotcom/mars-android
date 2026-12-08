package ru.mars.mobile

import android.content.Context
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.LinearLayout
import kotlin.math.abs

/**
 * Контейнер карусели подборок: горизонтальный fling листает активную карточку
 * на одну позицию. Свайп только выбирает карточку ([onIndexChanged]) — он
 * никогда не запускает и не останавливает воспроизведение. Вертикальные
 * движения отдаются родительскому скроллу, чтобы карусель не спорила с
 * вертикальной прокруткой экрана.
 */
internal class MusicFolderCarousel(context: Context) : LinearLayout(context) {

    var onIndexChanged: ((Int) -> Unit)? = null
    var currentIndex: Int = 0
        private set

    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val minFling = ViewConfiguration.get(context).scaledMinimumFlingVelocity

    fun setIndex(index: Int, size: Int) {
        currentIndex = MusicHomeTabPolicy.clampCarouselIndex(index, size)
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x
                downY = ev.y
                dragging = false
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging && abs(ev.x - downX) > touchSlop && abs(ev.x - downX) > abs(ev.y - downY)) {
                    dragging = true
                    return true
                }
            }
        }
        return false
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                if (dragging) return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (dragging) {
                    val dx = ev.x - downX
                    val size = carouselSize()
                    if (abs(dx) > touchSlop * 2 && size > 0) {
                        val next = MusicHomeTabPolicy.clampCarouselIndex(
                            currentIndex + if (dx < 0) 1 else -1,
                            size,
                        )
                        if (next != currentIndex) {
                            currentIndex = next
                            onIndexChanged?.invoke(next)
                        }
                    }
                    dragging = false
                    return true
                }
            }
        }
        return super.onTouchEvent(ev)
    }

    private fun carouselSize(): Int {
        val scroller = getChildAt(0) as? android.widget.HorizontalScrollView ?: return 0
        val row = scroller.getChildAt(0) as? LinearLayout ?: return 0
        return row.childCount
    }
}
