package ru.echo.radio

import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.nio.ByteBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(AndroidJUnit4::class)
class TranscriptionStateTest {
    @Test fun recognitionDefaultsOffAndRestoresTheUsersLastChoice() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val preferences = context.getSharedPreferences("radio", android.content.Context.MODE_PRIVATE)
        val hadPrevious = preferences.contains("transcription_requested")
        val previous = preferences.getBoolean("transcription_requested", false)
        try {
            preferences.edit().remove("transcription_requested").commit()
            instrumentation.runOnMainSync {
                val first = TranscriptionEngine(context)
                assertFalse(first.requested)
                assertFalse(first.busy)
                first.setRequested(true)
                assertTrue(first.requested)
                assertFalse("Enabling text without playback must not load a model", first.busy)
                val restored = TranscriptionEngine(context)
                assertTrue("The enabled choice must survive a new engine", restored.requested)
                assertFalse("Restoring the choice must not start recognition without playback", restored.busy)
                restored.setRequested(false)
                assertFalse("The disabled choice must also be saved", TranscriptionEngine(context).requested)
            }
        } finally {
            preferences.edit().apply {
                if (hadPrevious) putBoolean("transcription_requested", previous) else remove("transcription_requested")
            }.commit()
        }
    }

    @Test fun resumeWhilePreviousWorkerIsStoppingStartsNewWorker() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val preferences = instrumentation.targetContext.getSharedPreferences("radio", android.content.Context.MODE_PRIVATE)
        val previousRequest = preferences.getBoolean("transcription_requested", false)
        val hadRequest = preferences.contains("transcription_requested")
        val closing = CountDownLatch(1)
        val releaseClose = CountDownLatch(1)
        val restarted = CountDownLatch(1)
        val instances = AtomicInteger()
        val engine = TranscriptionEngine(instrumentation.targetContext) {
            val first = instances.incrementAndGet() == 1
            if (!first) restarted.countDown()
            object : SpeechDecoder {
                override fun reset() {}
                override fun accept(pcm: ByteArray, sourceRate: Int) = emptyList<String>()
                override fun close() {
                    if (first) { closing.countDown(); check(releaseClose.await(10, TimeUnit.SECONDS)) }
                }
            }
        }
        try {
            instrumentation.runOnMainSync { engine.setRequested(true); engine.setPlaybackActive(true) }
            instrumentation.runOnMainSync { engine.setPlaybackActive(false) }
            assertTrue(closing.await(10, TimeUnit.SECONDS))
            instrumentation.runOnMainSync {
                assertEquals(TranscriptionEngine.State.STOPPING, engine.snapshot.state)
                engine.setPlaybackActive(true)
            }
            releaseClose.countDown()
            assertTrue("Resume was lost while the old worker was stopping", restarted.await(10, TimeUnit.SECONDS))
        } finally {
            releaseClose.countDown()
            instrumentation.runOnMainSync {
                engine.setPlaybackActive(false)
                engine.setRequested(previousRequest)
                if (!hadRequest) preferences.edit().remove("transcription_requested").commit()
            }
        }
    }

    @Test fun clearRejectsResultAlreadyBeingDecoded() = rejectStaleResult(true)
    @Test fun streamDiscontinuityRejectsResultAlreadyBeingDecoded() = rejectStaleResult(false)

    private fun rejectStaleResult(clear: Boolean) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val decoded = CountDownLatch(1)
        val calls = AtomicInteger()
        val engine = TranscriptionEngine(instrumentation.targetContext) {
            object : SpeechDecoder {
                override fun reset() {}
                override fun accept(pcm: ByteArray, sourceRate: Int): List<String> {
                    val first = calls.incrementAndGet() == 1
                    entered.countDown()
                    check(release.await(10, TimeUnit.SECONDS))
                    decoded.countDown()
                    return listOf(if (first) "старая фраза" else "новая фраза")
                }
                override fun close() {}
            }
        }
        try {
            instrumentation.runOnMainSync { engine.start() }
            engine.offer(ByteBuffer.wrap(byteArrayOf(1, 0)), 16000, 1)
            assertTrue(entered.await(10, TimeUnit.SECONDS))
            instrumentation.runOnMainSync { if (clear) engine.clear() else engine.discontinuity() }
            release.countDown()
            assertTrue(decoded.await(10, TimeUnit.SECONDS))
            // A new packet must be decoded and published after the stale result is rejected.
            engine.offer(ByteBuffer.wrap(byteArrayOf(2, 0)), 16000, 1)
            val deadline = SystemClock.elapsedRealtime() + 5000
            var hasNewResult = false
            while (SystemClock.elapsedRealtime() < deadline) {
                instrumentation.runOnMainSync { hasNewResult = engine.snapshot.messages.any { it.text == "Новая фраза" } }
                if (hasNewResult) break
                SystemClock.sleep(20)
            }
            instrumentation.runOnMainSync {
                assertEquals(listOf("Новая фраза"), engine.snapshot.messages.map { it.text })
            }
        } finally {
            release.countDown()
            instrumentation.runOnMainSync { engine.stop() }
        }
    }
}
