package ru.mars.mobile

import ru.mars.network.model.MusicFolder
import ru.mars.network.model.MusicHomePage
import ru.mars.network.model.MusicShelf
import ru.mars.network.model.MusicTrack

/**
 * Чистая политика новой главной вкладки «Главная» (без Android-импортов, JVM-тестируемая).
 *
 * Сервер GET /api/home отдаёт карусель подборок `folders` (у каждой уже есть
 * треки в `items`), артистов, `recent` и персональные полки `shelf.sections`.
 * Здесь решается, какие блоки видимы и в каком порядке, — UI только рисует.
 */
object MusicHomeTabPolicy {

    /** Карусель подсказок: подборки без треков нельзя играть, их пропускаем. */
    fun carouselFolders(page: MusicHomePage): List<MusicFolder> =
        page.folders.filter { it.items.isNotEmpty() }

    /** Блок «Слушать снова»: недавние треки, максимум [RECENT_LIMIT] карточек. */
    fun recentTracks(page: MusicHomePage): List<MusicTrack> =
        page.recent.take(RECENT_LIMIT)

    /** Персональные полки ленты: пустые пропускаются (как в [MusicHomePolicy]). */
    fun visibleShelves(page: MusicHomePage): List<MusicShelf> =
        MusicHomePolicy.visibleShelves(page.shelves)

    /**
     * Очередь, которую запускает кнопка «Играть» на активной карточке карусели:
     * треки этой подборки в серверном порядке. Пустая подборка не попадает в
     * карусель ([carouselFolders]), поэтому здесь непустой список.
     */
    fun folderQueue(folder: MusicFolder): List<MusicTrack> = folder.items

    /**
     * Сквозная очередь главной: карусель + «Слушать снова» + полки, в порядке
     * рендера. Индекс строки на экране совпадает с позицией в этой очереди, как
     * и в прежней ленте «Для тебя» ([MusicHomePolicy.playbackQueue]).
     */
    fun homePlaybackQueue(page: MusicHomePage): List<MusicTrack> =
        carouselFolders(page).flatMap { it.items } +
            recentTracks(page) +
            MusicHomePolicy.playbackQueue(visibleShelves(page))

    /**
     * «Главная» пуста, когда нет ни карусели, ни свежих треков, ни полок:
     * тогда показываем понятную заглушку вместо набора пустых заголовков.
     */
    fun isHomeEmpty(page: MusicHomePage): Boolean =
        carouselFolders(page).isEmpty() &&
            recentTracks(page).isEmpty() &&
            visibleShelves(page).isEmpty()

    /**
     * Свайп карусели выбирает следующую карточку и НЕ трогает воспроизведение:
     * true, если индекс изменился. Защита от выхода за края — clamp в обе стороны.
     */
    fun clampCarouselIndex(index: Int, size: Int): Int =
        if (size <= 0) 0 else index.coerceIn(0, size - 1)

    /**
     * Ближайшая к фактической позиции скролла карточка карусели. Карточки идут
     * подряд: первая начинается со [startOffsetPx], ширина карточки [cardWidthPx],
     * зазор между карточками [gapPx]. Возвращает индекс в [0, size-1]; при пустой
     * карусели — 0. Используется и для drag-подсветки (карточка под пальцем),
     * и для snap после отпускания.
     */
    fun nearestCardIndex(scrollX: Int, cardWidthPx: Int, gapPx: Int, startOffsetPx: Int, size: Int): Int {
        if (size <= 0) return 0
        val step = cardWidthPx + gapPx
        if (step <= 0) return 0
        val raw = (scrollX - startOffsetPx + step / 2) / step
        return raw.coerceIn(0, size - 1)
    }

    const val RECENT_LIMIT = 12
}
