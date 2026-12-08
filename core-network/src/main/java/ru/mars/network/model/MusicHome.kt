package ru.mars.network.model

/**
 * Главный экран музыки: расширенное содержимое GET /api/home.
 *
 * Сервер отдаёт не только персональные полки (`shelf.sections`), но и hero-трек,
 * кураторские папки-миксы (`folders`), топ исполнителей (`artists`) и последние
 * прослушивания (`recent`). Всё это — части одного экрана «Главная», а не
 * отдельные вкладки: поэтому модель живёт рядом с [MusicShelf], а не в репозитории.
 */
data class MusicHome(
    /** Персональные полки («Продолжить слушать», «Новинки», «Для тебя», «Похожие на …»). */
    val shelves: List<MusicShelf> = emptyList(),
    /** Hero-баннер: трек, который сервер выбрал главным на сейчас. */
    val hero: MusicTrack? = null,
    /** Кураторские папки-миксы: «Быстрый микс», «Топ-100», жанровые подборки. */
    val folders: List<MusicFolder> = emptyList(),
    /** Топ исполнителей с аватарами — горизонтальная карусель. */
    val artists: List<MusicArtistChip> = emptyList(),
    /** Последние прослушивания — «Недавно слушали». */
    val recent: List<MusicTrack> = emptyList(),
)

/** Одна кураторская папка-микс из `folders[]` ответа /api/home. */
data class MusicFolder(
    val id: String,
    val title: String,
    val desc: String? = null,
    val tag: String? = null,
    val count: Int = 0,
    val cover: String? = null,
)

/** Чип исполнителя в карусели «Топ исполнителей». */
data class MusicArtistChip(
    val name: String,
    val thumbnail: String? = null,
)
