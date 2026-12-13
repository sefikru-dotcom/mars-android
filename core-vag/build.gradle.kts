plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

// Модуль VAG-диагностики (KWP1281 / K-Line через USB-serial адаптер).
// Перенесён из argo-unified (com.vagdiag) без DI: Hilt-аннотации сняты,
// единственная точка сборки — VagCore(context). jvmTarget наследуется от
// корневого build.gradle.kts (1.8) — не переопределять здесь.
android {
    namespace = "ru.mars.vag"
    compileSdk = 34

    defaultConfig {
        minSdk = 28
        consumerProguardFiles("consumer-rules.pro")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }

    buildFeatures {
        buildConfig = false
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")
    // DtcDatabase/FaultCodeLookup разбирают ассеты (dtc_database.json,
    // vag_fault_code_lookup.json) через kotlinx.serialization.json — плагин не
    // нужен, используется только дерево JsonObject/JsonPrimitive.
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.6.2")
    // usb-serial-for-android живёт только на JitPack (группа пропущена фильтром
    // в settings.gradle.kts).
    implementation("com.github.mik3y:usb-serial-for-android:3.7.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.7.3")
}
