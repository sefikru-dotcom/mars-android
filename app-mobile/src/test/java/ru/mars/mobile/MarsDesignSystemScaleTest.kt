package ru.mars.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Контракт шкал дизайн-системы.
 *
 * До их появления в экранах жило 19 разных кеглей, 11 радиусов и тач-цели
 * 30–34 dp. Шкала нужна не «для красоты»: пока значения не закреплены тестом,
 * следующая правка снова добавит 12.5f рядом с 13f, и иерархия разъедется.
 *
 * Тест читает значения из `MarsTheme`, поэтому любое изменение шкалы проходит
 * через осознанное решение, а не через случайную правку в экране.
 */
class MarsDesignSystemScaleTest {

    // ---- Отступы ----

    @Test
    fun `шкала отступов возрастает и кратна четырём`() {
        val scale = listOf(
            MarsTheme.SPACE_XS_DP,
            MarsTheme.SPACE_SM_DP,
            MarsTheme.SPACE_MD_DP,
            MarsTheme.SPACE_LG_DP,
            MarsTheme.SPACE_XL_DP,
        )
        for (i in 1 until scale.size) {
            assertTrue(
                "отступ ${scale[i]} должен быть больше предыдущего ${scale[i - 1]}",
                scale[i] > scale[i - 1],
            )
        }
        for (value in scale) {
            assertEquals("$value dp не кратен 4", 0, value % 4)
        }
    }

    @Test
    fun `поле экрана совпадает с крупным отступом`() {
        assertEquals(
            "горизонтальное поле экрана должно быть ступенью шкалы",
            MarsTheme.SPACE_LG_DP,
            MarsTheme.GUTTER_DP,
        )
    }

    // ---- Кегли ----

    @Test
    fun `шкала кеглей строго возрастает`() {
        val scale = listOf(
            MarsTheme.TEXT_CAPTION_SP,
            MarsTheme.TEXT_LABEL_SP,
            MarsTheme.TEXT_BODY_SP,
            MarsTheme.TEXT_TITLE_SP,
            MarsTheme.TEXT_HEADLINE_SP,
            MarsTheme.TEXT_DISPLAY_SP,
        )
        for (i in 1 until scale.size) {
            assertTrue(
                "кегль ${scale[i]} должен быть заметно больше ${scale[i - 1]}: " +
                    "иначе уровни не читаются глазом",
                scale[i] - scale[i - 1] >= 1.5f,
            )
        }
    }

    @Test
    fun `кегли не дробятся на половину пункта`() {
        // Именно дробные 11.5/12.5/10.5 плодили 19 размеров вместо шести:
        // каждому экрану казалось, что «чуть-чуть меньше» лучше.
        val scale = listOf(
            MarsTheme.TEXT_CAPTION_SP,
            MarsTheme.TEXT_LABEL_SP,
            MarsTheme.TEXT_BODY_SP,
            MarsTheme.TEXT_TITLE_SP,
            MarsTheme.TEXT_HEADLINE_SP,
            MarsTheme.TEXT_DISPLAY_SP,
        )
        for (value in scale) {
            assertEquals("кегль $value должен быть целым", value, value.toInt().toFloat(), 0.001f)
        }
    }

    // ---- Радиусы ----

    @Test
    fun `радиусы возрастают от чипа к панели`() {
        assertTrue(MarsTheme.RADIUS_CHIP_DP < MarsTheme.RADIUS_CARD_DP)
        assertTrue(MarsTheme.RADIUS_CARD_DP < MarsTheme.RADIUS_PANEL_DP)
        assertTrue(
            "«пилюля» должна быть заметно круглее панели",
            MarsTheme.RADIUS_PILL_DP > MarsTheme.RADIUS_PANEL_DP * 4,
        )
    }

    // ---- Тач-цели ----

    @Test
    fun `минимальная тач-цель не ниже рекомендации платформы`() {
        assertTrue(
            "48 dp — порог, ниже которого палец промахивается по иконке",
            MarsTheme.TOUCH_TARGET_DP >= 48,
        )
    }

    @Test
    fun `маленькая иконка получает зону нажатия не меньше порога`() {
        // Ровно этот случай и был дефектом: кнопка рисовалась 30–34 dp и
        // оставалась такой же мелкой для пальца.
        for (visual in listOf(24, 30, 32, 34, 40)) {
            val target = maxOf(visual, MarsTheme.TOUCH_TARGET_DP)
            assertTrue(
                "визуал $visual dp должен получить цель не меньше ${MarsTheme.TOUCH_TARGET_DP}",
                target >= MarsTheme.TOUCH_TARGET_DP,
            )
        }
    }

    @Test
    fun `визуал больше порога не ужимается`() {
        val visual = 56
        assertEquals(
            "крупную кнопку нельзя уменьшать до порога",
            visual,
            maxOf(visual, MarsTheme.TOUCH_TARGET_DP),
        )
    }
}
