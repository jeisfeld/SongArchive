package de.jeisfeld.songarchive.network

import com.google.gson.Gson
import com.google.android.gms.nearby.connection.ConnectionsClient

internal const val EXTRA_CHORD_MARKUP = "CHORD_MARKUP"

internal object NearbyMessageCodec {
    private val gson = Gson()
    const val CHORD_MARKUP = "chordmarkup"

    fun displayParams(
        style: DisplayStyle,
        songId: String? = null,
        lyrics: String? = null,
        lyricsShort: String? = null,
        chordMarkup: String? = null
    ): Map<String, String?> = mapOf(
        "songId" to songId,
        "style" to style.toString(),
        "lyrics" to lyrics,
        "lyricsShort" to lyricsShort,
        CHORD_MARKUP to chordMarkup?.takeIf { it.isNotBlank() }
    )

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
        val bytes = encode(command, params).toByteArray(Charsets.UTF_8)
        if (bytes.size <= ConnectionsClient.MAX_BYTES_DATA_SIZE) return bytes
        if (params[CHORD_MARKUP] == null) return null
        // Keep the existing song command usable when the optional sheet exceeds the transport limit.
        return encode(command, params - CHORD_MARKUP).toByteArray(Charsets.UTF_8)
            .takeIf { it.size <= ConnectionsClient.MAX_BYTES_DATA_SIZE }
    }

    fun decode(json: String): Message = gson.fromJson(json, Message::class.java)
}
