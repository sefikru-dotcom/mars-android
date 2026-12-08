plugins { id("com.android.library"); id("org.jetbrains.kotlin.android") }

/*
 * core-ui — общий визуальный слой клиентов Марса (mobile + TV).
 *
 * Здесь живёт то, что обязано быть ОДНИМ источником на оба клиента:
 *  - палитра и градиентные спеки (MarsGradients) — чистые данные, JVM-тестируемые;
 *  - политики живого фона (MarsSpaceShaderPolicy, MarsPulsePolicy);
 *  - политики голосового орба (VoiceNeonPalette, OrbMotionPolicy);
 *  - сам живой фон (MarsSpaceBackgroundView) — GPU-шейдер + Canvas-фоллбэк.
 *
 * Причина выделения: телефон и телевизор — две поверхности одного продукта.
 * Копия шейдера во втором модуле разъезжается по числам, кривым и плотности
 * (ровно так разъехались user_border/bot_border до гейта паритета). Один модуль
 * делает расхождение невозможным, а не «не рекомендованным».
 *
 * Зависимостей от core-network нет намеренно: визуальный слой не знает о сети.
 * Android-зависимости минимальны (core-ktx ради NestedScrollView/WindowInsets).
 */
android {
    namespace = "ru.mars.ui"
    compileSdk = 34
    defaultConfig { minSdk = 28 }

    buildFeatures { buildConfig = true }

    buildTypes {
        // Флаг живёт ЗДЕСЬ, рядом с флагом в app-mobile: библиотека теперь владеет
        // фоновым слоем, и её тестовый вариант обязан отключать GL так же, как
        // отключал вариант mobile. Значение по умолчанию — true (боевое поведение);
        // тестовый вариант приложения перекрывает его через matchingFallbacks.
        debug {
            buildConfigField("boolean", "SPACE_BACKGROUND_ENABLED", "true")
        }
        release {
            buildConfigField("boolean", "SPACE_BACKGROUND_ENABLED", "true")
        }
        // Вариант для инструментальных UI-тестов: GL-слой выключен, потому что в
        // эмуляторе-раннере swiftshader рисует кадр по 6-25 секунд и окно теряет фокус.
        // app-mobile/uiTest резолвит библиотеку сюда через matchingFallbacks.
        create("uiTest") {
            initWith(getByName("debug"))
            buildConfigField("boolean", "SPACE_BACKGROUND_ENABLED", "false")
        }
    }
    // compileOptions/kotlinOptions намеренно не переопределяются: модуль идёт
    // на тех же JVM-target, что app-mobile/app-tv (их задаёт корневой AGP-конфиг).
    // Своя пара (Java 17 против Kotlin 1.8) роняет сборку «Inconsistent JVM-target».
}

dependencies {
    implementation("androidx.core:core-ktx:1.12.0")
    testImplementation("junit:junit:4.13.2")
}
