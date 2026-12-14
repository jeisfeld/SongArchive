package de.jeisfeld.songarchive.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "app_metadata")
data class AppMetadata(
    @PrimaryKey val id: Int = 1,  // Always only one row
    val numberOfTabs: Int,
    val chordsZipSize: Long = 0, // Retained for compatibility with existing Room databases.
    val language: String = "system",
    val defaultNetworkConnection: Int = 0,
    val chordMarkupRevision: String? = null,
    val chordFallbackRevision: String? = null,
    val audioConfigRevision: String? = null,
    val privateCatalog: Boolean = false
)