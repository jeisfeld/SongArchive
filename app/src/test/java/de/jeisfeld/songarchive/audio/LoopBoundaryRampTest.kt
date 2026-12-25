package de.jeisfeld.songarchive.audio

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

class LoopBoundaryRampTest {
    private fun render(samples: ShortArray, channels: Int, chunkFrames: Int): ShortArray {
        val ramp = LoopBoundaryRamp(48_000, channels)
        val result = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.nativeOrder())
        val input = ByteBuffer.allocateDirect(samples.size * 2).order(ByteOrder.nativeOrder())
        input.asShortBuffer().put(samples)
        val output = ByteBuffer.allocateDirect(input.capacity()).order(ByteOrder.nativeOrder())
        while (input.hasRemaining()) {
            input.limit(minOf(input.capacity(), input.position() + chunkFrames * channels * 2))
            output.clear()
            ramp.process(input, output)
            result.put(output)
            input.limit(input.capacity())
        }
        output.clear()
        ramp.finish(output)
        result.put(output)
        assertEquals(result.capacity(), result.position())
        result.flip()
        return ShortArray(samples.size).also { result.asShortBuffer().get(it) }
    }

    @Test
    fun oppositePolarityClipsMeetAtZeroWithoutASingleSampleStep() {
        val outgoing = render(ShortArray(512) { 30_000 }, 1, 115)
        val incoming = render(ShortArray(512) { -30_000 }, 1, 17)
        assertEquals(0, outgoing.last().toInt())
        assertEquals(0, incoming.first().toInt())
        val joined = outgoing + incoming
        assertTrue((1 until joined.size).all { abs(joined[it] - joined[it - 1]) < 500 })
        assertEquals(30_000, outgoing[416].toInt())
        assertEquals(-30_000, incoming[95].toInt())
    }

    @Test
    fun stereoRampsAreIndependentOfBufferBoundariesAndLeaveTheMiddleIntact() {
        val input = ShortArray(1024) { (if (it % 2 == 0) it else 1 - it).toShort() }
        val single = render(input, 2, 512)
        for (size in listOf(1, 31, 96, 117)) {
            assertArrayEquals(single, render(input, 2, size))
        }
        for (i in single.indices step 2) assertEquals(single[i].toInt(), -single[i + 1])
        assertArrayEquals(input.copyOfRange(192, 832), single.copyOfRange(192, 832))
    }

    @Test
    fun aClipShorterThanTheRampStillDrainsBothEnds() {
        val output = render(ShortArray(48) { 20_000 }, 1, 5)
        assertEquals(0, output.first().toInt())
        assertEquals(0, output.last().toInt())
        assertTrue(output[24] > 0)
    }
}
