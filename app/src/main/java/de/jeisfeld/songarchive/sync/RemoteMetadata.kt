package de.jeisfeld.songarchive.sync

import com.google.gson.annotations.SerializedName

data class SongResponse(
    @field:SerializedName("id") val id: String,
    @field:SerializedName("title") val title: String,
    @field:SerializedName("lyrics") val lyrics: String?,
    @field:SerializedName("lyrics_short") val lyrics_short: String?,
    @field:SerializedName("lyrics_paged") val lyrics_paged: String?,
    @field:SerializedName("author") val author: String?,
    @field:SerializedName("keywords") val keywords: String?,
    @field:SerializedName("chordmarkup") val chordmarkup: String?,
    @field:SerializedName("tabfilename") val tabfilename: String?,
    @field:SerializedName("mp3filename") val mp3filename: String?,
    @field:SerializedName("mp3filename2") val mp3filename2: String?,
    @field:SerializedName("audio_config") val audio_config: String? = null
)

data class MeaningResponse(
    @field:SerializedName("id") val id: Int,
    @field:SerializedName("title") val title: String,
    @field:SerializedName("meaning") val meaning: String
)

data class SongMeaningResponse(
    @field:SerializedName("song_id") val song_id: String,
    @field:SerializedName("meaning_id") val meaning_id: Int
)

data class SyncResponse(
    @field:SerializedName("songs") val songs: List<SongResponse>,
    @field:SerializedName("meanings") val meanings: List<MeaningResponse>,
    @field:SerializedName("song_meanings") val song_meanings: List<SongMeaningResponse>,
    @field:SerializedName("chord_markup_revision") val chord_markup_revision: String? = null,
    @field:SerializedName("chord_fallbacks") val chord_fallbacks: ChordFallbacks? = null,
    @field:SerializedName("tab_count") val tab_count: Int? = null,
    @field:SerializedName("audio_config_revision") val audio_config_revision: String? = null
)

data class ChordFallbacks(
    @field:SerializedName("revision") val revision: String,
    @field:SerializedName("files") val files: List<String>
)

data class CheckUpdateResponse(
    @field:SerializedName("tab_count") val tab_count: Int?,
    @field:SerializedName("chord_markup_revision") val chord_markup_revision: String? = null,
    @field:SerializedName("chord_fallback_revision") val chord_fallback_revision: String? = null,
    @field:SerializedName("audio_config_revision") val audio_config_revision: String? = null
)

internal fun CheckUpdateResponse.hasArchiveUpdate(
    numberOfTabs: Int,
    chordMarkupRevision: String?,
    chordFallbackRevision: String?,
    audioConfigRevision: String? = null,
    accessChanged: Boolean = false
): Boolean {
    val revision = requireNotNull(chord_fallback_revision) { "Missing chord fallback revision" }
    return accessChanged || revision != chordFallbackRevision ||
        (audio_config_revision != null && audio_config_revision != audioConfigRevision) ||
        (chord_markup_revision != null && chord_markup_revision != chordMarkupRevision) ||
        (tab_count != null && tab_count != numberOfTabs)
}
