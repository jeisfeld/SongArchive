package de.jeisfeld.songarchive.network

enum class DefaultNetworkConnection(val id: Int, val clientMode: ClientMode = ClientMode.LYRICS_BS) {
    NONE(0),
    SERVER(1),
    CLIENT_LYRICS_BS(2),
    CLIENT_LYRICS_BW(3, ClientMode.LYRICS_BW),
    CLIENT_LYRICS_WB(4, ClientMode.LYRICS_WB),
    CLIENT_CHORDS(5, ClientMode.CHORDS),
    CLIENT_CHORDS_NO_CAPO(6, ClientMode.CHORDS_NO_CAPO),
    CLIENT_LYRICS_DEFAULT(7, ClientMode.LYRICS_DEFAULT);

    companion object {
        fun fromId(id: Int): DefaultNetworkConnection {
            return entries.find { it.id == id } ?: NONE
        }
    }
}
