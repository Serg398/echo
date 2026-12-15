package ru.echo.radio

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.StreamMetadata
import androidx.media3.common.audio.AudioProcessor.UnhandledAudioFormatException
import androidx.media3.common.audio.BaseAudioProcessor
import java.nio.ByteBuffer

/** Recognition receives original PCM; the optional gate only changes the playback output. */
@androidx.media3.common.util.UnstableApi
class TranscriptionAudioProcessor(private val engine: TranscriptionEngine,
    private val speechDetector: SpeechDetector? = null) : BaseAudioProcessor() {
    private val gate = SpeechGate()
    private var sourceFrames = 0L
    private var inputPresentationTimeUs = C.TIME_UNSET
    private var clockStarted = false
    private var delayRecorded = false

    internal fun setInputPresentationTimeUs(value: Long) { inputPresentationTimeUs = value }
    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) throw UnhandledAudioFormatException(inputAudioFormat)
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        // Media3 also calls processors with EMPTY_BUFFER while draining the pipeline.
        // Replacing an empty output would reuse the same shared buffer and put it into itself.
        if (!inputBuffer.hasRemaining()) return
        if (!clockStarted && inputPresentationTimeUs != C.TIME_UNSET) {
            speechDetector?.playbackClock?.begin(inputPresentationTimeUs, inputAudioFormat.sampleRate)
            clockStarted = true
        }
        val startFrame = sourceFrames
        speechDetector?.offer(inputBuffer, inputAudioFormat.sampleRate, inputAudioFormat.channelCount, sourceFrames, engine)
        sourceFrames += inputBuffer.remaining() / (inputAudioFormat.channelCount * 2)
        val squelchEnabled = speechDetector?.squelchEnabled == true
        val output = replaceOutputBuffer(inputBuffer.remaining())
        gate.process(inputBuffer, output, inputAudioFormat.sampleRate, inputAudioFormat.channelCount,
            squelchEnabled, speechDetector?.activity ?: SpeechDetector.Activity())
        if (!delayRecorded && gate.pendingBytes > 0) {
            speechDetector?.playbackClock?.introduceDelay(startFrame,
                gate.pendingBytes.toLong() / (inputAudioFormat.channelCount * 2), gate.mutedFrames)
            delayRecorded = true
        }
        if (delayRecorded) speechDetector?.playbackClock?.updateMutedFrames(gate.mutedFrames)
        output.flip()
    }

    override fun onFlush(streamMetadata: StreamMetadata) {
        engine.discontinuity()
        speechDetector?.discontinuity()
        gate.reset()
        sourceFrames = 0
        clockStarted = false
        delayRecorded = false
    }

    override fun onQueueEndOfStream() {
        val pending = gate.pendingBytes
        if (pending == 0) return
        val output = replaceOutputBuffer(pending)
        gate.process(ByteBuffer.allocate(pending), output, inputAudioFormat.sampleRate,
            inputAudioFormat.channelCount, speechDetector?.squelchEnabled == true,
            speechDetector?.activity ?: SpeechDetector.Activity())
        output.flip()
        gate.reset()
    }
}
