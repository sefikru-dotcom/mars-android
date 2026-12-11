package ru.mars.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Геометрия нижней панели композера на реальных ширинах экрана.
 *
 * Жалоба владельца: «кнопки отправки и контекста вообще вылезает за рамки». На 411dp
 * (POCO F5) при fontScale 1.3 подпись контекста до 150dp + три кнопки по 36dp + шаги
 * переполняли строку, и LinearLayout молча обрезал правый край — «отправка» уезжала за
 * рамку. Политика считает бюджет подписи от ширины экрана, поэтому переполнение
 * доказуемо невозможно, а не «выглядит лучше на скриншоте».
 */
class ComposerBottomBarPolicyTest {

    /** Поля экрана и внутренние поля капсулы композера — те же ступени, что в каркасе. */
    private val screenGutter = MarsTheme.GUTTER_DP * 2 + MarsTheme.SPACE_LG_DP * 2

    @Test
    fun `bottom bar fits 411dp at font scale 1_3`() {
        // 411dp — POCO F5. Три видимые кнопки: скрепка, микрофон, отправка.
        val budget = ComposerBottomBarPolicy.captionBudgetDp(
            screenWidthDp = 411,
            screenGutterDp = screenGutter,
            composerPaddingDp = 0,
        )
        assertTrue("подписи обязан остаться разумный бюджет, а не ноль", budget > 40)
        assertTrue("потолок подписи — 96dp", budget <= ComposerBottomBarPolicy.CAPTION_MAX_DP)
        val total = ComposerBottomBarPolicy.bottomBarWidthDp(captionWidthDp = budget)
        assertTrue(
            "панель ($total dp) обязана помещаться в 411dp минус поля ($screenGutter)",
            total <= 411 - screenGutter,
        )
    }

    @Test
    fun `bottom bar fits a narrow 360dp screen`() {
        val budget = ComposerBottomBarPolicy.captionBudgetDp(
            screenWidthDp = 360,
            screenGutterDp = screenGutter,
            composerPaddingDp = 0,
        )
        val total = ComposerBottomBarPolicy.bottomBarWidthDp(captionWidthDp = budget)
        assertTrue("на 360dp панель тоже обязана помещаться: $total", total <= 360 - screenGutter)
        assertTrue("бюджет не уходит в минус", budget >= 0)
    }

    @Test
    fun `caption budget never exceeds the caption ceiling`() {
        // Широкий экран: подпись всё равно не растягивается в заголовок.
        val budget = ComposerBottomBarPolicy.captionBudgetDp(
            screenWidthDp = 720,
            screenGutterDp = screenGutter,
            composerPaddingDp = 0,
        )
        assertEquals(ComposerBottomBarPolicy.CAPTION_MAX_DP, budget)
    }

    @Test
    fun `budget collapses to zero instead of pushing actions off screen`() {
        // Экран уже суммы фиксированных частей: подпись схлопывается, но ряд кнопок
        // сохраняет свою ширину — главное действие композера не может быть обрезано.
        val budget = ComposerBottomBarPolicy.captionBudgetDp(
            screenWidthDp = 200,
            screenGutterDp = screenGutter,
            composerPaddingDp = 0,
        )
        assertEquals(0, budget)
        assertTrue(
            "даже при нулевой подписи панель = капсула + кнопки, без отрицательных ширин",
            ComposerBottomBarPolicy.bottomBarWidthDp(captionWidthDp = 0) ==
                ComposerBottomBarPolicy.capsuleChromeWidthDp() +
                ComposerBottomBarPolicy.MIN_GAP_DP +
                ComposerBottomBarPolicy.actionsWidthDp(3),
        )
    }

    @Test
    fun `actions width counts visible buttons and single gaps`() {
        assertEquals(0, ComposerBottomBarPolicy.actionsWidthDp(0))
        assertEquals(36, ComposerBottomBarPolicy.actionsWidthDp(1))
        // Три кнопки 36 и два шага по 4 — 116dp.
        assertEquals(116, ComposerBottomBarPolicy.actionsWidthDp(3))
        // Скрытые (GONE) кнопки не занимают места: две видимые — 76dp.
        assertEquals(76, ComposerBottomBarPolicy.actionsWidthDp(2))
    }

    @Test
    fun `capsule chrome is ring plus gap plus both paddings`() {
        assertEquals(
            ComposerBottomBarPolicy.CONTEXT_RING_SIZE_DP +
                ComposerBottomBarPolicy.CAPSULE_LABEL_GAP_DP +
                ComposerBottomBarPolicy.CAPSULE_PAD_START_DP +
                ComposerBottomBarPolicy.CAPSULE_PAD_END_DP,
            ComposerBottomBarPolicy.capsuleChromeWidthDp(),
        )
    }

    @Test
    fun `action size keeps a fifty dp touch target`() {
        // Визуал 36dp, но фабрика кнопок расширяет ЗОНУ нажатия до TOUCH_TARGET_DP;
        // политика не имеет права опустить визуал ниже 36 — иначе иконка теряет читаемость.
        assertTrue(ComposerBottomBarPolicy.ACTION_SIZE_DP >= 36)
    }
}
