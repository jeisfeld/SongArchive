package de.jeisfeld.songarchive.network

import org.junit.Assert.assertEquals
import org.junit.Test

class DefaultNetworkConnectionTest {
    @Test
    fun storedConnectionIdsKeepTheirMeaningAfterReordering() {
        val connectionsById = listOf(
            DefaultNetworkConnection.NONE,
            DefaultNetworkConnection.SERVER,
            DefaultNetworkConnection.CLIENT_LYRICS_BS,
            DefaultNetworkConnection.CLIENT_LYRICS_BW,
            DefaultNetworkConnection.CLIENT_LYRICS_WB,
            DefaultNetworkConnection.CLIENT_CHORDS,
            DefaultNetworkConnection.CLIENT_CHORDS_NO_CAPO,
            DefaultNetworkConnection.CLIENT_LYRICS_DEFAULT
        )
        assertEquals(connectionsById, connectionsById.indices.map(DefaultNetworkConnection::fromId))
    }

    @Test
    fun defaultLyricsAppearsBeforeTheFixedLyricsPresets() {
        assertEquals(listOf(0, 1, 7, 2, 3, 4, 5, 6), DefaultNetworkConnection.entries.map { it.id })
    }
}
