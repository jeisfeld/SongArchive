package de.jeisfeld.songarchive.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

@Entity(
    tableName = "favorite_list_song",
    primaryKeys = ["listId", "songId"],
    foreignKeys = [
        ForeignKey(entity = FavoriteList::class, parentColumns = ["id"], childColumns = ["listId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = Song::class, parentColumns = ["id"], childColumns = ["songId"], onDelete = ForeignKey.CASCADE)
    ],
    indices = [Index(value = ["listId"]), Index(value = ["songId"])]
)
data class FavoriteListSong(
    val listId: Int,
    val songId: String,
    val position: Int = 0,
    val customTitle: String? = null,
    @ColumnInfo(defaultValue = "0") val chordTransposition: Int = 0,
    val chordCapo: Int? = null
)
