package de.jeisfeld.songarchive.audio

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Timeline
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.StreamMetadata
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.roundToInt

// Media3 drains the processor chain at stream changes. MP3 clip cuts can land on
// different samples from the separately decoded WAV, even at the same timestamp.
@OptIn(UnstableApi::class)
internal class LoopBoundaryProcessor : BaseAudioProcessor() {
    private var ramp: LoopBoundaryRamp? = null

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat =
        if (inputAudioFormat.encoding == C.ENCODING_PCM_16BIT) inputAudioFormat else AudioFormat.NOT_SET

    override fun onFlush(streamMetadata: StreamMetadata) {
        ramp = null
        if (streamMetadata.timeline.isEmpty) return
        val timeline = streamMetadata.timeline
        val period = streamMetadata.periodUid?.let { timeline.getPeriodByUid(it, Timeline.Period()) }
        val item = period?.let { timeline.getWindow(it.windowIndex, Timeline.Window()).mediaItem }
        // Include the continuation queued when repeat is turned off mid-clip.
        if (item?.localConfiguration?.tag is RecordingPart) {
            ramp = LoopBoundaryRamp(inputAudioFormat.sampleRate, inputAudioFormat.channelCount)
        }
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!inputBuffer.hasRemaining()) return
        val active = ramp
        val output = replaceOutputBuffer(inputBuffer.remaining() + (active?.held ?: 0))
        if (active == null) {
            output.put(inputBuffer)
            output.flip()
        } else {
            active.process(inputBuffer, output)
        }
    }

    override fun onQueueEndOfStream() {
        val active = ramp ?: return
        if (active.held > 0) active.finish(replaceOutputBuffer(active.held))
    }
}

internal class LoopBoundaryRamp(sampleRate: Int, private val channels: Int) {
    private val frames = (sampleRate * 2 / 1000).coerceAtLeast(2)
    private val stride = channels * Short.SIZE_BYTES
    private val tail = ByteArray(frames * stride)
    private var startFrame = 0
    var held = 0
        private set

    fun process(inputBuffer: ByteBuffer, output: ByteBuffer) {
        output.put(tail, 0, held)
        output.put(inputBuffer)
        output.flip()

        // Apply the attack only to fresh samples, even for buffers shorter than the ramp.
        var offset = held
        while (startFrame < frames && offset < output.limit()) {
            scaleFrame(output, offset, startFrame++)
            offset += stride
        }

        // Keep only the last two milliseconds until we know which frame ends the clip.
        held = minOf(tail.size, output.remaining())
        val split = output.limit() - held
        output.position(split)
        output.get(tail, 0, held)
        output.limit(split)
        output.position(0)
    }

    fun finish(output: ByteBuffer) {
        output.put(tail, 0, held)
        output.flip()
        for (frame in 0 until held / stride) {
            scaleFrame(output, held - (frame + 1) * stride, frame)
        }
        held = 0
    }

    private fun scaleFrame(buffer: ByteBuffer, offset: Int, frame: Int) {
        val t = frame.toDouble() / (frames - 1)
        val gain = t * t * (3 - 2 * t)
        for (channel in 0 until channels) {
            val index = offset + channel * Short.SIZE_BYTES
            buffer.putShort(index, (buffer.getShort(index) * gain).roundToInt().toShort())
        }
    }
}
