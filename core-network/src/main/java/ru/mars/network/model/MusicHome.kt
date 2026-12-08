package ru.mars.network.model

/**
 * One curated mood/mix card of the home carousel (GET /api/home → folders[]).
 *
 * The server keeps full track lists inside `items`, so a card can be PLAYED
 * directly as a queue — not just opened as a search result.
 */
data class MusicFolder(
    val id: String,
    val title: String,
    val desc: String = "",
    val tag: String = "",
    val count: Int = 0,
    val cover: String? = null,
    val items: List<MusicTrack> = emptyList(),
)

/** Circular artist chip of the home feed (GET /api/home → artists[]). */
data class MusicArtistChip(
    val name: String,
    val thumbnail: String? = null,
)

/**
 * Full home page of GET /api/home: hero track, mood carousel (`folders`),
 * artist chips, recent tracks and the personal shelves (`shelf.sections`).
 *
 * Every field except [hero] may be empty — an empty list is a normal state
 * (no history yet), not an error; only `success:false`/network failure throws.
 */
data class MusicHomePage(
    val hero: MusicTrack? = null,
    val folders: List<MusicFolder> = emptyList(),
    val artists: List<MusicArtistChip> = emptyList(),
    val recent: List<MusicTrack> = emptyList(),
    val shelves: List<MusicShelf> = emptyList(),
)
