package ru.mars.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Контракт иконок: системный сплэш (AVD-силуэт) и themed-иконка.
 *
 * Что закрепляет:
 *  - windowSplashScreenAnimatedIcon — анимационный вектор (AVD) из силуэта
 *    планеты, а НЕ растровый foreground: платформа умеет анимировать только
 *    AnimationDrawable/AnimatedVectorDrawable, а растровый слой не анимируется
 *    и на старте выглядит «стянутым» в кружок;
 *  - длительность системной анимации — 700 мс (рекомендация платформы ≤1000),
 *    и она совпадает с периодом пульса [SplashIntroPolicy.SPLASH_ICON_PULSE_MS];
 *  - монохромный слой adaptive-иконки — сгенерированный PNG-силуэт планеты
 *    (@mipmap/ic_launcher_monochrome), а не ручной вектор с кольцом;
 *  - в теме окна заставки нет растрового Марса (двойной планеты).
 */
class SplashIconContractTest {

    private fun source(relative: String): String {
        val file = File(relative)
        assertTrue("не найден источник: $relative", file.isFile)
        return file.readText()
    }

    @Test
    fun `animated splash icon is an animated vector of the planet silhouette`() {
        listOf("values-v31", "values-v33").forEach { config ->
            val text = source("src/main/res/$config/styles.xml")
            val block = text.substringAfter("<style name=\"SplashTheme\"")
                .substringBefore("</style>")
            assertTrue(
                "$config: windowSplashScreenAnimatedIcon обязан быть AVD-силуэтом",
                block.contains(
                    "<item name=\"android:windowSplashScreenAnimatedIcon\">@drawable/ic_splash_planet_animated</item>"
                )
            )
            assertFalse(
                "$config: @mipmap/ic_launcher_foreground больше не иконка сплэша",
                block.contains("@mipmap/ic_launcher_foreground")
            )
        }
        val avd = source("src/main/res/drawable/ic_splash_planet_animated.xml")
        assertTrue("AVD обязан ссылаться на векторный силуэт",
            avd.contains("@drawable/ic_splash_planet"))
        assertTrue("AVD обязан анимировать группу planet",
            avd.contains("android:name=\"planet\""))
        val vec = source("src/main/res/drawable/ic_splash_planet.xml")
        assertTrue("силуэт сплэша — белый марс_icon", vec.contains("@color/mars_icon"))
        assertTrue("силуэт сплэша — окружность лимба",
            vec.contains("android:pathData=\"M54,34a20,20 0 1,0 0.01,0z\""))
    }

    @Test
    fun `splash animation duration equals the pulse period and fits the platform cap`() {
        listOf("values-v31", "values-v33").forEach { config ->
            val text = source("src/main/res/$config/styles.xml")
            assertTrue(
                "$config: длительность обязана совпасть с SPLASH_ICON_PULSE_MS",
                text.contains(
                    "<item name=\"android:windowSplashScreenAnimationDuration\">" +
                        "${SplashIntroPolicy.SPLASH_ICON_PULSE_MS}</item>"
                )
            )
        }
        val anim = source("src/main/res/animator/splash_icon_pulse.xml")
        val half = SplashIntroPolicy.SPLASH_ICON_PULSE_MS / 2
        assertTrue("полуцикл пульса (scaleX) — ${half} мс", anim.contains("android:duration=\"$half\""))
        assertTrue("пульс масштабирует и Y", anim.contains("android:propertyName=\"scaleY\""))
        assertTrue("анимация должна повторяться",
            anim.contains("android:repeatCount=\"infinite\""))
        assertTrue("рекомендация платформы — не длиннее 1000 мс",
            SplashIntroPolicy.SPLASH_ICON_PULSE_MS <= 1000)
    }

    @Test
    fun `adaptive launcher icons use the generated monochrome silhouette`() {
        listOf("ic_launcher.xml", "ic_launcher_round.xml").forEach { name ->
            val text = source("src/main/res/mipmap-anydpi-v26/$name")
            assertTrue("$name: monochrome обязан быть @mipmap/ic_launcher_monochrome",
                text.contains("android:drawable=\"@mipmap/ic_launcher_monochrome\""))
            assertFalse("$name: старый вектор monochrome.xml не должен возвращаться",
                text.contains("@drawable/ic_launcher_monochrome"))
        }
        assertTrue("monochrome PNG обязан существовать",
            File("src/main/res/mipmap-xxxhdpi/ic_launcher_monochrome.png").isFile)
        assertFalse("векторный monochrome.xml удалён",
            File("src/main/res/drawable/ic_launcher_monochrome.xml").exists())
    }

    @Test
    fun `app window background is plain obsidian with no bitmap scene`() {
        val styles = source("src/main/res/values/styles.xml")
        val appBlock = styles.substringAfter("<style name=\"AppTheme\"")
            .substringBefore("</style>")
        assertTrue("AppTheme.windowBackground обязан быть обсидианом палитры",
            appBlock.contains("<item name=\"android:windowBackground\">@color/mars_background</item>"))
        assertFalse("растровый mars_window_bg не должен возвращаться",
            appBlock.contains("mars_window_bg"))
        assertFalse("mars_window_bg.xml удалён",
            File("src/main/res/drawable/mars_window_bg.xml").exists())
        assertFalse("mars_bg.webp удалён",
            File("src/main/res/drawable-nodpi/mars_bg.webp").exists())
    }

    @Test
    fun `halo pulse runs at the online period from a peak phase`() {
        assertEquals(SplashPolicy.PULSE_PERIOD_MS, SplashIntroPolicy.PULSE_PERIOD_MS)
        assertEquals(0.5f, SplashIntroPolicy.haloPulsePhase(0L), 0.0001f)
        assertEquals(0f, SplashIntroPolicy.haloPulsePhase(
            (SplashPolicy.PULSE_PERIOD_MS / 2).toLong()), 0.0001f)
    }
}
