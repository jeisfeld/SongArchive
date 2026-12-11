package de.jeisfeld.songarchive.audio

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import de.jeisfeld.songarchive.db.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

internal data class OfflineAudioSettings(
    val enabled: Boolean,
    val wifiOnly: Boolean,
    val generation: Long
)

internal enum class AudioSyncStatus { IDLE, QUEUED, RUNNING, RETRYING, DELETING, DELETE_FAILED }

internal data class AudioSyncProgress(
    val status: AudioSyncStatus = AudioSyncStatus.IDLE,
    val checked: Int = 0,
    val total: Int = 0
)

internal class OfflineAudio private constructor(private val context: Context) {
    private val preferences = context.getSharedPreferences("offline_audio", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val workManager by lazy { WorkManager.getInstance(context) }
    private val lock = Any()
    val workerMutex = Mutex()
    internal val directory = File(context.noBackupFilesDir, "offline_audio")

    private val _settings = MutableStateFlow(
        OfflineAudioSettings(
            preferences.getBoolean("enabled", false),
            preferences.getBoolean("wifiOnly", true),
            preferences.getLong(GENERATION, 0)
        )
    )
    val settings = _settings.asStateFlow()

    private val _downloads = MutableStateFlow<Map<String, Long>>(emptyMap())
    val downloads = _downloads.asStateFlow()

    private val _progress = MutableStateFlow(AudioSyncProgress())
    val progress = _progress.asStateFlow()

    private val _lastSync = MutableStateFlow(preferences.getLong("lastSync", 0))
    val lastSync = _lastSync.asStateFlow()

    init {
        scope.launch {
            synchronized(lock) {
                refreshDownloads()
                val current = _settings.value
                schedulePeriodic(current)
                if (preferences.getBoolean("deletePending", false)) {
                    deleteFiles()
                } else if (current.enabled && _lastSync.value == 0L) {
                    enqueue(current, ExistingWorkPolicy.KEEP)
                }
            }
        }
    }

    fun configure(enabled: Boolean = settings.value.enabled, wifiOnly: Boolean = settings.value.wifiOnly) {
        synchronized(lock) {
            if (progress.value.status == AudioSyncStatus.DELETING) return
            val previous = settings.value
            if (previous.enabled == enabled && previous.wifiOnly == wifiOnly) return
            changeSettings(enabled, wifiOnly)
        }
    }

    private fun changeSettings(enabled: Boolean, wifiOnly: Boolean, deletePending: Boolean = false) {
        val next = OfflineAudioSettings(enabled, wifiOnly, settings.value.generation + 1)
        preferences.edit()
            .putBoolean("enabled", enabled)
            .putBoolean("wifiOnly", wifiOnly)
            .putLong(GENERATION, next.generation)
            .putBoolean("deletePending", deletePending)
            .apply()
        _settings.value = next
        _progress.value = AudioSyncProgress()
        schedulePeriodic(next)
        if (enabled) {
            enqueue(next, ExistingWorkPolicy.REPLACE)
        } else {
            workManager.cancelUniqueWork(IMMEDIATE_WORK)
        }
    }

    fun syncNow() {
        synchronized(lock) {
            if (settings.value.enabled) enqueue(settings.value, ExistingWorkPolicy.REPLACE)
        }
    }

    fun syncAfterSongUpdate() {
        synchronized(lock) {
            val current = settings.value
            if (!current.enabled) return
            val connectivity = context.getSystemService(ConnectivityManager::class.java)
            val network = connectivity.activeNetwork ?: return
            val capabilities = connectivity.getNetworkCapabilities(network) ?: return
            if (!capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return
            if (current.wifiOnly && !capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return
            enqueue(current, ExistingWorkPolicy.REPLACE)
        }
    }

    private fun schedulePeriodic(current: OfflineAudioSettings) {
        if (!current.enabled) {
            workManager.cancelUniqueWork(PERIODIC_WORK)
            return
        }
        val request = PeriodicWorkRequestBuilder<AudioSyncWorker>(6, TimeUnit.HOURS)
            .setInitialDelay(6, TimeUnit.HOURS)
            .setConstraints(constraints(current.wifiOnly))
            .setInputData(workDataOf(GENERATION to current.generation))
            .build()
        workManager.enqueueUniquePeriodicWork(PERIODIC_WORK, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    private fun enqueue(current: OfflineAudioSettings, policy: ExistingWorkPolicy) {
        if (progress.value.status != AudioSyncStatus.RUNNING) {
            _progress.value = AudioSyncProgress(AudioSyncStatus.QUEUED)
        }
        val request = OneTimeWorkRequestBuilder<AudioSyncWorker>()
            .setConstraints(constraints(current.wifiOnly))
            .setInputData(workDataOf(GENERATION to current.generation))
            .build()
        workManager.enqueueUniqueWork(IMMEDIATE_WORK, policy, request)
    }

    private fun constraints(wifiOnly: Boolean): Constraints {
        val builder = Constraints.Builder()
        if (wifiOnly && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val wifi = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .build()
            builder.setRequiredNetworkRequest(wifi, NetworkType.CONNECTED)
        } else {
            builder.setRequiredNetworkType(NetworkType.CONNECTED)
        }
        return builder.build()
    }

    fun deleteDownloads() {
        synchronized(lock) {
            if (progress.value.status == AudioSyncStatus.DELETING) return
            changeSettings(enabled = false, wifiOnly = settings.value.wifiOnly, deletePending = true)
            _progress.value = AudioSyncProgress(AudioSyncStatus.DELETING)
        }
        scope.launch { synchronized(lock) { deleteFiles() } }
    }

    private fun deleteFiles() {
        // Persist the disabled state and pending deletion before removing any recordings.
        val saved = preferences.edit().putBoolean("deletePending", true).commit()
        val deleted = saved && directory.deleteRecursively()
        refreshDownloads()
        if (deleted) {
            preferences.edit().remove("deletePending").remove("lastSync").apply()
            _lastSync.value = 0L
        }
        _progress.value = AudioSyncProgress(
            if (deleted) AudioSyncStatus.IDLE else AudioSyncStatus.DELETE_FAILED
        )
    }

    private fun refreshDownloads() {
        _downloads.value = directory.listFiles().orEmpty()
            .filter { it.name.endsWith(".mp3") && it.isFile && it.length() > 0 }
            .associate { it.nameWithoutExtension to it.length() }
    }

    fun localFile(filename: String): File? =
        targetFile(filename).takeIf { it.isFile && it.length() > 0 }

    fun targetFile(filename: String): File = File(directory, "${audioKey(filename)}.mp3")

    fun isCurrent(generation: Long): Boolean =
        settings.value.let { it.enabled && it.generation == generation }

    fun publish(generation: Long, source: File, target: File, modifiedMillis: Long): Boolean =
        synchronized(lock) {
            if (!isCurrent(generation)) return false
            installAudioFile(source, target, modifiedMillis)
            _downloads.value += target.nameWithoutExtension to target.length()
            true
        }

    fun prune(generation: Long, filenames: List<String>) {
        synchronized(lock) {
            if (!isCurrent(generation)) return
            try {
                pruneAudioFiles(directory, filenames)
            } finally {
                refreshDownloads()
            }
        }
    }

    fun report(generation: Long, status: AudioSyncStatus, checked: Int = 0, total: Int = 0) {
        synchronized(lock) {
            if (isCurrent(generation)) _progress.value = AudioSyncProgress(status, checked, total)
        }
    }

    fun clearRunningProgress(generation: Long) {
        synchronized(lock) {
            if (isCurrent(generation) && progress.value.status == AudioSyncStatus.RUNNING) {
                _progress.value = AudioSyncProgress(AudioSyncStatus.QUEUED)
            }
        }
    }

    fun complete(generation: Long) {
        synchronized(lock) {
            if (!isCurrent(generation)) return
            val now = System.currentTimeMillis()
            preferences.edit().putLong("lastSync", now).apply()
            _lastSync.value = now
            _progress.value = AudioSyncProgress()
        }
    }

    companion object {
        const val GENERATION = "generation"
        private const val IMMEDIATE_WORK = "audio-sync-now"
        private const val PERIODIC_WORK = "audio-sync-periodic"

        @Volatile private var instance: OfflineAudio? = null

        fun get(context: Context): OfflineAudio = instance ?: synchronized(this) {
            instance ?: OfflineAudio(context.applicationContext).also { instance = it }
        }
    }
}

private val downloadedAudioName = Regex("[0-9a-f]{64}\\.mp3")

internal fun pruneAudioFiles(directory: File, filenames: List<String>) {
    val retainedNames = filenames.mapTo(hashSetOf()) { "${audioKey(it)}.mp3" }
    val localFiles = directory.listFiles() ?: throw IOException("Could not list downloaded audio")
    var failed = false
    for (file in localFiles) {
        if (downloadedAudioName.matches(file.name) && file.name !in retainedNames && file.isFile) {
            if (!file.delete() && file.exists()) failed = true
        }
    }
    if (failed) throw IOException("Could not remove unused audio")
}

internal fun installAudioFile(source: File, target: File, versionMillis: Long) {
    if (!source.setLastModified(versionMillis)) throw IOException("Could not set audio file version")
    Files.move(source.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
}

internal fun audioKey(filename: String): String =
    MessageDigest.getInstance("SHA-256").digest(filename.toByteArray(Charsets.UTF_8)).toHexString()

internal fun Song.audioTracks(): List<String> =
    listOfNotNull(mp3filename, mp3filename2).filter(String::isNotBlank).distinct()

internal fun Song.canPlayAudio(online: Boolean, downloads: Map<String, Long>): Boolean =
    audioTracks().any { online || audioKey(it) in downloads }
