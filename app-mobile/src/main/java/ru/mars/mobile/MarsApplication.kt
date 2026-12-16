package ru.mars.mobile

import android.app.Application
import ru.mars.mobile.offline.OfflineStores
import ru.mars.network.server.ServerTarget

/**
 * Application-класс процесса (в манифесте: android:name=".MarsApplication").
 *
 * Единственная задача — реакция на системное давление памяти: onTrimMemory/
 * onLowMemory. Решение «чистить или нет» принимает чистая [MemoryTrimPolicy]
 * (JVM-тесты: MemoryTrimPolicyTest); здесь только dispatch.
 *
 * Что чистим:
 * - битмап-кэш [ImageLoader] ([ImageLoader.trimMemoryCache]): LruCache ограничен
 *   бюджетом [ImageLoaderPolicy.cacheBudgetBytes] (≤ 24 МБ), под давлением памяти
 *   освобождается целиком, битмапы перезагружаются по URL лениво. Дисковый кэш
 *   обложек ([ImageDiskCache]) trim НЕ трогает: давление памяти — про кучу, а не про
 *   место на диске, и стирать диск значило бы снова качать обложки по мобильной сети;
 * - кэш разбора Markdown ([MarkdownFormatter.trimCache]): восстанавливается лениво
 *   при следующем рендере.
 *
 * Транскрипт «подрезать» здесь не нужно: рост состояния уже ограничен
 * [TranscriptCapPolicy] (cap на число сообщений и текст пузыря), а view-дерево
 * транскрипта принадлежит ChatActivity и освобождается системой вместе с ним.
 */
class MarsApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        // Маршрут до сервера (напрямую либо через белый узел) восстанавливаем ПЕРВЫМ:
        // адрес читают все репозитории при создании, и до этой строки они видели бы
        // маршрут по умолчанию, независимо от выбора владельца в настройках.
        ServerTarget.attach(SharedPreferencesServerRouteStore.of(this))
        // ExoPlayer (Media3) не собирается без Context: процессный плеер получает
        // application-контекст здесь — раньше любого экрана/сервиса, который может
        // запустить воспроизведение (MusicActivity, ChatActivity, MarsMusicService).
        MarsMusicPlayer.attachContext(this)
        // Дисковый кэш обложек: каталог берётся от application-контекста, поэтому
        // привязка живёт здесь, а не в Activity — обложки грузят и чат, и музыка.
        ImageLoader.attachContext(this)
        // Офлайн-слой: открываем SQLite-базу (очередь + кэш диалогов) в фоне, чтобы
        // первое чтение кэша в onCreate экрана не делало диск на главной ветке.
        // Ошибка прогрева не фатальна: экран откроет базу сам при первом обращении.
        OfflineStores.warmUp(this)
        // Mars Connect живёт на уровне ПРИЛОЖЕНИЯ (wave31): одна подписка на процесс,
        // поэтому «играет на ноутбуке» видно на хабе, в чате и на экране музыки, а не
        // только пока открыт экран «Музыка».
        MusicSession.attach(this)
        // Учёт «приложение на экране» для политики уведомлений: пока чат открыт,
        // push о готовом ответе не нужен — он уже виден в транскрипте.
        AppForeground.attach(this)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (MemoryTrimPolicy.shouldClearCaches(level)) clearProcessCaches()
    }

    override fun onLowMemory() {
        super.onLowMemory()
        clearProcessCaches()
    }

    private fun clearProcessCaches() {
        ImageLoader.trimMemoryCache()
        MarkdownFormatter.trimCache()
    }
}
