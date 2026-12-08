package ru.mars.mobile

import ru.mars.network.model.MusicArtistChip
import ru.mars.network.model.MusicFolder
import ru.mars.network.model.MusicHome
import ru.mars.network.model.MusicShelf
import ru.mars.network.model.MusicTrack

/**
 * Чистая политика ленты «Для тебя» и главного экрана (без Android-импортов, JVM-тестируемая).
 *
 * Сервер отдаёт полки GET /api/home → shelf.sections; пустая полка — нормальное
 * состояние («нет данных», server.py build_personal_shelf), но показывать её нельзя:
 * заголовок без треков выглядит как баг. Порядок полок и треков внутри них задаёт
 * сервер — клиент его не переставляет.
 *
 * Wave 24: поверх полок главный экран строит hero + карусели (миксы, исполнители,
 * «недавно слушали») — правила видимости и сквозная очередь вынесены сюда же.
 */
object MusicHomePolicy {
    const val FOLDERS_TITLE = "Миксы для вас"
    const val ARTISTS_TITLE = "Топ исполнителей"
    const val RECENT_TITLE = "Недавно слушали"

    /** Полки для рендера: пустые пропускаются, остальные идут в серверном порядке. */
    fun visibleShelves(shelves: List<MusicShelf>): List<MusicShelf> =
        shelves.filter { it.items.isNotEmpty() }

    /**
     * Все треки видимых полок одной плоской очередью в порядке рендера — ровно тот
     * список, который кладётся в [MusicQueueManager] при тапе на строку ленты, и
     * ровно та нумерация, по которой рендерятся строки (индекс строки = индекс здесь).
     */
    fun playbackQueue(shelves: List<MusicShelf>): List<MusicTrack> =
        visibleShelves(shelves).flatMap { it.items }

    /** Лента пуста, когда ни одна полка не несёт треков (полный ответ пуст или все полки пусты). */
    fun isFeedEmpty(shelves: List<MusicShelf>): Boolean = visibleShelves(shelves).isEmpty()

    // ------------------------------------------------------------------
    // Главный экран (wave 24)
    // ------------------------------------------------------------------

    /** Hero показываем всегда, когда сервер его прислал (после парсинга он уже непустой). */
    fun visibleHero(page: MusicHome): MusicTrack? = page.hero

    /** Папки без id уже отброшены парсером; здесь — дедуп по id, порядок сервера. */
    fun visibleFolders(folders: List<MusicFolder>): List<MusicFolder> =
        folders.distinctBy { it.id }

    /** Исполнители: дедуп по имени (регистр-независимо), порядок сервера. */
    fun visibleArtists(artists: List<MusicArtistChip>): List<MusicArtistChip> =
        artists.distinctBy { it.name.lowercase() }

    /** Недавно слушали: дедуп по id трека, порядок сервера (свежие впереди). */
    fun visibleRecent(recent: List<MusicTrack>): List<MusicTrack> =
        recent.distinctBy { it.id }

    /**
     * Сквозная очередь главной страницы: hero первым (если не дублируется в ленте),
     * затем «недавно слушали», затем все видимые полки по порядку. Tap по любой строке
     * играет очередь с этой позиции — индекс строки обязан совпадать с индексом здесь.
     */
    fun homePlaybackQueue(page: MusicHome): List<MusicTrack> {
        val queue = mutableListOf<MusicTrack>()
        val seen = mutableSetOf<String>()
        fun addAll(items: List<MusicTrack>) {
            items.forEach { t -> if (seen.add(t.id)) queue.add(t) }
        }
        page.hero?.let { addAll(listOf(it)) }
        addAll(visibleRecent(page.recent))
        visibleShelves(page.shelves).forEach { addAll(it.items) }
        return queue
    }
}
