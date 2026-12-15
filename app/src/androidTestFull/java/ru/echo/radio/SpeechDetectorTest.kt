package ru.echo.radio

import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.StreamMetadata
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(AndroidJUnit4::class)
@androidx.media3.common.util.UnstableApi
class SpeechDetectorTest {
    @Test fun detectsSpeechBeforePhraseEndsWithoutTranscriptionAndPreservesAudio() = checkDetector(false)
    @Test fun squelchMutesNonSpeechAndPreservesTheFirstWord() = checkDetector(true)

    private fun checkDetector(squelch: Boolean) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val engine = TranscriptionEngine.get(instrumentation.targetContext)
        val detector = SpeechDetector.get(instrumentation.targetContext)
        val heardSpeech = AtomicBoolean()
        val returnedToSilence = AtomicBoolean()
        val failed = AtomicBoolean()
        val listener: (SpeechDetector.State) -> Unit = {
            if (it == SpeechDetector.State.SPEECH) heardSpeech.set(true)
            if (heardSpeech.get() && it == SpeechDetector.State.LISTENING) returnedToSilence.set(true)
            if (it == SpeechDetector.State.ERROR) failed.set(true)
        }
        instrumentation.runOnMainSync {
            engine.stop()
            detector.setActive(false)
            detector.setSquelchEnabled(squelch)
            detector.observe(listener)
            detector.setActive(true)
        }
        val processor = TranscriptionAudioProcessor(engine, detector)
        processor.configure(AudioFormat(44100, 2, C.ENCODING_PCM_16BIT))
        processor.flush(StreamMetadata.DEFAULT)
        val rendered = java.io.ByteArrayOutputStream()
        var lastOutput = ByteArray(0)
        fun feed(bytes: ByteArray, onPacket: () -> Unit = {}) {
            var offset = 0
            while (offset < bytes.size) {
                val chunk = bytes.copyOfRange(offset, minOf(offset + 3528, bytes.size))
                processor.queueInput(ByteBuffer.wrap(chunk))
                val output = processor.output
                val actual = ByteArray(output.remaining()).also { output.get(it) }
                if (!squelch) assertArrayEquals("Disabled squelch must preserve playback audio", chunk, actual)
                rendered.write(actual)
                lastOutput = actual
                offset += chunk.size
                SystemClock.sleep(20)
                onPacket()
            }
        }
        try {
            val noise = ByteBuffer.allocate(44100 * 4 * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            repeat(44100 * 2) { frame ->
                val sample = (1000 * kotlin.math.sin(2 * Math.PI * 440 * frame / 44100)).toInt().toShort()
                noise.putShort(sample); noise.putShort(sample)
            }
            feed(if (squelch) noise.array() else ByteArray(44100 * 4))
            assertFalse("Silence must not be marked as speech", heardSpeech.get())
            if (squelch) assertTrue("Non-speech tone must be muted from the first frame",
                rendered.toByteArray().all { it == 0.toByte() })
            val speech = instrumentation.context.assets.open("russian-speech.pcm").use { it.readBytes() }
            var detectedBeforeEnd = false
            feed(speech) { if (heardSpeech.get()) detectedBeforeEnd = true }
            assertTrue("Must detect speech while the phrase is playing", detectedBeforeEnd)
            feed(ByteArray(44100 * 4 * 2))
            assertTrue("Must return to silence after speech", returnedToSilence.get())
            assertFalse("Detector must load successfully", failed.get())
            if (squelch) {
                val words = mutableListOf<String>()
                OfflineSpeechDecoder(instrumentation.targetContext.assets).use { decoder ->
                    val audio = rendered.toByteArray()
                    var offset = 0
                    while (offset < audio.size) {
                        val chunk = audio.copyOfRange(offset, minOf(offset + 17640, audio.size))
                        words.addAll(decoder.accept(PcmMono.convert(chunk, 2), 44100))
                        offset += chunk.size
                    }
                }
                assertTrue("The gate must preserve the first word: $words", words.firstOrNull()?.startsWith("проверка", ignoreCase = true) == true)
            }
            instrumentation.runOnMainSync {
                assertFalse("Transcription must remain disabled", engine.enabled)
                assertEquals(SpeechDetector.State.LISTENING, detector.state)
                detector.setActive(false)
                assertEquals(SpeechDetector.State.OFF, detector.state)
            }
        } finally {
            instrumentation.runOnMainSync { detector.setActive(false); detector.setSquelchEnabled(false); detector.removeObserver(listener) }
        }
    }
}
