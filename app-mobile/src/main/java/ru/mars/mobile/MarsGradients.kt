package ru.mars.mobile

/**
 * Obsidian Depth — pure-data gradient & depth system.
 *
 * Holds every color constant, gradient spec and status-badge spec as immutable
 * JVM-only data (no Android classes), so the whole visual-depth contract is
 * unit-testable without Robolectric. MarsTheme turns these specs into real
 * GradientDrawable/LayerDrawable instances on device.
 *
 * Rules: no emojis, no font glyphs as icons — status is expressed with vector
 * shapes (dots, rings, pills) built programmatically from these specs.
 */
object MarsGradients {

    // ---- Background depth layers (farthest -> nearest to the viewer) ----
    /** Deepest app background (obsidian). */
    const val BG = 0xff07080b.toInt()
    /** Base surface layer (screens, panels). */
    const val SURFACE_0 = 0xff0a0d13.toInt()
    /** Raised layer (cards, lists). */
    const val SURFACE_1 = 0xff0f131c.toInt()
    /** Higher layer (popovers, dialogs). */
    const val SURFACE_2 = 0xff151b27.toInt()
    /** Nearest layer (menus, floating capsules). */
    const val SURFACE_3 = 0xff1c2333.toInt()

    /** Ordered depth ramp: index N visually sits above index N-1. */
    val DEPTH_LAYERS: IntArray = intArrayOf(BG, SURFACE_0, SURFACE_1, SURFACE_2, SURFACE_3)

    // ---- Gradient card colors (Obsidian Deep Glass) ----
    // Полупрозрачность поверх кадра: плотность подобрана замером по ХУДШЕМУ
    // пикселю фона (яркий лимб планеты под слоем окна и вуалью, #6C5833), а не
    // на глаз. Ниже — значение TEXT_MUTED на этом фоне:
    //   пузырь пользователя: 0.86 -> 4.55:1 (порог AA), берём 0.88 с запасом;
    //   карточка Mars:       0.62 -> 4.51:1, берём 0.66.
    // Плотнее — стекло становится глухой заливкой и фон под ним не читается;
    // прозрачнее — мелкие подписи в карточках на освещённой части планеты
    // уходят ниже порога.
    /** User bubble: deep noble sapphire, translucent over the background frame. */
    const val USER_BUBBLE_TOP = 0xe01e2638.toInt()
    const val USER_BUBBLE_BOTTOM = 0xe0141a28.toInt()
    const val USER_BUBBLE_STROKE = 0xff2d3b55.toInt()

    /**
     * Bot message card: deep graphite glass.
     *
     * Тон поднят с #0f131c/#090c13 до #1b2231/#141a26 и альфа снижена до 60%.
     * Прежняя пара была ТЕМНЕЕ фона, на котором лежала: при кадре 13/255 и
     * тоне карточки 17/255 просвет читался как «плотная плита», а не стекло
     * (разница с фоном — 2.6 единицы из 255). Новый тон светлее кадра на
     * 8–16 единиц по всем точкам экрана, то есть карточка видна КАК слой
     * поверх планеты, и при этом планета сквозь неё просвечивает.
     *
     * Границы: на 50% альфы контраст mars_muted_on_glass ещё 5.86:1 при
     * пороге AA 4.5; тоньше нельзя — подписи в карточке на светлом лимбе
     * уходят ниже порога.
     */
    const val BOT_CARD_TOP = 0x991b2231.toInt()
    const val BOT_CARD_BOTTOM = 0x99141a26.toInt()
    /** Hairline — брендовый токен стекла (`mars_glass_stroke`), а не свой оттенок. */
    const val BOT_CARD_STROKE = 0x33ffffff.toInt()

    /** Thinking ("Мысли") card: translucent sapphire haze. */
    const val THINKING_TOP = 0x142563eb
    const val THINKING_BOTTOM = 0x081e3a8a
    const val THINKING_STROKE = 0x333b82f6

    /** Tool call card: matte technical graphite. */
    const val TOOL_CARD_TOP = 0xff0a0d14.toInt()
    const val TOOL_CARD_BOTTOM = 0xff080b10.toInt()
    const val TOOL_CARD_STROKE = 0xff1e2637.toInt()

    /** Composer capsule: floating layered capsule with soft glow. */
    const val COMPOSER_TOP = 0xff131722.toInt()
    const val COMPOSER_BOTTOM = 0xff0d1017.toInt()
    const val COMPOSER_STROKE = 0xff252d3f.toInt()
    const val COMPOSER_GLOW = 0x142563eb

    // ---- Music wave 24: hero & mood gradients (ruby Mars family) ----
    /** Hero card: deep ruby glass, top stop (angled). */
    const val MUSIC_HERO_TOP = 0xcc3d1016.toInt()
    /** Hero card: darker ruby-maroon bottom stop. */
    const val MUSIC_HERO_BOTTOM = 0xcc1a0709.toInt()
    /** Hero hairline: translucent ruby rim. */
    const val MUSIC_HERO_STROKE = 0x59ef4444.toInt()

    /** Mood tile top: violet-graphite (calm). */
    const val MOOD_TOP = 0xb32a2f45.toInt()
    /** Mood tile bottom: deep indigo. */
    const val MOOD_BOTTOM = 0xb3141226.toInt()
    /** Mood tile hairline. */
    const val MOOD_STROKE = 0x40ffffff.toInt()

    /** Music hero banner spec (wave 24). */
    val MUSIC_HERO = GradientSpec(
        name = "musicHero",
        startColor = MUSIC_HERO_TOP,
        endColor = MUSIC_HERO_BOTTOM,
        angle = Angle.TL_BR,
        radiusDp = 20,
        strokeColor = MUSIC_HERO_STROKE,
        paddingDp = 14,
    )

    /** Mood tile spec for the bottom "подборки под настроение" carousel (wave 24). */
    val MOOD_TILE = GradientSpec(
        name = "moodTile",
        startColor = MOOD_TOP,
        endColor = MOOD_BOTTOM,
        angle = Angle.TOP_BOTTOM,
        radiusDp = 16,
        strokeColor = MOOD_STROKE,
        paddingDp = 12,
    )


    // ---- Status palette (dots & badges) ----
    const val STATUS_ONLINE = 0xff22c55e.toInt()
    const val STATUS_ERROR = 0xffef4444.toInt()
    const val STATUS_WARNING = 0xfff59e0b.toInt()
    const val STATUS_INFO = 0xff38bdf8.toInt()
    const val STATUS_RUNNING = 0xff3b82f6.toInt()
    const val STATUS_DONE = 0xff22c55e.toInt()

    /**
     * Alpha of the ambient glow ring around a status dot — the RESTING shade.
     * Live-state dots (running / online) additionally breathe between
     * [MarsPulsePolicy.MIN_ALPHA] and [MarsPulsePolicy.MAX_ALPHA]; when animations are
     * off they keep exactly this value, so the static look is unchanged.
     */
    const val GLOW_RING_ALPHA = 0x33
    /** Alpha of translucent badge backgrounds. */
    const val BADGE_BG_ALPHA = 0x1a
    /** Alpha of translucent badge strokes. */
    const val BADGE_STROKE_ALPHA = 0x33
    /** Alpha of the translucent text-match highlight in chat search (amber, over text). */
    const val SEARCH_HIGHLIGHT_ALPHA = 0x66

    /** Direction of a two-stop linear gradient. */
    enum class Angle { TOP_BOTTOM, TL_BR, LEFT_RIGHT }

    /**
     * Immutable spec of a gradient surface. Pure data — safe to assert in JVM tests.
     *
     * @param radiusDp corner radius in dp; 999 renders a full capsule.
     * @param strokeColor hairline border color; 0 means no stroke.
     * @param glowColor optional soft ambient glow behind the surface; 0 means none.
     * @param paddingDp recommended inner content padding in dp.
     */
    data class GradientSpec(
        val name: String,
        val startColor: Int,
        val endColor: Int,
        val angle: Angle = Angle.TOP_BOTTOM,
        val radiusDp: Int = 14,
        val strokeColor: Int = 0,
        val strokeWidthDp: Int = 1,
        val glowColor: Int = 0,
        val paddingDp: Int = 0
    ) {
        /** Both stops must be valid colors and differ, otherwise the "gradient" is flat. */
        val hasDepth: Boolean get() = startColor != endColor
        val hasStroke: Boolean get() = strokeColor != 0
        val hasGlow: Boolean get() = glowColor != 0
        val isCapsule: Boolean get() = radiusDp >= CAPSULE_RADIUS_DP
    }

    const val CAPSULE_RADIUS_DP = 999

    val USER_BUBBLE = GradientSpec(
        name = "userBubble",
        startColor = USER_BUBBLE_TOP,
        endColor = USER_BUBBLE_BOTTOM,
        angle = Angle.TL_BR,
        radiusDp = 18,
        strokeColor = USER_BUBBLE_STROKE,
        paddingDp = 12
    )

    val BOT_CARD = GradientSpec(
        name = "botCard",
        startColor = BOT_CARD_TOP,
        endColor = BOT_CARD_BOTTOM,
        angle = Angle.TOP_BOTTOM,
        radiusDp = 16,
        strokeColor = BOT_CARD_STROKE,
        paddingDp = 12
    )

    val THINKING_CARD = GradientSpec(
        name = "thinkingCard",
        startColor = THINKING_TOP,
        endColor = THINKING_BOTTOM,
        angle = Angle.TOP_BOTTOM,
        radiusDp = 14,
        strokeColor = THINKING_STROKE,
        paddingDp = 10
    )

    val TOOL_CARD = GradientSpec(
        name = "toolCard",
        startColor = TOOL_CARD_TOP,
        endColor = TOOL_CARD_BOTTOM,
        angle = Angle.TOP_BOTTOM,
        radiusDp = 12,
        strokeColor = TOOL_CARD_STROKE,
        paddingDp = 10
    )

    val COMPOSER_CAPSULE = GradientSpec(
        name = "composerCapsule",
        startColor = COMPOSER_TOP,
        endColor = COMPOSER_BOTTOM,
        angle = Angle.TOP_BOTTOM,
        radiusDp = CAPSULE_RADIUS_DP,
        strokeColor = COMPOSER_STROKE,
        glowColor = COMPOSER_GLOW,
        paddingDp = 8
    )

    /** All named gradient surfaces of the design system. */
    val ALL_SPECS: List<GradientSpec> = listOf(USER_BUBBLE, BOT_CARD, THINKING_CARD, TOOL_CARD, COMPOSER_CAPSULE)

    /**
     * Status badge: translucent tinted background + contrasting opaque text +
     * matching dot color. Text labels are plain ASCII words (no glyphs/emojis).
     */
    data class BadgeSpec(
        val label: String,
        val bg: Int,
        val text: Int,
        val dot: Int,
        val stroke: Int
    )

    enum class Status(val badge: BadgeSpec) {
        ONLINE(
            BadgeSpec(
                label = "ONLINE",
                bg = withAlpha(STATUS_ONLINE, BADGE_BG_ALPHA),
                text = 0xff4ade80.toInt(),
                dot = STATUS_ONLINE,
                stroke = withAlpha(STATUS_ONLINE, BADGE_STROKE_ALPHA)
            )
        ),
        ERROR(
            BadgeSpec(
                label = "ERROR",
                bg = withAlpha(STATUS_ERROR, BADGE_BG_ALPHA),
                text = 0xfffca5a5.toInt(),
                dot = STATUS_ERROR,
                stroke = withAlpha(STATUS_ERROR, BADGE_STROKE_ALPHA)
            )
        ),
        WARNING(
            BadgeSpec(
                label = "WARNING",
                bg = withAlpha(STATUS_WARNING, BADGE_BG_ALPHA),
                text = 0xfffbbf24.toInt(),
                dot = STATUS_WARNING,
                stroke = withAlpha(STATUS_WARNING, BADGE_STROKE_ALPHA)
            )
        ),
        INFO(
            BadgeSpec(
                label = "INFO",
                bg = withAlpha(STATUS_INFO, BADGE_BG_ALPHA),
                text = 0xff7dd3fc.toInt(),
                dot = STATUS_INFO,
                stroke = withAlpha(STATUS_INFO, BADGE_STROKE_ALPHA)
            )
        ),
        RUNNING(
            BadgeSpec(
                label = "RUNNING",
                bg = withAlpha(STATUS_RUNNING, BADGE_BG_ALPHA),
                text = 0xff93c5fd.toInt(),
                dot = STATUS_RUNNING,
                stroke = withAlpha(STATUS_RUNNING, BADGE_STROKE_ALPHA)
            )
        ),
        DONE(
            BadgeSpec(
                label = "DONE",
                bg = withAlpha(STATUS_DONE, BADGE_BG_ALPHA),
                text = 0xff86efac.toInt(),
                dot = STATUS_DONE,
                stroke = withAlpha(STATUS_DONE, BADGE_STROKE_ALPHA)
            )
        )
    }

    // ---- Pure color math (JVM-safe, no android.graphics.Color) ----

    /** Replace the alpha byte of [color] with [alpha] (0..255), keeping RGB. */
    fun withAlpha(color: Int, alpha: Int): Int {
        require(alpha in 0..255) { "alpha out of range: $alpha" }
        return (color and 0x00ffffff) or (alpha shl 24)
    }

    fun alphaOf(color: Int): Int = (color ushr 24) and 0xff

    /**
     * Микро-подсветка: едва заметный белый штрих, которым рисуется верхняя кромка
     * карточек — имитация света, падающего на обсидиановое стекло.
     *
     * @param alpha доля белого 0..255; по умолчанию 0x0d — на грани восприятия.
     */
    fun microHighlight(alpha: Int = 0x0d): Int = withAlpha(0xffffffff.toInt(), alpha)

    fun isOpaque(color: Int): Boolean = alphaOf(color) == 0xff

    /** Relative luminance of the RGB part (0.0 = black .. 1.0 = white), WCAG-style. */
    fun luminance(color: Int): Double {
        val r = ((color shr 16) and 0xff) / 255.0
        val g = ((color shr 8) and 0xff) / 255.0
        val b = (color and 0xff) / 255.0
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    /** Ambient glow ring color for a status dot: same hue, translucent. */
    fun glowRing(color: Int): Int = withAlpha(color, GLOW_RING_ALPHA)

    /**
     * Палитра космического фона «Глубокий космос с красной планетой Марс».
     * Цвета перенесены из MarsSpaceShaderPolicy для централизации палитры.
     * Значения НЕ менять — это регрессия внешнего вида.
     */

    /** Верх космоса: обсидиан с холодным уклоном (0.004, 0.006, 0.014). */
    const val SPACE_VOID_TOP = 0xFF010204.toInt()

    /** Низ космоса: ржавая дымка у горизонта Марса (0.024, 0.009, 0.012). */
    const val SPACE_VOID_BOTTOM = 0xFF060203.toInt()

    /** Рубиновый газ туманности: vec3(0.46, 0.10, 0.12). */
    const val NEBULA_RUBY = 0xFF751A1F.toInt()

    /** Янтарный газ туманности: vec3(0.52, 0.26, 0.08). */
    const val NEBULA_AMBER = 0xFF854214.toInt()

    /** Сливовый газ туманности: vec3(0.24, 0.08, 0.22). */
    const val NEBULA_PLUM = 0xFF3D1438.toInt()

    /** Внешний ореол пылевой атмосферы: vec3(0.92, 0.28, 0.14). */
    const val ATMOSPHERE = 0xFFEB4724.toInt()

    /** Ядро ореола (ближе к лимбу): vec3(1.00, 0.45, 0.22). */
    const val ATMOSPHERE_CORE = 0xFFFF7338.toInt()

    /** Тёмный рельеф: vec3(0.32, 0.08, 0.04). */
    const val SURFACE_DARK = 0xFF52140A.toInt()

    /** Освещённый рельеф: vec3(0.78, 0.24, 0.10). */
    const val SURFACE_LIT = 0xFFC73D1A.toInt()

    /** Ночная сторона: vec3(0.015, 0.005, 0.006) — почти чёрный с багровым подтоном. */
    const val NIGHT_SIDE = 0xFF040102.toInt()

    /** Рубиново-огненный серп на лимбе: vec3(0.96, 0.36, 0.18). */
    const val LIMB_CRESCENT = 0xFFF55C2E.toInt()

    /** Тёплый белый звёзд: vec3(1.00, 0.86, 0.74). */
    const val STAR_WARM = 0xFFFFDBBD.toInt()

    // ---- Canvas fallback nebula blobs (MarsSpaceBackgroundView) ----

    /**
     * Цвета градиентов туманности для Canvas-фоллбэка.
     * Яркость и альфа подобраны под визуальный паритет с GLSL-шейдером.
     */
    const val NEBULA_BLOB_1_CORE = 0x55751A1F.toInt()
    const val NEBULA_BLOB_1_EDGE = 0x22751A1F.toInt()
    const val NEBULA_BLOB_2_CORE = 0x4A854214.toInt()
    const val NEBULA_BLOB_2_EDGE = 0x18854214.toInt()
    const val NEBULA_BLOB_3_CORE = 0x3D3D1438.toInt()
    const val NEBULA_BLOB_3_EDGE = 0x103D1438.toInt()

    // ---- Mars atmosphere halo (Canvas fallback) ----

    /** Атмосферное гало: ореол (альфа 0x66) и ядро (альфа 0x33). */
    const val ATMOSPHERE_HALO_OUTER = 0x66EB4724.toInt()
    const val ATMOSPHERE_HALO_INNER = 0x33F55C2E.toInt()

    // ---- Mars surface details (Canvas fallback) ----

    /** Тёмный рельеф в кратерах и тенях. */
    const val MARS_SURFACE_DEEP = 0xFF2A0A06.toInt()

    /** Кратеры: тень. */
    const val CRATER_SHADOW = 0x55200A06.toInt()

    /** Кратеры: подсветка (янтарный отблеск). */
    const val CRATER_HIGHLIGHT = 0x44FF9A62.toInt()

    /** Пылевая буря: полупрозрачная взвесь. */
    const val DUST_STORM = 0x55864214.toInt()

    /** Серп на лимбе: основной цвет. */
    const val CRESCENT_GLOW = 0x55F55C2E.toInt()

    /** Серп на лимбе: дуга (более насыщенный). */
    const val CRESCENT_ARC = 0xCCFF8A4A.toInt()

    // ---- Voice mode orb colors ----

    /** Слабый тёплый подсвет ночной стороны (альфа уже в цвете). */
    const val VOICE_ORB_NIGHT_FILL = 0x143C1814.toInt()

    /** Холодная кромка ночного лимба. */
    const val VOICE_ORB_NIGHT_RIM = 0xFF8C5A5A.toInt()

    /** Неоновые фазы голосового орба. */
    const val VOICE_ORB_IDLE = 0xFFB8293D.toInt()
    const val VOICE_ORB_LISTENING = 0xFFE84A58.toInt()
    const val VOICE_ORB_THINKING = 0xFFE58B42.toInt()
    const val VOICE_ORB_SPEAKING = 0xFFF2A679.toInt()

    /** Limb darkening: прозрачный → полупрозрачный чёрный градиент. */
    const val VOICE_ORB_SHADE_START = 0x00000000.toInt()
    const val VOICE_ORB_SHADE_MID = 0x00000000.toInt()
    const val VOICE_ORB_SHADE_END = 0x57000000.toInt()

    // ---- Text colors for LocalChatActivity ----

    /**
     * Вторичный текст / подписи: #9AA0A6.
     * Используется для статусной строки и подсказок в чате.
     */
    const val TEXT_SECONDARY = 0xFF9AA0A6.toInt()

}
