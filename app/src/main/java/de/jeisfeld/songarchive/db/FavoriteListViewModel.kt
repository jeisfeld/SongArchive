package de.jeisfeld.songarchive.db

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class FavoriteListEntryInput(
    val songId: String,
    val position: Int,
    val customTitle: String? = null,
    val chordTransposition: Int = 0,
    val chordCapo: Int? = null
)

class FavoriteListViewModel(application: Application) : AndroidViewModel(application) {
    private val database = AppDatabase.getDatabase(application)
    private val dao = database.favoriteListDao()
    private val songDao = database.songDao()

    val lists: StateFlow<List<FavoriteList>> = dao.getAll().stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = emptyList()
    )

    fun addList(name: String, sorted: Boolean = false) {
        viewModelScope.launch {
            val maxPosition = dao.getMaxListPosition()
            dao.insert(FavoriteList(name = name, isSorted = sorted, position = maxPosition + 1))
        }
    }

    suspend fun addListWithEntries(name: String, entries: List<FavoriteListEntryInput>, sorted: Boolean): List<String> =
        database.withTransaction {
            val maxPosition = dao.getMaxListPosition()
            val listId = dao.insert(FavoriteList(name = name, isSorted = sorted, position = maxPosition + 1)).toInt()
            insertAvailableEntries(listId, entries)
        }

    suspend fun getListByName(name: String): FavoriteList? {
        return dao.getByName(name)
    }

    suspend fun overwriteListWithEntries(listId: Int, sorted: Boolean, entries: List<FavoriteListEntryInput>): List<String> =
        database.withTransaction {
            val existing = dao.getById(listId) ?: return@withTransaction emptyList()
            dao.update(existing.copy(isSorted = sorted))
            dao.deleteAllSongsFromList(listId)
            insertAvailableEntries(listId, entries)
        }

    private suspend fun insertAvailableEntries(listId: Int, entries: List<FavoriteListEntryInput>): List<String> {
        val missing = mutableListOf<String>()
        val validEntries = mutableListOf<FavoriteListSong>()
        entries.sortedBy { it.position }.forEach { entry ->
            if (songDao.getSongById(entry.songId) != null) {
                validEntries.add(
                    FavoriteListSong(listId, entry.songId, entry.position, entry.customTitle, entry.chordTransposition, entry.chordCapo)
                )
            } else {
                missing.add(entry.songId)
            }
        }
        dao.insertSongs(validEntries)
        return missing
    }

    fun rename(list: FavoriteList, newName: String, sorted: Boolean = list.isSorted) {
        viewModelScope.launch { dao.update(list.copy(name = newName, isSorted = sorted)) }
    }

    fun delete(list: FavoriteList) {
        viewModelScope.launch { dao.delete(list) }
    }

    fun updateSongLists(songId: String, addIds: List<Int>, removeIds: List<Int>) {
        viewModelScope.launch {
            removeIds.forEach { id ->
                dao.deleteSongFromList(id, songId)
            }
            addIds.forEach { id ->
                val max = dao.getMaxPosition(id)
                dao.insertSong(FavoriteListSong(id, songId, max + 1))
            }
        }
    }

    suspend fun addSongToList(listId: Int, songId: String) {
        val max = dao.getMaxPosition(listId)
        dao.insertSong(FavoriteListSong(listId, songId, max + 1))
    }

    fun removeSongFromList(listId: Int, songId: String) {
        viewModelScope.launch {
            dao.deleteSongFromList(listId, songId)
        }
    }

    suspend fun getSongsForList(listId: Int): List<Song> {
        return songDao.getSongsForList(listId)
    }

    suspend fun getListsForSong(songId: String): List<Int> {
        return dao.getListsForSong(songId)
    }

    suspend fun getSongEntries(listId: Int): List<FavoriteListSongWithSong> {
        return dao.getSongEntries(listId)
    }

    suspend fun getList(listId: Int): FavoriteList? {
        return dao.getById(listId)
    }

    fun updatePositions(listId: Int, orderedSongIds: List<String>) {
        viewModelScope.launch {
            database.withTransaction {
                orderedSongIds.forEachIndexed { index, songId ->
                    dao.updatePosition(listId, songId, index)
                }
            }
        }
    }

    fun updateListPositions(orderedListIds: List<Int>) {
        viewModelScope.launch {
            database.withTransaction {
                orderedListIds.forEachIndexed { index, listId ->
                    dao.updateListPosition(listId, index)
                }
            }
        }
    }

    fun updateCustomTitle(listId: Int, songId: String, customTitle: String?) {
        viewModelScope.launch { dao.updateCustomTitle(listId, songId, customTitle?.takeIf { it.isNotBlank() }) }
    }
}
