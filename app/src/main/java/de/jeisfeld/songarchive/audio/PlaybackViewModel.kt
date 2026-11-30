package de.jeisfeld.songarchive.audio

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import de.jeisfeld.songarchive.db.Song
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

object PlaybackViewModel : ViewModel() {
    private val _currentlyPlayingSong = MutableStateFlow<Song?>(null)
    val currentlyPlayingSong = _currentlyPlayingSong.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying = _isPlaying.asStateFlow()

    private val _currentProgress = MutableStateFlow(0L)
    val currentProgress = _currentProgress.asStateFlow()

    private val _totalDuration = MutableStateFlow(0L)
    val totalDuration = _totalDuration.asStateFlow()

    private val _currentMp3Id = MutableStateFlow(0)
    val currentMp3Id = _currentMp3Id.asStateFlow()

    fun updatePlaybackState(song: Song?, isPlaying: Boolean, progress: Long, duration: Long) {
        _currentlyPlayingSong.update { song }
        _isPlaying.update { isPlaying }
        _currentProgress.update { progress }
        _totalDuration.update { duration }
    }

    fun toggleIsPlaying () {
        _isPlaying.update { !_isPlaying.value }
    }

    fun setProgress(progress: Long) {
        _currentProgress.update { progress }
    }

    fun selectTrack(index: Int) {
        _currentMp3Id.value = index
    }
}

fun isInternetAvailable(context: Context): Boolean {
    val connectivityManager =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    val network = connectivityManager.activeNetwork ?: return false
    val capabilities = connectivityManager.getNetworkCapabilities(network) ?: return false
    return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
}
@Composable
internal fun rememberAudioOnline(): Boolean {
    val context = LocalContext.current
    val online = produceState(isInternetAvailable(context), context) {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onLost(network: Network) {
                value = false
            }

            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                value = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            }
        }
        connectivity.registerDefaultNetworkCallback(callback)
        awaitDispose { connectivity.unregisterNetworkCallback(callback) }
    }
    return online.value
}
