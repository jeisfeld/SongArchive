package de.jeisfeld.songarchive.audio

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.SinglePeriodTimeline
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files

@RunWith(AndroidJUnit4::class)
class LoopCrossfadeAudioTest {
    @OptIn(UnstableApi::class)
    @Test
    fun smoothsTheOverlapAndRepeatOffContinuationButLeavesUntaggedAudioAlone() {
        val processor = LoopBoundaryProcessor()
        processor.configure(AudioProcessor.AudioFormat(16_000, 1, C.ENCODING_PCM_16BIT))
        val fade = LoopCrossfade(1000, 3000, 500, 500)
        val cut = fade.outgoingStartMillis
        val parts = listOf(RecordingPart.Body(0, cut), RecordingPart.Overlap(0, fade), RecordingPart.Body(cut), null)
        for (part in parts) {
            val item = MediaItem.Builder().setUri("file:///test.mp3").setTag(part).build()
            val timeline = SinglePeriodTimeline(1_000_000, true, false, false, null, item)
            processor.flush(AudioProcessor.StreamMetadata.Builder()
                .setTimeline(timeline)
                .setPeriodUid(timeline.getUidOfPeriod(0))
                .build())
            val input = ByteBuffer.allocateDirect(256).order(ByteOrder.nativeOrder())
            repeat(128) { input.putShort(12_000) }
            input.flip()
            processor.queueInput(input)
            val result = ByteBuffer.allocate(256).order(ByteOrder.nativeOrder())
            result.put(processor.output)
            processor.queueEndOfStream()
            result.put(processor.output)
            assertEquals(256, result.position())
            val edge = if (part == null) 12_000 else 0
            assertEquals(edge, result.getShort(0).toInt())
            assertEquals(12_000, result.getShort(128).toInt())
            assertEquals(edge, result.getShort(254).toInt())
        }
    }

    @Test
    fun rendersAnMp3TransitionFromTheOutgoingToneToTheIncomingTone() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val directory = Files.createTempDirectory(context.cacheDir.toPath(), "crossfade-test-").toFile()
        try {
            // Generated with FFmpeg's sine source: two seconds at 440 Hz, then two at 880 Hz.
            val source = File(directory, "tones.mp3")
            instrumentation.context.assets.open("loop-crossfade-tones.mp3").use { input ->
                source.outputStream().use { input.copyTo(it) }
            }
            val fade = requireNotNull(AudioRepeatSequence(listOf(AudioRepeatSection(1000, 3000, 1000))).crossfades()[0])
            val transition = withTimeout(10_000) {
                withContext(Dispatchers.IO) {
                    prepareLoopCrossfade(context, Uri.fromFile(source), fade, directory)
                }
            }

            val wave = ByteBuffer.wrap(transition.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
            val sampleRate = wave.getInt(24)
            assertEquals(16_000, sampleRate)
            assertEquals(sampleRate * Short.SIZE_BYTES, wave.getInt(40))
            wave.position(44)
            val samples = wave.slice().order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()

            fun frequency(start: Int, stop: Int): Double {
                val crossings = (start + 1 until stop).count { samples[it - 1] <= 0 && samples[it] > 0 }
                return crossings * sampleRate.toDouble() / (stop - start)
            }

            assertEquals(880.0, frequency(0, sampleRate / 10), 20.0)
            assertEquals(440.0, frequency(sampleRate * 9 / 10, sampleRate), 20.0)
        } finally {
            directory.deleteRecursively()
        }
    }
}
