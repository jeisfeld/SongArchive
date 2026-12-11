package de.jeisfeld.songarchive.audio

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt

internal suspend fun prepareLoopCrossfade(
    context: Context,
    uri: Uri,
    fade: LoopCrossfade,
    directory: File
): File {
    val head = decodeWindow(context, uri, fade.incomingStartMillis, fade.lengthMillis)
    val tail = decodeWindow(context, uri, fade.outgoingStartMillis, fade.lengthMillis)
    if (head.sampleRate != tail.sampleRate || head.channels != tail.channels) {
        throw IOException("The audio format changed between loop cuts")
    }
    val pcm = mixLoopPcm(tail.samples, head.samples, head.channels)
    currentCoroutineContext().ensureActive()
    val file = File.createTempFile("overlap-", ".wav", directory)
    try {
        file.outputStream().buffered().use { output ->
            val bytes = pcm.size * Short.SIZE_BYTES
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            header.put("RIFF".toByteArray()).putInt(36 + bytes)
            header.put("WAVEfmt ".toByteArray()).putInt(16)
            header.putShort(1).putShort(head.channels.toShort()).putInt(head.sampleRate)
            header.putInt(head.sampleRate * head.channels * Short.SIZE_BYTES)
            header.putShort((head.channels * Short.SIZE_BYTES).toShort()).putShort(16)
            header.put("data".toByteArray()).putInt(bytes)
            output.write(header.array())
            val buffer = ByteBuffer.allocate(bytes).order(ByteOrder.LITTLE_ENDIAN)
            buffer.asShortBuffer().put(pcm)
            output.write(buffer.array())
        }
        return file
    } catch (error: Exception) {
        file.delete()
        throw error
    }
}

internal fun mixLoopPcm(tail: ShortArray, head: ShortArray, channels: Int): ShortArray {
    require(channels > 0 && tail.size == head.size && tail.size % channels == 0)
    val frames = tail.size / channels
    val mixed = ShortArray(tail.size)
    for (frame in 0 until frames) {
        // The raised cosine starts and ends with a flat gain curve and keeps the summed gain at one.
        val incoming = if (frames == 1) 0.5 else (1 - cos(PI * frame / (frames - 1))) / 2
        for (channel in 0 until channels) {
            val i = frame * channels + channel
            mixed[i] = (tail[i] * (1 - incoming) + head[i] * incoming).roundToInt().toShort()
        }
    }
    return mixed
}

private data class PcmWindow(val sampleRate: Int, val channels: Int, val samples: ShortArray)

private suspend fun decodeWindow(
    context: Context,
    uri: Uri,
    startMillis: Long,
    lengthMillis: Long
): PcmWindow {
    val extractor = MediaExtractor()
    try {
        extractor.setDataSource(context, uri, null)
        val track = (0 until extractor.trackCount).firstOrNull {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
        } ?: throw IOException("No audio track")
        val format = extractor.getTrackFormat(track)
        val mime = format.getString(MediaFormat.KEY_MIME) ?: throw IOException("Missing audio MIME type")
        extractor.selectTrack(track)
        // Give the MP3 decoder time to recover its state before taking samples at the cut.
        extractor.seekTo((startMillis - 250).coerceAtLeast(0) * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        format.setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
        val codec = MediaCodec.createDecoderByType(mime)
        try {
            codec.configure(format, null, null, 0)
            codec.start()
            return readWindow(codec, extractor, startMillis, lengthMillis)
        } finally {
            codec.release()
        }
    } finally {
        extractor.release()
    }
}

private suspend fun readWindow(
    codec: MediaCodec,
    extractor: MediaExtractor,
    startMillis: Long,
    lengthMillis: Long
): PcmWindow {
    val job = currentCoroutineContext()
    val info = MediaCodec.BufferInfo()
    var pcm: PcmWindow? = null
    var written = 0
    var inputEnded = false
    while (true) {
        job.ensureActive()
        if (!inputEnded) {
            val index = codec.dequeueInputBuffer(10_000)
            if (index >= 0) {
                val input = codec.getInputBuffer(index) ?: throw IOException("Missing decoder input")
                val bytes = extractor.readSampleData(input, 0)
                inputEnded = bytes < 0
                codec.queueInputBuffer(
                    index, 0, bytes.coerceAtLeast(0), extractor.sampleTime.coerceAtLeast(0),
                    if (inputEnded) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0
                )
                if (!inputEnded) extractor.advance()
            }
        }
        when (val index = codec.dequeueOutputBuffer(info, 10_000)) {
            MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                if (written != 0) throw IOException("The audio format changed within a loop cut")
                val format = codec.outputFormat
                if (format.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                    format.getInteger(MediaFormat.KEY_PCM_ENCODING) != AudioFormat.ENCODING_PCM_16BIT
                ) {
                    throw IOException("Unsupported decoder output encoding")
                }
                val rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                val channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                val frames = (lengthMillis * (rate / 1000.0)).toLong()
                if (frames < 2 || channels <= 0 || frames > 8_000_000L / channels) {
                    throw IOException("The crossfade is too large to buffer")
                }
                pcm = PcmWindow(rate, channels, ShortArray(frames.toInt() * channels))
            }
            else -> if (index >= 0) {
                try {
                    if (info.size > 0) {
                        val window = pcm ?: throw IOException("Missing decoder output format")
                        val output = codec.getOutputBuffer(index) ?: throw IOException("Missing decoder output")
                        val firstFrame = ((startMillis * 1000 - info.presentationTimeUs) *
                            (window.sampleRate / 1_000_000.0)).roundToInt()
                        val skipped = firstFrame.coerceAtLeast(0).toLong() * window.channels
                        val available = info.size / Short.SIZE_BYTES - skipped
                        if (available > 0) {
                            if (written == 0 && firstFrame < -1) throw IOException("Could not seek to the loop cut")
                            val count = minOf(window.samples.size - written, available.toInt())
                            output.position(info.offset + skipped.toInt() * Short.SIZE_BYTES)
                            output.limit(info.offset + info.size)
                            output.order(ByteOrder.nativeOrder()).asShortBuffer().get(window.samples, written, count)
                            written += count
                            if (written == window.samples.size) return window
                        }
                    }
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                        throw IOException("The loop cut extends past the recording")
                    }
                } finally {
                    codec.releaseOutputBuffer(index, false)
                }
            }
        }
    }
}
