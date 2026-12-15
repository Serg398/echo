package ru.echo.radio

import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.os.SystemClock
import android.view.View
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.StreamMetadata
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean

@androidx.media3.common.util.UnstableApi
@RunWith(AndroidJUnit4::class)
class LiteEditionTest {
    @Test fun independentAppHasNoRecognizerTextControlsOrTranscriptWidget() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        assertEquals("ru.echo.radio.lite", context.packageName)
        assertFalse(BuildConfig.SPEECH_RECOGNITION)
        assertEquals("Эхо Lite", context.getString(R.string.app_name))
        assertFalse(context.assets.list("models").orEmpty().contains("gigaam-v4-ctc-e2e"))
        @Suppress("DEPRECATION")
        val receivers = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_RECEIVERS).receivers.orEmpty()
        assertTrue(receivers.any { it.name == RadioWidget::class.java.name })
        assertFalse(receivers.any { it.name.endsWith(".TranscriptWidget") })
        val engine = TranscriptionEngine.get(context)
        engine.setRequested(true)
        engine.setPlaybackActive(true)
        assertFalse(engine.requested)
        assertFalse(engine.enabled)
        assertFalse(engine.busy)
        instrumentation.runOnMainSync {
            // Export the actual Lite layout for launchers that use static previews.
            val remote = android.widget.RemoteViews(context.packageName, R.layout.radio_widget).apply {
                setTextViewText(R.id.widget_name, context.getString(R.string.channel_placeholder))
                setTextViewText(R.id.widget_status, context.getString(R.string.playing))
                setImageViewResource(R.id.widget_dot, R.drawable.widget_dot_live)
                setImageViewResource(R.id.widget_toggle, R.drawable.ic_widget_pause)
            }
            val view = remote.apply(context, android.widget.FrameLayout(context))
            val density = context.resources.displayMetrics.density
            val width = (300 * density).toInt()
            val height = (64 * density).toInt()
            view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
            view.layout(0, 0, width, height)
            val bitmap = android.graphics.Bitmap.createBitmap(width, height, android.graphics.Bitmap.Config.ARGB_8888)
            view.draw(android.graphics.Canvas(bitmap))
            java.io.File(context.getExternalFilesDir(null), "radio-widget-preview.png").outputStream().use {
                bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
            }
            bitmap.recycle()
        }
        var symbolSize: Pair<Int, Int>? = null
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            for (orientation in listOf(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE)) {
                scenario.onActivity { it.requestedOrientation = orientation }
                SystemClock.sleep(500)
                instrumentation.waitForIdleSync()
                scenario.onActivity { activity ->
                    val symbol = activity.findViewById<View>(R.id.radio_symbol)
                    val actualSymbolSize = symbol.width to symbol.height
                    if (symbolSize == null) symbolSize = actualSymbolSize
                    else assertEquals("Lite logo must keep the same size in both orientations", symbolSize, actualSymbolSize)
                    assertEquals(0, activity.resources.getIdentifier("transcript_toggle", "id", activity.packageName))
                    assertEquals(0, activity.resources.getIdentifier("lower_half", "id", activity.packageName))
                    assertTrue(activity.findViewById<View>(R.id.squelch_toggle).isShown)
                    val root = activity.findViewById<RadioLayout>(R.id.root)
                    val radio = activity.findViewById<View>(R.id.upper_half)
                    if (root.orientation == android.widget.LinearLayout.HORIZONTAL)
                        assertEquals(root.width - root.paddingLeft - root.paddingRight, radio.width)
                    else assertEquals(root.height - root.paddingTop - root.paddingBottom, radio.height)
                }
                instrumentation.uiAutomation.takeScreenshot()?.let { bitmap ->
                    val suffix = if (orientation == ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE) "landscape" else "portrait"
                    java.io.File(context.getExternalFilesDir(null), "lite-screen-$suffix.png").outputStream().use {
                        bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
                    }
                    bitmap.recycle()
                }
            }
        }
    }

    @Test fun liteKeepsSpeechDetectionAndSquelchWithoutLoadingGigaAm() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val detector = SpeechDetector.get(instrumentation.targetContext)
        val engine = TranscriptionEngine.get(instrumentation.targetContext)
        val speechDetected = AtomicBoolean()
        val failed = AtomicBoolean()
        val observer: (SpeechDetector.State) -> Unit = {
            if (it == SpeechDetector.State.SPEECH) speechDetected.set(true)
            if (it == SpeechDetector.State.ERROR) failed.set(true)
        }
        instrumentation.runOnMainSync {
            detector.observe(observer)
            detector.setSquelchEnabled(true)
            detector.setActive(true)
        }
        val processor = TranscriptionAudioProcessor(engine, detector)
        processor.configure(AudioFormat(44100, 2, C.ENCODING_PCM_16BIT))
        processor.flush(StreamMetadata.DEFAULT)
        fun feed(bytes: ByteArray): ByteArray {
            var last = ByteArray(0)
            for (offset in bytes.indices step 3528) {
                processor.queueInput(ByteBuffer.wrap(bytes.copyOfRange(offset, minOf(offset + 3528, bytes.size))))
                val output = processor.output
                last = ByteArray(output.remaining()).also { output.get(it) }
                SystemClock.sleep(20)
            }
            return last
        }
        try {
            feed(instrumentation.context.assets.open("russian-speech.pcm").use { it.readBytes() })
            assertTrue("Lite must retain speech detection", speechDetected.get())
            assertFalse("Silero must load without GigaAM", failed.get())
            assertTrue(feed(ByteArray(44100 * 4 * 2)).all { it == 0.toByte() })
            assertFalse(engine.enabled)
            assertFalse(engine.busy)
        } finally {
            instrumentation.runOnMainSync {
                detector.setActive(false)
                detector.setSquelchEnabled(false)
                detector.removeObserver(observer)
            }
        }
    }
}
