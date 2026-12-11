package de.jeisfeld.songarchive.audio

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import de.jeisfeld.songarchive.sync.BasicAuthProvider
import de.jeisfeld.songarchive.sync.hasPrivateSongAccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.CacheControl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit

internal const val AUDIO_HOST = "https://heilsame-lieder.de"
private val audioDirectoryUrl = "$AUDIO_HOST/audio/songs/".toHttpUrl()

internal fun audioUrl(filename: String) =
    audioDirectoryUrl.newBuilder().addPathSegment(filename).build()

internal fun audioUri(filename: String): Uri = Uri.parse(audioUrl(filename).toString())

internal data class RemoteAudio(
    val filename: String,
    val bytes: Long,
    val modifiedAt: Long,
    val version: Long
) {
    val modifiedMillis: Long get() = version * 1000

    fun matches(file: File): Boolean =
        file.isFile && file.length() == bytes && file.lastModified() == modifiedMillis
}

class AudioSyncWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    private val audio = OfflineAudio.get(applicationContext)
    private val generation = inputData.getLong(OfflineAudio.GENERATION, -1)
    private val connectivity = applicationContext.getSystemService(ConnectivityManager::class.java)

    override suspend fun doWork(): Result = audio.workerMutex.withLock {
        if (!audio.isCurrent(generation)) return@withLock Result.success()

        try {
            // Leave time for WorkManager to finish before its ten-minute worker limit.
            val completed = withTimeoutOrNull(TimeUnit.MINUTES.toMillis(8)) { synchronizeAudio() }
            if (completed == true) {
                audio.complete(generation)
                Result.success()
            } else {
                retry()
            }
        } catch (error: IOException) {
            Log.w(TAG, "Audio sync could not finish", error)
            retry()
        } catch (error: JSONException) {
            Log.w(TAG, "Invalid audio manifest", error)
            retry()
        } finally {
            audio.clearRunningProgress(generation)
        }
    }

    private fun retry(): Result {
        if (!audio.isCurrent(generation)) return Result.success()
        audio.report(generation, AudioSyncStatus.RETRYING)
        return Result.retry()
    }

    private suspend fun synchronizeAudio(): Boolean {
        val settings = audio.settings.value
        val wifi = if (settings.wifiOnly) currentWifi() ?: return false else null
        val client = if (wifi == null) httpClient else httpClient.newBuilder()
            .socketFactory(wifi.socketFactory)
            .dns { hostname -> wifi.getAllByName(hostname).toList() }
            .build()

        audio.report(generation, AudioSyncStatus.RUNNING)
        val files = runInterruptible(Dispatchers.IO) { loadManifest(client) }
        val staging = File(audio.directory, "partial")
        runInterruptible(Dispatchers.IO) {
            if (!staging.isDirectory && !staging.mkdirs()) throw IOException("Could not create the audio directory")
            staging.listFiles().orEmpty().forEach { it.delete() }
        }

        var failed = false
        files.forEachIndexed { index, entry ->
            if (!audio.isCurrent(generation)) return false
            if (wifi != null && !isWifi(wifi)) return false
            audio.report(generation, AudioSyncStatus.RUNNING, index, files.size)

            try {
                syncFile(client, staging, entry, wifi)
            } catch (error: IOException) {
                currentCoroutineContext().ensureActive()
                Log.w(TAG, "Could not save an audio file", error)
                failed = true
            }
        }
        if (wifi != null && !isWifi(wifi)) return false
        runInterruptible(Dispatchers.IO) { audio.prune(generation, files.map { it.filename }) }
        return !failed
    }

    private fun loadManifest(client: OkHttpClient): List<RemoteAudio> {
        val url = "$AUDIO_HOST/admin/audio_manifest.php".toHttpUrl().newBuilder()
        if (hasPrivateSongAccess(applicationContext)) url.addQueryParameter("user", "private")
        val request = Request.Builder().url(url.build())
        BasicAuthProvider.authorizationHeader?.let { request.header("Authorization", it) }

        client.newCall(request.build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Audio manifest returned HTTP ${response.code}")
            val files = JSONObject(response.body.string()).getJSONArray("files")
            val seen = mutableSetOf<String>()
            return List(files.length()) { index ->
                val item = files.getJSONObject(index)
                val filename = item.getString("filename")
                val bytes = item.getLong("bytes")
                val modifiedAt = item.getLong("modifiedAt")
                val version = item.getLong("version")
                if (!filename.endsWith(".mp3", ignoreCase = true) ||
                    filename.any { it == '/' || it == '\\' || it == '\u0000' } ||
                    !seen.add(filename) || bytes <= 0 || modifiedAt <= 0 ||
                    version < modifiedAt || version > Long.MAX_VALUE / 1000
                ) {
                    throw JSONException("Invalid audio manifest entry")
                }
                RemoteAudio(filename, bytes, modifiedAt, version)
            }
        }
    }

    private suspend fun syncFile(client: OkHttpClient, staging: File, entry: RemoteAudio, wifi: Network?) {
        val job = currentCoroutineContext()
        runInterruptible(Dispatchers.IO) {
            job.ensureActive()
            val target = audio.targetFile(entry.filename)
            if (entry.matches(target)) return@runInterruptible

            val temporary = File.createTempFile("audio-", ".part", staging)
            try {
                val modifiedAt = httpDate.format(Instant.ofEpochSecond(entry.modifiedAt))
                val request = Request.Builder().url(audioUrl(entry.filename))
                    .cacheControl(CacheControl.FORCE_NETWORK)
                    .header("Accept-Encoding", "identity")
                    .header("If-Unmodified-Since", modifiedAt)
                    .build()

                client.newCall(request).execute().use { response ->
                    if (response.code != 200) throw IOException("Audio download returned HTTP ${response.code}")
                    val body = response.body
                    if (body.contentLength() >= 0 && body.contentLength() != entry.bytes) {
                        throw IOException("Audio file length changed")
                    }
                    var bytes = 0L
                    body.byteStream().use { input ->
                        temporary.outputStream().use { output ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                job.ensureActive()
                                if (!audio.isCurrent(generation) || (wifi != null && !isWifi(wifi))) {
                                    throw IOException("Audio download was interrupted")
                                }
                                val read = input.read(buffer)
                                if (read == -1) break
                                bytes += read
                                if (bytes > entry.bytes) throw IOException("Audio file length changed")
                                output.write(buffer, 0, read)
                            }
                        }
                    }
                    if (bytes != entry.bytes) throw IOException("Incomplete audio file")
                }
                job.ensureActive()
                audio.publish(generation, temporary, target, entry.modifiedMillis)
            } finally {
                temporary.delete()
            }
        }
    }

    private fun currentWifi(): Network? {
        val scheduled = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) network else null
        return scheduled?.takeIf(::isWifi) ?: connectivity.activeNetwork?.takeIf(::isWifi)
    }

    private fun isWifi(network: Network): Boolean =
        connectivity.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true

    private companion object {
        const val TAG = "AudioSyncWorker"
        val httpDate = DateTimeFormatter.ofPattern("EEE, dd MMM uuuu HH:mm:ss 'GMT'", Locale.US)
            .withZone(ZoneOffset.UTC)
        val httpClient = OkHttpClient.Builder()
            .followRedirects(false)
            .callTimeout(4, TimeUnit.MINUTES)
            .build()
    }
}
