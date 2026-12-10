package ru.mars.mobile

/**
 * Геометрия расширенных тач-целей — чистая логика, отделённая от
 * [android.view.TouchDelegate] и [android.view.MotionEvent].
 *
 * Зачем отдельный файл: сами Android-классы на JVM не проверить (Robolectric в
 * проекте нет), а ошибка здесь стоит дорого — кнопка «не нажимается» или
 * нажимается соседняя. Поэтому «куда попал палец» считается здесь, а
 * `MarsTheme.GroupTouchDelegate` только переносит координаты.
 */
object TouchTargetPolicy {

    /** Прямоугольник цели в системе координат контейнера. */
    data class Target(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val centerX: Int get() = (left + right) / 2
        val centerY: Int get() = (top + bottom) / 2

        fun contains(x: Int, y: Int): Boolean = x in left until right && y in top until bottom
    }

    /**
     * Выбирает цель под точкой касания.
     *
     * Расширенные зоны соседних иконок перекрываются — это нормально для ряда
     * кнопок 34 dp с целями 48 dp. Берётся БЛИЖАЙШАЯ по центру цель, а не
     * первая в списке: иначе палец на правом краю левой кнопки открывал бы
     * левую, хотя он ближе к правой.
     */
    fun resolve(targets: List<Target>, x: Int, y: Int): Int {
        var bestIndex = -1
        var bestDistance = Long.MAX_VALUE
        targets.forEachIndexed { index, target ->
            if (!target.contains(x, y)) return@forEachIndexed
            val dx = (x - target.centerX).toLong()
            val dy = (y - target.centerY).toLong()
            val distance = dx * dx + dy * dy
            if (distance < bestDistance) {
                bestDistance = distance
                bestIndex = index
            }
        }
        return bestIndex
    }

    /**
     * Расширяет прямоугольник до минимальной стороны, сохраняя центр.
     *
     * @return расширенный прямоугольник либо исходный, если он уже не меньше порога.
     */
    fun expand(left: Int, top: Int, right: Int, bottom: Int, minSize: Int): Target {
        val width = right - left
        val height = bottom - top
        val dx = ((minSize - width) / 2).coerceAtLeast(0)
        val dy = ((minSize - height) / 2).coerceAtLeast(0)
        return Target(left - dx, top - dy, right + dx, bottom + dy)
    }
}
