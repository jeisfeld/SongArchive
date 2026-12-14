package de.jeisfeld.songarchive.sync

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncResponseTest {
    private val gson = Gson()

    @Test
    fun downloadKeepsStringIdsOptionalMediaAndMeaningLinks() {
        val response = gson.fromJson(
            """
            {
              "songs": [
                {
                  "id": "0012a", "title": "Morning River", "lyrics": "First line",
                  "lyrics_short": "Chorus", "lyrics_paged": "Page one|Page two",
                  "author": "Ada", "keywords": "water", "chordmarkup": "[Am]",
                  "tabfilename": "river.jpg", "mp3filename": "river.mp3",
                  "mp3filename2": "river-alternate.mp3",
                  "audio_config": "{\"repeat\":{\"start\":2,\"end\":3}}"
                },
                {"id": "Y105", "title": "A song without media", "lyrics": null}
              ],
              "meanings": [{"id": "17", "title": "Context", "meaning": "A fictional translation"}],
              "song_meanings": [{"song_id": "0012a", "meaning_id": "17"}]
            }
            """.trimIndent(),
            SyncResponse::class.java
        )

        assertEquals(
            SongResponse(
                "0012a", "Morning River", "First line", "Chorus", "Page one|Page two",
                "Ada", "water", "[Am]", "river.jpg", "river.mp3", "river-alternate.mp3",
                """{"repeat":{"start":2,"end":3}}"""
            ),
            response.songs.first()
        )
        assertEquals(
            SongResponse("Y105", "A song without media", null, null, null, null, null, null, null, null, null),
            response.songs.last()
        )
        assertEquals(listOf(MeaningResponse(17, "Context", "A fictional translation")), response.meanings)
        assertEquals(listOf(SongMeaningResponse("0012a", 17)), response.song_meanings)
    }

    @Test
    fun updateChecksUseChordAndFallbackRevisionsAndTabCount() {
        val response = gson.fromJson(
            """{"tab_count":12,"chords_zip_size":500,"chord_markup_revision":"text","chord_fallback_revision":"images"}""",
            CheckUpdateResponse::class.java
        )

        assertTrue(response.hasArchiveUpdate(12, "text", null))
        assertTrue(response.hasArchiveUpdate(12, "previous", "images"))
        assertTrue(response.hasArchiveUpdate(12, "text", "previous"))
        assertTrue(response.hasArchiveUpdate(10, "text", "images"))
        assertFalse(response.hasArchiveUpdate(12, "text", "images"))
        assertTrue(response.hasArchiveUpdate(12, "text", "images", accessChanged = true))
    }

    @Test
    fun audioConfigOnlyUpdatesTriggerCatalogSync() {
        val response = gson.fromJson(
            """{"tab_count":12,"chord_markup_revision":"text","chord_fallback_revision":"images","audio_config_revision":"audio"}""",
            CheckUpdateResponse::class.java
        )

        assertTrue(response.hasArchiveUpdate(12, "text", "images", "old audio"))
        assertFalse(response.hasArchiveUpdate(12, "text", "images", "audio"))
    }

    @Test
    fun updateCheckRequiresFallbackRevision() {
        val response = gson.fromJson(
            """{"tab_count":12,"chords_zip_size":500,"chord_markup_revision":"text"}""",
            CheckUpdateResponse::class.java
        )
        assertThrows(IllegalArgumentException::class.java) {
            response.hasArchiveUpdate(12, "text", "images")
        }
    }
}
