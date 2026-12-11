package ru.mars.mobile

/**
 * Геометрия нижней панели композера — чистая JVM-политика (без android-импортов).
 *
 * Зачем политика: владелец видел «кнопки отправки и контекста вылезают за рамки».
 * Причина была двойной:
 *
 * 1. капсула композера рисовалась ПОЛНЫМ овалом (radius = половине высоты). Пока поле
 *    односрочное, овал читался как пилюля, но у нижнего края его дуга уходит внутрь —
 *    и капсула «Контекст» (30dp) с кнопкой отправки (36dp) оказывались визуально ЗА
 *    линией рамки, то есть «вылезали». Лечится ступенью шкалы [MarsTheme.RADIUS_CARD_DP]
 *    (делается в каркасе), а не подгонкой кнопок;
 * 2. ширина панели ничем не ограничивалась: подпись контекста имела потолок 150dp
 *    ЛИТЕРАЛОМ, а сумма «кольцо + подпись + скрепка + микрофон + отправка + шаги»
 *    не сверялась с шириной экрана. На 411dp при fontScale 1.3 текст подписи шире,
 *    и ряд действий уезжал за правый край — LinearLayout обрезает переполнение молча.
 *
 * Здесь считается БЮДЖЕТ подписи от реальной ширины экрана: всё, что не влезло,
 * сжимается у подписи (она и так однострочная с ellipsis), а фиксированный ряд
 * действий (кнопки 36dp с шагом 6dp — у них гарантированная зона нажатия 48dp
 * из [MarsTheme.circleIconButton]) остаётся нетронутым. Переполнение становится
 * арифметически невозможным на любой ширине.
 *
 * Значения — ступени шкалы [MarsTheme] и размеры кнопок композера; литералы здесь
 * живут только как именованные константы этой политики (у неё нет android-импортов,
 * поэтому взять MarsTheme она структурно не может).
 */
object ComposerBottomBarPolicy {

    /** Визуальный размер кнопок действий (скрепка/микрофон/отправка), dp. */
    const val ACTION_SIZE_DP = 36

    /** Шаг между кнопками действий, dp. 4 — «прижатый» ряд: на 411dp@1.3 экономит 4dp бюджета. */
    const val ACTION_GAP_DP = 4

    /** Кольцо контекста внутри капсулы, dp. */
    const val CONTEXT_RING_SIZE_DP = 24

    /** Внутренние поля капсулы контекста: слева 8 (SPACE_SM), справа 12 (SPACE_MD). */
    const val CAPSULE_PAD_START_DP = 8
    const val CAPSULE_PAD_END_DP = 12

    /** Зазор между кольцом и подписью внутри капсулы, dp. */
    const val CAPSULE_LABEL_GAP_DP = 8

    /**
     * Потолок подписи контекста: выше него текст всё равно не читается как подпись,
     * он превращается во второй заголовок. Реальный потолок считает [captionBudgetDp].
     */
    const val CAPTION_MAX_DP = 96

    /**
     * Минимальный воздух между капсулой контекста и рядом действий: 8dp — один шаг
     * шкалы. Меньше — «прилипшие» группы, больше — не влезает на узком экране.
     */
    const val MIN_GAP_DP = 8

    /**
     * Ширина группы действий: [visibleActions] кнопок по [ACTION_SIZE_DP] с шагом
     * [ACTION_GAP_DP] между ними. Скрытые (GONE) кнопки сюда не входят — GONE не
     * занимает места, поэтому считать надо именно видимые.
     */
    fun actionsWidthDp(visibleActions: Int): Int {
        if (visibleActions <= 0) return 0
        return visibleActions * ACTION_SIZE_DP + (visibleActions - 1) * ACTION_GAP_DP
    }

    /** Ширина капсулы контекста без подписи: кольцо, зазор, оба поля. */
    fun capsuleChromeWidthDp(): Int =
        CONTEXT_RING_SIZE_DP + CAPSULE_LABEL_GAP_DP + CAPSULE_PAD_START_DP + CAPSULE_PAD_END_DP

    /**
     * Сколько dp остаётся подписи контекста на экране шириной [screenWidthDp].
     *
     * @param screenWidthDp ширина экрана в dp (411 на POCO F5, 360 на узких аппаратах);
     * @param screenGutterDp поля экрана слева и справа (по [MarsTheme.GUTTER_DP] с каждой
     *   стороны, то есть в сумму входит УЖЕ удвоенное значение);
     * @param composerPaddingDp внутренние поля капсулы композера слева и справа (сумма);
     * @param visibleActions сколько кнопок ряда действий реально видно;
     * @param maxDp абсолютный потолок подписи ([CAPTION_MAX_DP]).
     *
     * Возвращает минимум 0: если места не осталось вовсе (экран уже 320dp при трёх
     * кнопках), подпись схлопывается, но ряд кнопок всё равно получает свою ширину —
     * главное действие композера не может быть обрезано ради подписи.
     */
    fun captionBudgetDp(
        screenWidthDp: Int,
        screenGutterDp: Int,
        composerPaddingDp: Int,
        visibleActions: Int = 3,
        maxDp: Int = CAPTION_MAX_DP,
        minGapDp: Int = MIN_GAP_DP,
    ): Int {
        val available = screenWidthDp - screenGutterDp - composerPaddingDp
        val taken = capsuleChromeWidthDp() + actionsWidthDp(visibleActions) + minGapDp
        return (available - taken).coerceIn(0, maxDp)
    }

    /**
     * Сумма, которую займёт панель при подписи [captionWidthDp]. Нужна тестам и
     * каркасу как проверяемое доказательство «влезает»: значение обязано быть
     * не больше [screenWidthDp] минус поля.
     */
    fun bottomBarWidthDp(
        captionWidthDp: Int,
        visibleActions: Int = 3,
        minGapDp: Int = MIN_GAP_DP,
    ): Int = capsuleChromeWidthDp() + captionWidthDp.coerceAtLeast(0) +
        minGapDp + actionsWidthDp(visibleActions)
}
