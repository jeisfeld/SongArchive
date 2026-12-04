package de.jeisfeld.songarchive.network

import com.google.gson.JsonParser
import com.google.android.gms.nearby.connection.ConnectionsClient
import de.jeisfeld.songarchive.db.FavoriteListEntryInput
import de.jeisfeld.songarchive.db.FavoriteListSong
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NearbyMessageCodecTest {
    @Test
    fun chordMarkupIsAnOptionalStringOnExistingSongCommands() {
        val markup = """{"title":"Grüße","lines":[]}"""
        for (command in listOf(NetworkCommand.DISPLAY_SONG, NetworkCommand.DISPLAY_CHORDS)) {
            val params = NearbyMessageCodec.displayParams(
                DisplayStyle.REMOTE_DEFAULT, "0012a", "First line", "Chorus", markup
            )
            val message = NearbyMessageCodec.decode(NearbyMessageCodec.encodePayload(command, params)!!.decodeToString())
            assertEquals(command.name, message.command)
            assertEquals(
                mapOf("songId" to "0012a", "style" to "REMOTE_DEFAULT", "lyrics" to "First line", "lyricsShort" to "Chorus"),
                message.params!! - "chordmarkup"
            )
            assertEquals(markup, message.params["chordmarkup"])
        }
    }

    @Test
    fun oversizedUtf8MarkupLeavesTheOriginalSongPayload() {
        val legacy = NearbyMessageCodec.displayParams(DisplayStyle.REMOTE_DEFAULT, "0012a", lyrics = "Chorus")
        val oversized = legacy + ("chordmarkup" to "ü".repeat(ConnectionsClient.MAX_BYTES_DATA_SIZE / 2))
        val payload = NearbyMessageCodec.encodePayload(NetworkCommand.DISPLAY_SONG, oversized)!!

        assertEquals(NearbyMessageCodec.encode(NetworkCommand.DISPLAY_SONG, legacy), payload.decodeToString())
    }

    @Test
    fun bothSharingCommandsPreserveTranspositionAndCapoAlongsideTheOriginalMarkup() {
        val markup = """{"title":"Rehearsal","lines":[]}"""
        for (command in listOf(NetworkCommand.DISPLAY_SONG, NetworkCommand.DISPLAY_CHORDS)) {
            for ((semitones, capo) in listOf(-5 to 0, 6 to 20)) {
                val params = NearbyMessageCodec.displayParams(
                    DisplayStyle.REMOTE_DEFAULT, "0012a",
                    chordMarkup = markup, chordTransposition = semitones, chordCapo = capo
                )
                val payload = NearbyMessageCodec.encodePayload(command, params)!!
                val message = NearbyMessageCodec.decode(payload.decodeToString())
                val received = requireNotNull(message.params)
                assertEquals(command.name, message.command)
                assertEquals(semitones, NearbyMessageCodec.chordTransposition(received))
                assertEquals(semitones.toString(), received["chordTransposition"])
                assertEquals(capo, NearbyMessageCodec.chordCapo(received))
                assertEquals(capo.toString(), received["chordCapo"])
                assertEquals(markup, received["chordmarkup"])
            }
        }
    }

    @Test
    fun missingOrInvalidCapoUsesTheSheetDefault() {
        assertNull(NearbyMessageCodec.chordCapo(emptyMap()))
        for (value in listOf("two", "-1", "21")) {
            assertNull(NearbyMessageCodec.chordCapo(mapOf("chordCapo" to value)))
        }
    }

    @Test
    fun missingOrInvalidTranspositionUsesTheOriginalKey() {
        assertEquals(0, NearbyMessageCodec.chordTransposition(emptyMap()))
        for (value in listOf("two", "-6", "7")) {
            assertEquals(0, NearbyMessageCodec.chordTransposition(mapOf("chordTransposition" to value)))
        }
    }

    @Test
    fun chordSettingsStayWithTheSongIfTheMarkupExceedsTheNearbyLimit() {
        val params = NearbyMessageCodec.displayParams(
            DisplayStyle.REMOTE_DEFAULT, "0012a",
            chordMarkup = "ü".repeat(ConnectionsClient.MAX_BYTES_DATA_SIZE / 2),
            chordTransposition = -2,
            chordCapo = 4
        )
        val command = NetworkCommand.DISPLAY_CHORDS
        val payload = NearbyMessageCodec.encodePayload(command, params)!!

        assertEquals(NearbyMessageCodec.encode(command, params - "chordmarkup"), payload.decodeToString())
    }

    @Test
    fun anExistingSongMessageAtTheNearbyLimitCanStillBeSent() {
        val command = NetworkCommand.DISPLAY_SONG
        val params = NearbyMessageCodec.displayParams(DisplayStyle.REMOTE_DEFAULT, "0012a", lyrics = "")
        val available = ConnectionsClient.MAX_BYTES_DATA_SIZE - NearbyMessageCodec.encode(command, params).length
        val full = params + ("lyrics" to "a".repeat(available))
        val payload = NearbyMessageCodec.encodePayload(command, full + mapOf("chordTransposition" to "-2", "chordCapo" to "0"))!!

        assertEquals(ConnectionsClient.MAX_BYTES_DATA_SIZE, payload.size)
        assertEquals(NearbyMessageCodec.encode(command, full), payload.decodeToString())
    }

    @Test
    fun sharedFavoriteEntriesCarryPerSongSettingsAndReadOlderEntries() {
        val entries = listOf(
            FavoriteListSong(9, "0017", position = 2, chordTransposition = 6, chordCapo = 0),
            FavoriteListSong(9, "0012a", position = 0, customTitle = "Auftakt", chordTransposition = -2, chordCapo = 20),
            FavoriteListSong(9, "Y001", position = 1)
        )
        val payload = NearbyMessageCodec.encodeFavoriteEntries(entries)
        assertJson(
            """[
                {"songId":"0012a","position":0,"customTitle":"Auftakt","chordTransposition":-2,"chordCapo":20},
                {"songId":"Y001","position":1},
                {"songId":"0017","position":2,"chordTransposition":6,"chordCapo":0}
            ]""", payload
        )
        val command = NetworkCommand.SHARE_FAVORITE_LIST
        val params = NearbyMessageCodec.favoriteListParams("Probe", "0012a,Y001,0017", true, payload)
        val received = NearbyMessageCodec.decode(NearbyMessageCodec.encode(command, params)).params
        assertEquals(
            listOf(
                FavoriteListEntryInput("0012a", 0, "Auftakt", -2, 20),
                FavoriteListEntryInput("Y001", 1),
                FavoriteListEntryInput("0017", 2, chordTransposition = 6, chordCapo = 0)
            ),
            NearbyMessageCodec.decodeFavoriteEntries(received?.get("entries"))
        )
        assertEquals(
            listOf(FavoriteListEntryInput("0012a", 0, "Auftakt"), FavoriteListEntryInput("0017", 1)),
            NearbyMessageCodec.decodeFavoriteEntries(
                """[{"songId":"0012a","customTitle":"Auftakt"},{"songId":"0017","chordTransposition":7,"chordCapo":21}]"""
            )
        )
    }

    @Test
    fun songAndChordMessagesCarryTheExactSongIdAndStyle() {
        assertJson(
            """{"command":"DISPLAY_SONG","params":{"songId":"0012a","style":"REMOTE_DEFAULT","lyrics":"First line\nChorus","lyricsShort":"Chorus"}}""",
            NearbyMessageCodec.encode(
                NetworkCommand.DISPLAY_SONG,
                NearbyMessageCodec.displayParams(DisplayStyle.REMOTE_DEFAULT, "0012a", "First line\nChorus", "Chorus")
            )
        )
        assertJson(
            """{"command":"DISPLAY_CHORDS","params":{"songId":"0012a","style":"REMOTE_DEFAULT"}}""",
            NearbyMessageCodec.encode(
                NetworkCommand.DISPLAY_CHORDS,
                NearbyMessageCodec.displayParams(DisplayStyle.REMOTE_DEFAULT, "0012a")
            )
        )
    }

    @Test
    fun lyricPagePreservesNewlinesAndAccentsWithoutRequiringASongId() {
        val params = NearbyMessageCodec.displayParams(
            DisplayStyle.REMOTE_DEFAULT, lyrics = "Überm Fluss\nSing \"leise\""
        )

        assertJson(
            """{"command":"DISPLAY_LYRICS","params":{"style":"REMOTE_DEFAULT","lyrics":"Überm Fluss\nSing \"leise\""}}""",
            NearbyMessageCodec.encode(NetworkCommand.DISPLAY_LYRICS, params)
        )
    }

    @Test
    fun blankDisplayAndDisconnectKeepTheirControlMessageShapes() {
        assertJson(
            """{"command":"DISPLAY_TEXT","params":{"style":"REMOTE_BLACK"}}""",
            NearbyMessageCodec.encode(
                NetworkCommand.DISPLAY_TEXT, NearbyMessageCodec.displayParams(DisplayStyle.REMOTE_BLACK)
            )
        )
        assertJson(
            """{"command":"CLIENT_DISCONNECT","params":{}}""",
            NearbyMessageCodec.encode(NetworkCommand.CLIENT_DISCONNECT, emptyMap())
        )
    }

    @Test
    fun favoriteListUsesStringsForSortFlagAndEntryJson() {
        val entries = """[{"songId":"0012a","position":0,"customTitle":"Auftakt"}]"""

        assertJson(
            """{"command":"SHARE_FAVORITE_LIST","params":{"name":"Probe","songIds":"0012a,Y001","sorted":"true","entries":"[{\"songId\":\"0012a\",\"position\":0,\"customTitle\":\"Auftakt\"}]"}}""",
            NearbyMessageCodec.encode(
                NetworkCommand.SHARE_FAVORITE_LIST,
                NearbyMessageCodec.favoriteListParams("Probe", "0012a,Y001", true, entries)
            )
        )
        assertJson(
            """{"command":"SHARE_FAVORITE_LIST","params":{"name":"Probe","songIds":"0012a,Y001","sorted":"false"}}""",
            NearbyMessageCodec.encode(
                NetworkCommand.SHARE_FAVORITE_LIST,
                NearbyMessageCodec.favoriteListParams("Probe", "0012a,Y001", false, " ")
            )
        )
    }

    @Test
    fun decoderAcceptsExistingTextAndFavoriteListPayloadsWithOptionalFieldsMissing() {
        assertEquals(
            Message("DISPLAY_TEXT", mapOf("style" to "REMOTE_DEFAULT", "lyrics" to "Grüße\nHallo")),
            NearbyMessageCodec.decode(
                """{"command":"DISPLAY_TEXT","params":{"style":"REMOTE_DEFAULT","lyrics":"Grüße\nHallo"}}"""
            )
        )
        assertEquals(
            Message("SHARE_FAVORITE_LIST", mapOf("name" to "Probe", "songIds" to "0012a,Y001")),
            NearbyMessageCodec.decode(
                """{"command":"SHARE_FAVORITE_LIST","params":{"name":"Probe","songIds":"0012a,Y001"}}"""
            )
        )
    }

    private fun assertJson(expected: String, actual: String) {
        assertEquals(JsonParser.parseString(expected), JsonParser.parseString(actual))
    }
}
