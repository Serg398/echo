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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Loads the bundled model without a network request and checks a Russian TTS fixture. */
@RunWith(AndroidJUnit4::class)
@androidx.media3.common.util.UnstableApi
class TranscriptionIntegrationTest {
    @Test fun recognizesRussianWithGigaAmV4CtcE2eInt8() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val engine = TranscriptionEngine.get(instrumentation.targetContext)
        val detector = SpeechDetector.get(instrumentation.targetContext)
        val previous = detector.squelchEnabled
        val idle = CountDownLatch(1)
        val stopped: (TranscriptionEngine.Snapshot) -> Unit = {
            if (!engine.busy) idle.countDown()
        }
        instrumentation.runOnMainSync { engine.observe(stopped) }
        assertTrue("Previous recognizer is still stopping", idle.await(30, TimeUnit.SECONDS))
        instrumentation.runOnMainSync { engine.removeObserver(stopped) }
        try {
            instrumentation.runOnMainSync {
                detector.setSquelchEnabled(false)
                detector.setActive(true)
                engine.clear()
                engine.start()
            }
            val listening = CountDownLatch(1)
            val started: (TranscriptionEngine.Snapshot) -> Unit = {
                if (it.state == TranscriptionEngine.State.LISTENING || it.state == TranscriptionEngine.State.ERROR) listening.countDown()
            }
            instrumentation.runOnMainSync { engine.observe(started) }
            assertTrue("Recognizer load timed out", listening.await(30, TimeUnit.SECONDS))
            instrumentation.runOnMainSync {
                engine.removeObserver(started)
                assertEquals(TranscriptionEngine.State.LISTENING, engine.snapshot.state)
            }
            val processor = TranscriptionAudioProcessor(engine, detector)
            processor.configure(AudioFormat(44100, 2, C.ENCODING_PCM_16BIT))
            processor.flush(StreamMetadata.DEFAULT)
            val speech = instrumentation.context.assets.open("russian-speech.pcm").use { it.readBytes() }
            // Follow speech with silence so the VAD finalizes the phrase.
            val audio = speech + ByteArray(44100 * 4 * 3)
            var offset = 0
            while (offset < audio.size) {
                val chunk = audio.copyOfRange(offset, minOf(offset + 4410 * 4, audio.size))
                processor.queueInput(ByteBuffer.wrap(chunk))
                val output = processor.output
                val samples = ByteArray(output.remaining()).also { output.get(it) }
                assertArrayEquals("Playback audio must be unchanged", chunk, samples)
                offset += chunk.size
                SystemClock.sleep(100)
            }
            val probe = byteArrayOf(12, 3, -4, 5)
            processor.queueInput(ByteBuffer.wrap(probe))
            val result = processor.output
            val actual = ByteArray(result.remaining()).also { result.get(it) }
            assertArrayEquals("Playback audio must be unchanged", probe, actual)
            val resultDeadline = SystemClock.elapsedRealtime() + 20_000
            while (SystemClock.elapsedRealtime() < resultDeadline) {
                var recognized = false
                instrumentation.runOnMainSync { recognized = engine.snapshot.messages.any { it.text.contains("связи", ignoreCase = true) } }
                if (recognized) break
                SystemClock.sleep(50)
            }
            instrumentation.runOnMainSync {
                val transcript = engine.snapshot.messages.joinToString(" ") { it.text }
                android.util.Log.i("EchoTranscriptionTest", "GigaAM-v4: $transcript")
                assertTrue("Expected Russian phrase, received: $transcript", transcript.contains("проверка", ignoreCase = true) && transcript.contains("связи", ignoreCase = true))
                assertTrue("The first word must be preserved: $transcript", engine.snapshot.messages.first().text.startsWith("Проверка", ignoreCase = true))
                assertTrue("Each recognized phrase must begin with a capital letter",
                    engine.snapshot.messages.isNotEmpty() && engine.snapshot.messages.all { it.text.first(Char::isLetter).isUpperCase() })
                assertTrue(engine.snapshot.messages.all { it.timeMillis > 0 })
                val widget = TranscriptWidget.views(instrumentation.targetContext)
                    .apply(instrumentation.targetContext, android.widget.FrameLayout(instrumentation.targetContext))
                assertTrue(widget.findViewById<android.widget.TextView>(R.id.transcript_widget_text).text.toString()
                    .contains(engine.snapshot.messages.last().text))
                engine.stop()
                assertFalse(engine.enabled)
            }
        } finally {
            instrumentation.runOnMainSync {
                detector.setActive(false)
                detector.setSquelchEnabled(previous)
                if (engine.enabled) engine.stop()
            }
            val stoppedDeadline = SystemClock.elapsedRealtime() + 30_000
            while (SystemClock.elapsedRealtime() < stoppedDeadline) {
                var stoppedNow = false
                instrumentation.runOnMainSync { stoppedNow = !engine.busy }
                if (stoppedNow) break
                SystemClock.sleep(50)
            }
            instrumentation.runOnMainSync {
                assertFalse("Recognizer must release the model", engine.busy)

            }
        }
    }
}
