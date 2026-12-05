package de.jeisfeld.songarchive.network

import androidx.annotation.StringRes
import de.jeisfeld.songarchive.R

enum class DefaultNetworkConnection(
    val id: Int,
    @StringRes val label: Int,
    val clientMode: ClientMode = ClientMode.LYRICS_BS
) {
    // The settings dialog follows declaration order. The database stores the explicit IDs.
    NONE(0, R.string.network_none),
    SERVER(1, R.string.network_server),
    CLIENT_LYRICS_DEFAULT(7, R.string.lyrics_default, ClientMode.LYRICS_DEFAULT),
    CLIENT_LYRICS_BS(2, R.string.lyrics_black_sepia),
    CLIENT_LYRICS_BW(3, R.string.lyrics_black_white, ClientMode.LYRICS_BW),
    CLIENT_LYRICS_WB(4, R.string.lyrics_white_black, ClientMode.LYRICS_WB),
    CLIENT_CHORDS(5, R.string.network_chords, ClientMode.CHORDS),
    CLIENT_CHORDS_NO_CAPO(6, R.string.chords_no_capo, ClientMode.CHORDS_NO_CAPO);

    companion object {
        fun fromId(id: Int): DefaultNetworkConnection {
            return entries.find { it.id == id } ?: NONE
        }
    }
}
