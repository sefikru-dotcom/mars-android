package ru.mars.mobile

import android.content.Context
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import kotlin.math.abs

/**
 * Контейнер карусели подборок с настоящим drag: горизонтальный свайп
 * двигает внутренний [HorizontalScrollView] пальцем (scrollTo), по отпусканию
 * — snap к ближайшей карточке (smoothScrollTo). Активная карточка определяется
 * по фактической позиции скролла через [MusicHomeTabPolicy.nearestCardIndex],
 * а не по запомненному индексу. Свайп НЕ запускает и не останавливает
 * воспроизведение — только подсветка через [onIndexChanged]. Вертикальные
 * движения отдаются родительскому скроллу, чтобы карусель не спорила с
 * вертикальной прокруткой экрана.
 */
internal class MusicFolderCarousel(context: Context) : LinearLayout(context) {

    var onIndexChanged: ((Int) -> Unit)? = null
    var currentIndex: Int = 0
        private set

    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var dragging = false
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val minFling = ViewConfiguration.get(context).scaledMinimumFlingVelocity
    private var velocityTracker: android.view.VelocityTracker? = null

    fun setIndex(index: Int, size: Int) {
        currentIndex = MusicHomeTabPolicy.clampCarouselIndex(index, size)
    }

    /** Синхронизирует внутренний индекс после программного скролла (например, при первом рендере). */
    fun settleIndex(index: Int, size: Int) {
        currentIndex = MusicHomeTabPolicy.clampCarouselIndex(index, size)
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x
                downY = ev.y
                lastX = ev.x
                dragging = false
                velocityTracker?.recycle()
                velocityTracker = android.view.VelocityTracker.obtain()
                velocityTracker?.addMovement(ev)
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging && abs(ev.x - downX) > touchSlop && abs(ev.x - downX) > abs(ev.y - downY)) {
                    dragging = true
                    lastX = ev.x
                    scroller()?.requestDisallowInterceptTouchEvent(true)
                    return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (dragging) dragging = false
            }
        }
        return dragging
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        val scroller = scroller() ?: return super.onTouchEvent(ev)
        velocityTracker?.addMovement(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x
                downY = ev.y
                lastX = ev.x
                if (velocityTracker == null) {
                    velocityTracker = android.view.VelocityTracker.obtain()
                }
                velocityTracker?.addMovement(ev)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging) {
                    if (abs(ev.x - downX) > touchSlop && abs(ev.x - downX) > abs(ev.y - downY)) {
                        dragging = true
                        lastX = ev.x
                    } else {
                        return true
                    }
                }
                val dx = ev.x - lastX
                if (abs(dx) > 0) {
                    scroller.scrollBy(-dx.toInt(), 0)
                    lastX = ev.x
                    updateActiveFromScroll(scroller)
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (dragging) {
                    dragging = false
                    val fling = computeFlingVelocity()
                    val size = carouselSize()
                    if (abs(fling) >= minFling && size > 0) {
                        // fling: сдвигаемся на одну карточку в сторону движения
                        val step = cardStepPx()
                        val target = if (fling < 0) scroller.scrollX + step else scroller.scrollX - step
                        snapTo(target, size)
                    } else {
                        snapTo(scroller.scrollX, size)
                    }
                    velocityTracker?.recycle()
                    velocityTracker = null
                    return true
                }
            }
        }
        return super.onTouchEvent(ev)
    }

    /** Текущая ближайшая карточка по фактическому scrollX — обновляет индекс и подсветку. */
    private fun updateActiveFromScroll(scroller: HorizontalScrollView) {
        val size = carouselSize()
        val idx = MusicHomeTabPolicy.nearestCardIndex(
            centerAdjustedScrollX(scroller), cardWidthPx(), gapPx(), startOffsetPx(), size
        )
        if (idx != currentIndex) {
            currentIndex = idx
            onIndexChanged?.invoke(idx)
        }
    }

    /** Snap к ближайшей карточке от позиции [fromScrollX]. */
    private fun snapTo(fromScrollX: Int, size: Int) {
        val scroller = scroller() ?: return
        val idx = MusicHomeTabPolicy.nearestCardIndex(
            fromScrollX + centerOffsetPx(scroller), cardWidthPx(), gapPx(), startOffsetPx(), size
        )
        currentIndex = idx
        scroller.smoothScrollTo(snapScrollX(scroller, idx), 0)
        onIndexChanged?.invoke(idx)
    }

    /** Скролл, при котором центр активной карточки совпадает с центром вьюпорта. */
    private fun centerOffsetPx(scroller: HorizontalScrollView): Int =
        (scroller.width - cardWidthPx()).coerceAtLeast(0) / 2

    private fun centerAdjustedScrollX(scroller: HorizontalScrollView): Int =
        scroller.scrollX + centerOffsetPx(scroller)

    private fun snapScrollX(scroller: HorizontalScrollView, index: Int): Int =
        (cardXFor(index) - centerOffsetPx(scroller)).coerceAtLeast(0)

    private fun computeFlingVelocity(): Float {
        val vt = velocityTracker ?: return 0f
        vt.computeCurrentVelocity(1000, ViewConfiguration.get(context).scaledMaximumFlingVelocity.toFloat())
        return vt.xVelocity
    }

    private fun scroller(): HorizontalScrollView? = getChildAt(0) as? HorizontalScrollView

    private fun row(): LinearLayout? = scroller()?.getChildAt(0) as? LinearLayout

    private fun carouselSize(): Int = row()?.childCount ?: 0

    private fun cardWidthPx(): Int =
        row()?.getChildAt(0)?.layoutParams?.width?.takeIf { it > 0 }
            ?: MarsTheme.dp(context, CARD_WIDTH_DP)

    private fun gapPx(): Int = MarsTheme.dp(context, 12)

    private fun startOffsetPx(): Int = MarsTheme.dp(context, 120)

    private fun cardStepPx(): Int = cardWidthPx() + gapPx()

    /** X начала карточки [index] в координатах контента scroller. */
    private fun cardXFor(index: Int): Int = startOffsetPx() + index * cardStepPx()

    private companion object {
        const val CARD_WIDTH_DP = 220
    }
}
