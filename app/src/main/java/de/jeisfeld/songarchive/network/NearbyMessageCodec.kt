package de.jeisfeld.songarchive.network

import android.content.Intent
import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.JsonParser
import com.google.android.gms.nearby.connection.ConnectionsClient
import de.jeisfeld.songarchive.CHORD_CAPO_RANGE
import de.jeisfeld.songarchive.CHORD_TRANSPOSITION_RANGE
import de.jeisfeld.songarchive.db.FavoriteListEntryInput
import de.jeisfeld.songarchive.db.FavoriteListSong

internal const val EXTRA_CHORD_MARKUP = "CHORD_MARKUP"
internal const val EXTRA_CHORD_TRANSPOSITION = "CHORD_TRANSPOSITION"
internal const val EXTRA_CHORD_CAPO = "CHORD_CAPO"
internal const val EXTRA_TRANSPOSE_CAPO = "TRANSPOSE_CAPO"

internal fun Intent.chordCapoExtra(): Int? =
    getIntExtra(EXTRA_CHORD_CAPO, -1).takeIf { it in CHORD_CAPO_RANGE }

internal object NearbyMessageCodec {
    private val gson = Gson()
    const val CHORD_MARKUP = "chordmarkup"
    private const val CHORD_TRANSPOSITION = "chordTransposition"
    private const val CHORD_CAPO = "chordCapo"

    fun displayParams(
        style: DisplayStyle,
        songId: String? = null,
        lyrics: String? = null,
        lyricsShort: String? = null,
        chordMarkup: String? = null,
        chordTransposition: Int = 0,
        chordCapo: Int? = null
    ): Map<String, String?> = mapOf(
        "songId" to songId,
        "style" to style.toString(),
        "lyrics" to lyrics,
        "lyricsShort" to lyricsShort,
        CHORD_MARKUP to chordMarkup?.takeIf { it.isNotBlank() },
        CHORD_TRANSPOSITION to chordTransposition.takeIf { it != 0 }?.toString(),
        CHORD_CAPO to chordCapo?.takeIf { it in CHORD_CAPO_RANGE }?.toString()
    )

    fun chordTransposition(params: Map<String, String>): Int =
        params[CHORD_TRANSPOSITION]?.toIntOrNull()?.takeIf { it in CHORD_TRANSPOSITION_RANGE } ?: 0

    fun chordCapo(params: Map<String, String>): Int? =
        params[CHORD_CAPO]?.toIntOrNull()?.takeIf { it in CHORD_CAPO_RANGE }

    fun favoriteListParams(name: String, songIds: String, sorted: Boolean, entries: String?): Map<String, String> =
        buildMap {
            put("name", name)
            put("songIds", songIds)
            put("sorted", sorted.toString())
            entries?.takeIf { it.isNotBlank() }?.let { put("entries", it) }
        }

    fun encodeFavoriteEntries(entries: List<FavoriteListSong>): String =
        gson.toJson(entries.sortedBy { it.position }.map { entry ->
            buildMap<String, Any> {
                put("songId", entry.songId)
                put("position", entry.position)
                entry.customTitle?.let { put("customTitle", it) }
                if (entry.chordTransposition != 0) put(CHORD_TRANSPOSITION, entry.chordTransposition)
                entry.chordCapo?.let { put(CHORD_CAPO, it) }
            }
        })

    fun decodeFavoriteEntries(json: String?): List<FavoriteListEntryInput>? {
        if (json.isNullOrBlank()) return null
        val parsed = try {
            JsonParser.parseString(json)
        } catch (_: JsonParseException) {
            return null
        }
        if (!parsed.isJsonArray) return null
        return parsed.asJsonArray.mapIndexedNotNull { index, element ->
            val entry = element as? JsonObject ?: return@mapIndexedNotNull null
            fun field(key: String) = entry.getAsJsonPrimitiveOrNull(key)?.asString
            val songId = field("songId")?.takeIf { it.isNotBlank() } ?: return@mapIndexedNotNull null
            FavoriteListEntryInput(
                songId = songId,
                position = field("position")?.toIntOrNull() ?: index,
                customTitle = field("customTitle")?.takeIf { it.isNotBlank() },
                chordTransposition = field(CHORD_TRANSPOSITION)?.toIntOrNull()
                    ?.takeIf { it in CHORD_TRANSPOSITION_RANGE } ?: 0,
                chordCapo = field(CHORD_CAPO)?.toIntOrNull()?.takeIf { it in CHORD_CAPO_RANGE }
            )
        }.sortedBy { it.position }
    }

    private fun JsonObject.getAsJsonPrimitiveOrNull(key: String) =
        get(key)?.takeIf { it.isJsonPrimitive }?.asJsonPrimitive

    fun encode(command: NetworkCommand, params: Map<String, String?>): String =
        gson.toJson(Message(command.name, params.filterValues { it != null }.mapValues { it.value!! }))

    fun encodePayload(command: NetworkCommand, params: Map<String, String?>): ByteArray? {
        fun encodeIfFits(fields: Map<String, String?>): ByteArray? =
            encode(command, fields).toByteArray(Charsets.UTF_8)
                .takeIf { it.size <= ConnectionsClient.MAX_BYTES_DATA_SIZE }

        encodeIfFits(params)?.let { return it }
        // Keep the chord settings for the local sheet if the shared markup is too large.
        if (params[CHORD_MARKUP] != null) {
            encodeIfFits(params - CHORD_MARKUP)?.let { return it }
        }
        if (params[CHORD_CAPO] != null) {
            encodeIfFits(params - CHORD_MARKUP - CHORD_CAPO)?.let { return it }
        }
        if (params[CHORD_TRANSPOSITION] != null) {
            return encodeIfFits(params - CHORD_MARKUP - CHORD_CAPO - CHORD_TRANSPOSITION)
        }
        return null
    }

    fun decode(json: String): Message = gson.fromJson(json, Message::class.java)
}
