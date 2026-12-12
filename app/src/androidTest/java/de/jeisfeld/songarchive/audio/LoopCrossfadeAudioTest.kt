package de.jeisfeld.songarchive.audio

import android.net.Uri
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
