package de.jeisfeld.songarchive.ui.favoritelists

import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonParseException
import com.google.gson.JsonParser
import de.jeisfeld.songarchive.CHORD_CAPO_RANGE
import de.jeisfeld.songarchive.CHORD_TRANSPOSITION_RANGE
import de.jeisfeld.songarchive.db.FavoriteList
import de.jeisfeld.songarchive.db.FavoriteListEntryInput
import de.jeisfeld.songarchive.db.FavoriteListSong
import java.nio.charset.CharacterCodingException
import java.util.Base64

internal data class FavoriteListImportData(
    val name: String,
    val ordered: Boolean,
    val entries: List<FavoriteListEntryInput>,
    val unavailableIds: List<String> = emptyList()
)

internal object FavoriteListLink {
    private const val webPrefix = "https://heilsame-lieder.de/#favorites="
    private const val maxTokenLength = 32_000
    private val tokenPattern = Regex("[A-Za-z0-9_-]+")
    private val songIdPattern = Regex("(?:[X0-9][0-9]{3}[A-Za-z]?|Y[0-9]{3,})")
    private val gson = Gson()

    fun create(list: FavoriteList, entries: List<FavoriteListSong>): String? {
        val payload = mapOf(
            "v" to 1,
            "name" to list.name,
            "ordered" to list.isSorted,
            "entries" to entries.sortedBy { it.position }.map { entry ->
                listOf(entry.songId, entry.customTitle, entry.chordTransposition.takeIf { it != 0 }, entry.chordCapo)
                    .dropLastWhile { it == null }
            }
        )
        val token = Base64.getUrlEncoder().withoutPadding().encodeToString(gson.toJson(payload).toByteArray())
        return (webPrefix + token).takeIf { token.length <= maxTokenLength }
    }

    fun decode(token: String?): FavoriteListImportData? {
        if (token == null || token.length > maxTokenLength || !tokenPattern.matches(token)) return null
        val root = try {
            val json = Base64.getUrlDecoder().decode(token).decodeToString(throwOnInvalidSequence = true)
            JsonParser.parseString(json).takeIf { it.isJsonObject }?.asJsonObject
        } catch (_: IllegalArgumentException) {
            return null
        } catch (_: CharacterCodingException) {
            return null
        } catch (_: JsonParseException) {
            return null
        } ?: return null
        if (root.get("v").intValue() != 1) return null
        val name = root.get("name").stringValue()?.takeIf(String::isNotBlank) ?: return null
        val ordered = root.get("ordered")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }?.asBoolean ?: return null
        val rows = root.get("entries")?.takeIf { it.isJsonArray }?.asJsonArray ?: return null
        val ids = mutableSetOf<String>()
        val entries = rows.mapIndexed { index, row ->
            val fields = row.takeIf { it.isJsonArray }?.asJsonArray?.toList() ?: return null
            if (fields.size !in 1..4) return null
            val id = fields[0].stringValue()?.takeIf { songIdPattern.matches(it) && ids.add(it) } ?: return null
            val title = fields.getOrNull(1)?.takeUnless { it.isJsonNull }
            val transpose = fields.getOrNull(2)?.takeUnless { it.isJsonNull }
            val capo = fields.getOrNull(3)?.takeUnless { it.isJsonNull }
            FavoriteListEntryInput(
                id, index,
                if (title == null) null else title.stringValue() ?: return null,
                if (transpose == null) 0 else transpose.intValue()?.takeIf { it in CHORD_TRANSPOSITION_RANGE } ?: return null,
                if (capo == null) null else capo.intValue()?.takeIf { it in CHORD_CAPO_RANGE } ?: return null
            )
        }
        // Local IDs are allocated independently on each device.
        val (local, shareable) = entries.partition { it.songId.startsWith('Y') }
        return FavoriteListImportData(name, ordered, shareable, local.map { it.songId })
    }

    private fun JsonElement?.stringValue(): String? =
        this?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString

    private fun JsonElement?.intValue(): Int? =
        this?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asString?.toIntOrNull()
}
