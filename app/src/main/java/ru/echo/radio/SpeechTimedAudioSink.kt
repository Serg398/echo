package ru.echo.radio

import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import java.nio.ByteBuffer

/** Uses the same timestamp domain for processor input and actual audio output. */
@androidx.media3.common.util.UnstableApi
internal class SpeechTimedAudioSink(sink: AudioSink,
    private val processor: TranscriptionAudioProcessor,
    private val detector: SpeechDetector) : ForwardingAudioSink(sink) {
    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        processor.setInputPresentationTimeUs(presentationTimeUs)
        return super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
    }

    override fun getCurrentPositionUs(sourceEnded: Boolean): Long {
        val position = super.getCurrentPositionUs(sourceEnded)
        if (position != AudioSink.CURRENT_POSITION_NOT_SET) detector.playbackClock.updatePosition(position)
        return position
    }
}
