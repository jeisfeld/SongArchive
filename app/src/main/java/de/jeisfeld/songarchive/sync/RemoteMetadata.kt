package de.jeisfeld.songarchive.sync

data class SongResponse(
    val id: String,
    val title: String,
    val lyrics: String?,
    val lyrics_short: String?,
    val lyrics_paged: String?,
    val author: String?,
    val keywords: String?,
    val chordmarkup: String?,
    val tabfilename: String?,
    val mp3filename: String?,
    val mp3filename2: String?
)

data class MeaningResponse(
    val id: Int,
    val title: String,
    val meaning: String
)

data class SongMeaningResponse(
    val song_id: String,
    val meaning_id: Int
)

data class SyncResponse(
    val songs: List<SongResponse>,
    val meanings: List<MeaningResponse>,
    val song_meanings: List<SongMeaningResponse>,
    val chord_markup_revision: String? = null,
    val chord_fallbacks: ChordFallbacks? = null,
    val tab_count: Int? = null
)

data class ChordFallbacks(val revision: String, val files: List<String>)

data class CheckUpdateResponse(
    val tab_count: Int?,
    val chord_markup_revision: String? = null,
    val chord_fallback_revision: String? = null
)

internal fun CheckUpdateResponse.hasArchiveUpdate(
    numberOfTabs: Int,
    chordMarkupRevision: String?,
    chordFallbackRevision: String?
): Boolean {
    val revision = requireNotNull(chord_fallback_revision) { "Missing chord fallback revision" }
    return revision != chordFallbackRevision ||
        (chord_markup_revision != null && chord_markup_revision != chordMarkupRevision) ||
        (tab_count != null && tab_count != numberOfTabs)
}
