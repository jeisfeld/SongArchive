package de.jeisfeld.songarchive.ui.favoritelists

import de.jeisfeld.songarchive.db.FavoriteList
import de.jeisfeld.songarchive.db.FavoriteListEntryInput
import de.jeisfeld.songarchive.db.FavoriteListSong
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class FavoriteListLinkTest {
    @Test
    fun linkPreservesListMetadataAndNeverMapsAnotherDevicesLocalId() {
        val name = "Lieder für Zürich & Freunde"
        val link = requireNotNull(FavoriteListLink.create(FavoriteList(name = name, isSorted = true), listOf(
            FavoriteListSong(3, "0012a", position = 8, customTitle = "Morgen <leise>", chordTransposition = -1, chordCapo = 0),
            FavoriteListSong(3, "Y001", position = 3),
            FavoriteListSong(3, "0010", position = 1),
            FavoriteListSong(3, "X002", position = 9, chordCapo = 20)
        )))
        assertTrue(link.startsWith("https://heilsame-lieder.de/#favorites="))
        assertEquals(FavoriteListImportData(name, true, listOf(
            FavoriteListEntryInput("0010", 0),
            FavoriteListEntryInput("0012a", 2, "Morgen <leise>", -1, 0),
            FavoriteListEntryInput("X002", 3, chordCapo = 20)
        ), listOf("Y001")), FavoriteListLink.decode(link.substringAfter("#favorites=")))
    }

    @Test
    fun acceptsEmptySnapshotAndRejectsBadVersionsEntriesAndOversizeLinks() {
        assertEquals(FavoriteListImportData("Rehearsal", false, emptyList()),
            decode("""{"v":1,"name":"Rehearsal","ordered":false,"entries":[]}"""))
        assertNull(decode("""{"v":2,"name":"Rehearsal","ordered":false,"entries":[]}"""))
        for (invalidRows in listOf("""[["*"], ["0010"]]""", """[["0010"], ["0010"]]""", """[["0010", null, -1, 21]]""")) {
            assertNull(decode("""{"v":1,"name":"Rehearsal","ordered":true,"entries":$invalidRows}"""))
        }
        assertNull(FavoriteListLink.decode("not!base64"))
        assertNull(FavoriteListLink.create(FavoriteList(name = "a".repeat(32_001)), emptyList()))
    }

    private fun decode(json: String) = FavoriteListLink.decode(
        Base64.getUrlEncoder().withoutPadding().encodeToString(json.toByteArray())
    )
}
