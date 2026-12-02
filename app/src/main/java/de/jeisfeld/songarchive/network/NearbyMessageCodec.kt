package de.jeisfeld.songarchive.network

import com.google.gson.Gson
import com.google.android.gms.nearby.connection.ConnectionsClient

internal const val EXTRA_CHORD_MARKUP = "CHORD_MARKUP"
internal const val EXTRA_CHORD_TRANSPOSITION = "CHORD_TRANSPOSITION"

internal object NearbyMessageCodec {
    private val gson = Gson()
    const val CHORD_MARKUP = "chordmarkup"
    private const val CHORD_TRANSPOSITION = "chordTransposition"

    fun displayParams(
        style: DisplayStyle,
        songId: String? = null,
        lyrics: String? = null,
        lyricsShort: String? = null,
        chordMarkup: String? = null,
        chordTransposition: Int = 0
    ): Map<String, String?> = mapOf(
        "songId" to songId,
        "style" to style.toString(),
        "lyrics" to lyrics,
        "lyricsShort" to lyricsShort,
        CHORD_MARKUP to chordMarkup?.takeIf { it.isNotBlank() },
        CHORD_TRANSPOSITION to chordTransposition.takeIf { it != 0 }?.toString()
    )

    fun chordTransposition(params: Map<String, String>): Int =
        params[CHORD_TRANSPOSITION]?.toIntOrNull()?.takeIf { it in -5..6 } ?: 0

    fun favoriteListParams(name: String, songIds: String, sorted: Boolean, entries: String?): Map<String, String> =
        buildMap {
            put("name", name)
            put("songIds", songIds)
            put("sorted", sorted.toString())
            entries?.takeIf { it.isNotBlank() }?.let { put("entries", it) }
        }

    fun encode(command: NetworkCommand, params: Map<String, String?>): String =
        gson.toJson(Message(command.name, params.filterValues { it != null }.mapValues { it.value!! }))

    fun encodePayload(command: NetworkCommand, params: Map<String, String?>): ByteArray? {
        fun encodeIfFits(fields: Map<String, String?>): ByteArray? =
            encode(command, fields).toByteArray(Charsets.UTF_8)
                .takeIf { it.size <= ConnectionsClient.MAX_BYTES_DATA_SIZE }

        encodeIfFits(params)?.let { return it }
        // Keep the transposition for the local sheet if the shared markup is too large.
        if (params[CHORD_MARKUP] != null) {
            encodeIfFits(params - CHORD_MARKUP)?.let { return it }
        }
        if (params[CHORD_TRANSPOSITION] != null) {
            return encodeIfFits(params - CHORD_MARKUP - CHORD_TRANSPOSITION)
        }
        return null
    }

    fun decode(json: String): Message = gson.fromJson(json, Message::class.java)
}
