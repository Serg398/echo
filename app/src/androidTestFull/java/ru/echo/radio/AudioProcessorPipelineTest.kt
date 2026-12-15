package ru.echo.radio

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessingPipeline
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.StreamMetadata
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.collect.ImmutableList
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.nio.ByteBuffer
import java.nio.ByteOrder

@RunWith(AndroidJUnit4::class)
@androidx.media3.common.util.UnstableApi
class AudioProcessorPipelineTest {
    @Test fun backgroundDetectionRunsOnlyWhenNeeded() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val detector = SpeechDetector.get(context)
        val engine = TranscriptionEngine.get(context)
        val observer: (SpeechDetector.State) -> Unit = {}
        instrumentation.runOnMainSync {
            val previous = detector.squelchEnabled
            val text = engine.requested
            try {
                engine.setRequested(false)
                detector.setSquelchEnabled(false)
                detector.setPlaybackEngine(engine)
                assertEquals(SpeechDetector.State.OFF, detector.state)
                detector.observe(observer)
                assertEquals(SpeechDetector.State.LISTENING, detector.state)
                detector.removeObserver(observer)
                assertEquals(SpeechDetector.State.OFF, detector.state)
                detector.setSquelchEnabled(true)
                assertEquals(SpeechDetector.State.LISTENING, detector.state)
                engine.setRequested(true)
                detector.setSquelchEnabled(false)
                assertEquals(SpeechDetector.State.LISTENING, detector.state)
            } finally {
                detector.setPlaybackEngine(null)
                detector.removeObserver(observer)
                detector.setSquelchEnabled(previous)
                engine.setRequested(text)
            }
        }
    }
    @Test fun disablingSquelchPreservesLookAheadAndEndOfStreamThroughMedia3Pipeline() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val detector = SpeechDetector.get(context)
        val previousSquelch = detector.squelchEnabled
        val pipeline = AudioProcessingPipeline(ImmutableList.of(
            TranscriptionAudioProcessor(TranscriptionEngine.get(context), detector)))
        try {
            detector.setSquelchEnabled(true)
            pipeline.configure(AudioFormat(1000, 1, C.ENCODING_PCM_16BIT))
            pipeline.flush(StreamMetadata.DEFAULT)
            val input = ByteBuffer.allocateDirect(2000).order(ByteOrder.nativeOrder())
            repeat(1000) { input.putShort((it + 1).toShort()) }
            input.flip()
            pipeline.queueInput(input)
            val before = pipeline.output.order(ByteOrder.nativeOrder())
            val delayFrames = SpeechTiming.LOOK_AHEAD_MS // This fixture uses 1000 Hz.
            // No detector decisions yet: startup must remain silent.
            while (before.hasRemaining()) assertEquals(0, before.short.toInt())
            before.position(before.limit())
            detector.setSquelchEnabled(false)
            val next = ByteBuffer.allocateDirect(804).order(ByteOrder.nativeOrder())
            for (sample in 1001..1402) next.putShort(sample.toShort())
            next.flip()
            pipeline.queueInput(next)
            val after = pipeline.output.order(ByteOrder.nativeOrder())
            val restored = List(after.remaining() / 2) { after.short.toInt() }
            // The first 5 ms fade in from the closed gate.
            assertTrue(restored.first() in 1 until 1001 - delayFrames)
            assertEquals((1006 - delayFrames..1402 - delayFrames).toList(), restored.drop(5))
            pipeline.queueEndOfStream()
            val tail = pipeline.output.order(ByteOrder.nativeOrder())
            assertEquals((1403 - delayFrames..1402).toList(), List(tail.remaining() / 2) { tail.short.toInt() })
            assertFalse(pipeline.output.hasRemaining())
            assertTrue(pipeline.isEnded)
        } finally {
            pipeline.reset()
            detector.setSquelchEnabled(previousSquelch)
        }
    }

    @Test fun emptyInputBeforeFirstAudioDoesNotCrash() {
        val engine = TranscriptionEngine.get(InstrumentationRegistry.getInstrumentation().targetContext)
        val processor = TranscriptionAudioProcessor(engine)
        processor.configure(AudioFormat(44100, 1, C.ENCODING_PCM_16BIT))
        processor.flush(StreamMetadata.DEFAULT)
        processor.queueInput(AudioProcessor.EMPTY_BUFFER)
        assertFalse(processor.output.hasRemaining())
        processor.reset()
    }

    @Test fun media3PipelinePreservesSamplesAndDrainsWithoutSelfCopy() {
        val engine = TranscriptionEngine.get(InstrumentationRegistry.getInstrumentation().targetContext)
        val pipeline = AudioProcessingPipeline(ImmutableList.of(TranscriptionAudioProcessor(engine)))
        pipeline.configure(AudioFormat(44100, 1, C.ENCODING_PCM_16BIT))
        pipeline.flush(StreamMetadata.DEFAULT)
        // Reading before any data reproduces the real sink's initial empty-buffer call.
        assertFalse(pipeline.output.hasRemaining())
        val samples = byteArrayOf(0,0, -1,127, 0,-128, 42,17)
        repeat(3) {
            val input = ByteBuffer.allocateDirect(samples.size).order(ByteOrder.nativeOrder())
            input.put(samples).flip()
            pipeline.queueInput(input)
            val output = pipeline.output
            val actual = ByteArray(output.remaining()).also { output.get(it) }
            assertArrayEquals(samples, actual)
            assertFalse(pipeline.output.hasRemaining())
        }
        pipeline.queueEndOfStream()
        assertFalse(pipeline.output.hasRemaining())
        assertTrue(pipeline.isEnded)
        pipeline.reset()
    }
}
