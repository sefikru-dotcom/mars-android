# Mars app-mobile — R8 keep-правила для release (minify + shrinkResources).
#
# Рефлексионный путь сериализации в ru.mars.network — это MusicRepository И модели
# музыкального графа из ru.mars.network.model (см. блок ниже): MusicRepository строит
# Moshi с KotlinJsonAdapterFactory и парсит вложенные data-классы (Session, TrackDto,
# HomeEnvelope, ShelfDto, ...), а модели музыки передаются в moshi.adapter(...) как
# типы-аргументы из MusicRepository/экранов. KotlinJsonAdapterFactory читает
# Kotlin-метаданные, primary-конструктор и имена свойств, поэтому и вложенные классы
# MusicRepository, и перечисленные ниже модели ru.mars.network.model обязаны дожить
# до рантайма с именами и членами.
#
# Остальной слой ru.mars.network (прочие репозитории, кэши, credential, API)
# десериализуется в Map<String, Any?> — Moshi над generic-типами Map/List/String,
# без рефлексии по классам-моделям — и вызывается напрямую из Kotlin-кода.
# Class.forName/доступ к полям и методам по имени в проде не используются
# (retrofit.create не вызывается, Gson/kotlinx.serialization/org.json отсутствуют),
# поэтому остальной пакет можно обфусцировать и сокращать средствами R8. Это снимает
# прежнее широкое правило `-keep class ru.mars.network.** { *; }`, из-за которого
# имена и все члены 490+ классов оставались нетронутыми.
#
# ГРАБЛИ: проверять сужение по mapping.txt, а не только по зелёной сборке. Дебажные
# тесты R8 не покрывают; гейт-проверка — scripts/apk-contract-check.py (ловит
# переименование классов рефлексионного графа).
-keep class ru.mars.network.repository.MusicRepository { *; }
-keep class ru.mars.network.repository.MusicRepository$* { *; }

# ВАЖНО: MusicModels.kt лежит в ru.mars.network.model, но эти классы — часть ТОГО ЖЕ
# рефлексионного графа: moshi.adapter(LyricsResult::class.java) и типы полей вложенных
# envelope-ов (MusicTrack/MusicShelf/MusicPlayerState/PlaybackStatus/HistoryEntry/Playlist).
# KotlinJsonAdapterFactory читает kotlin-метаданные, поэтому R8 переименование имён и
# свойств ломает парсинг: необязательные поля молча становятся null, обязательные
# (MusicTrack.id) бросают JsonDataException. Дебажные тесты этого НЕ видят — R8 там не работает.
-keep class ru.mars.network.model.MusicTrack { *; }
-keep class ru.mars.network.model.PlaybackStatus { *; }
-keep class ru.mars.network.model.MusicPlayerState { *; }
-keep class ru.mars.network.model.MusicSearchResult { *; }
-keep class ru.mars.network.model.LyricsResult { *; }
-keep class ru.mars.network.model.Playlist { *; }
-keep class ru.mars.network.model.MusicShelf { *; }
-keep class ru.mars.network.model.HistoryEntry { *; }
# Wave 24: новые модели главного экрана — часть того же рефлексионного графа
# (Moshi + KotlinJsonAdapterFactory в getHomePage). Без keep R8 в release
# переименует классы/свойства и парсинг молча даст пустые поля.
-keep class ru.mars.network.model.MusicHome { *; }
-keep class ru.mars.network.model.MusicFolder { *; }
-keep class ru.mars.network.model.MusicArtistChip { *; }

# Moshi: аннотации и generic-сигнатуры нужны рефлексионным адаптерам.
-keep @interface com.squareup.moshi.Json
-keep @interface com.squareup.moshi.JsonClass
-keepattributes Signature, InnerClasses, EnclosingMethod
-keepattributes RuntimeVisibleAnnotations, AnnotationDefault

# Kotlin-метаданные: moshi-kotlin (KotlinJsonAdapterFactory) определяет
# Kotlin-классы и nullability по ним.
-keep class kotlin.Metadata { *; }
-keepclassmembers class ** {
    @com.squareup.moshi.Json <fields>;
}

# Kotlin data-классы вне ru.mars.network, если когда-либо будут парситься
# Moshi: сохранять конструктор по умолчанию и все аргументы.
-keepclassmembers @com.squareup.moshi.JsonClass class * {
    <init>();
}

# Отсутствующие опциональные зависимости OkHttp/conscrypt — не ошибка сборки.
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# --- Локальный ASR: sherpa-onnx (com.k2fsa.sherpa.onnx) ---
# JNI-символы в libsherpa-onnx-jni.so сгенерированы из имён Kotlin-классов и
# external-методов (Java_com_k2fsa_sherpa_onnx_OnlineRecognizer_newFromFile и т.п.).
# R8, переименовав класс или метод, оставит native-метод без реализации:
# UnsatisfiedLinkError на первом же вызове — и только в release-сборке (debug не
# минифицируется, поэтому дебажные тесты этого не видят).
-keep class com.k2fsa.sherpa.onnx.** { *; }
-dontwarn com.k2fsa.sherpa.onnx.**

# --- Колбэк synthesize в native: сигнатура ищется по ИМЕНИ, а не по интерфейсу ---
# libsherpa-onnx-jni.so зовёт колбэк через GetMethodID с ТОЧНОЙ сигнатурой
# invoke([F)Ljava/lang/Integer; и падает процессом (SIGABRT) на любом расхождении:
#   NoSuchMethodError: no non-static method "Lk8/b;.invoke([F)Ljava/lang/Integer;"
# R8 при слиянии классов заменяет тип возврата лямбды на java.lang.Object, JNI метод
# не находит и зовёт abort() — приложение схлопывается, а не бросает исключение.
# Проверено на POCO 29.10: падение только в release, в debug незаметно.
#
# ВАЖНО: keep нужен для СПЕЦИАЛИЗИРОВАННОГО метода (Integer invoke(float[])), а не для
# мостового (Object invoke(Object)). Если оставить мостовой, R8 выбрасывает настоящий —
# проверено по dex: оставался только '(Ljava/lang/Object;)Ljava/lang/Object;', и JNI
# снова не находил метод. Класс держим целиком: он маленький и целиком нужен JNI.
-keep class ru.mars.mobile.tts.SynthesisCallback { *; }
-keepclassmembers class * implements kotlin.jvm.functions.Function1 {
    java.lang.Integer invoke(float[]);
}
-keep class kotlin.jvm.functions.Function1 { *; }
-dontwarn kotlin.jvm.functions.Function1
