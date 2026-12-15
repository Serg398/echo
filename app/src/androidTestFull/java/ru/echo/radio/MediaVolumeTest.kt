package ru.echo.radio

import android.media.AudioManager
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.View
import android.widget.FrameLayout
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicReference

@androidx.media3.common.util.UnstableApi
@RunWith(AndroidJUnit4::class)
class MediaVolumeTest {
    @Test fun systemVolumeUpdatesActivityAndBothWidgetsIncludingInBackground() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val audio = context.getSystemService(AudioManager::class.java)
        val original = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        val audible = original.takeIf { it > 0 } ?: (audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC) / 16).coerceAtLeast(1)
        val changes = AtomicReference<Boolean?>(null)
        var unsubscribe: (() -> Unit)? = null
        fun volume(value: Int) {
            // OEM audio hardening can silently ignore `cmd media_session volume --set`.
            // Exercise the same volume key path as the user instead.
            repeat(64) {
                val current = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                if (current == value) return
                val key = if (current > value) "KEYCODE_VOLUME_DOWN" else "KEYCODE_VOLUME_UP"
                ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(
                    "input keyevent $key")).use { it.readBytes() }
                SystemClock.sleep(100)
            }
            fail("Volume keys did not reach $value")
        }
        fun awaitMuted(expected: Boolean) {
            val deadline = SystemClock.elapsedRealtime() + 5000
            while (changes.get() != expected && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(50)
            assertEquals("System volume change must be observed without polling", expected, changes.get())
        }
        fun assertWidgets(expected: Boolean) = instrumentation.runOnMainSync {
            val visibility = if (expected) View.VISIBLE else View.GONE
            val radio = RadioWidget.views(context).apply(context, FrameLayout(context))
            val transcript = TranscriptWidget.views(context).apply(context, FrameLayout(context))
            assertEquals(visibility, radio.findViewById<View>(R.id.widget_muted).visibility)
            assertEquals(visibility, transcript.findViewById<View>(R.id.transcript_widget_muted).visibility)
        }
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                instrumentation.runOnMainSync { unsubscribe = MediaVolume.get(context).observe { changes.set(it) } }
                for (level in listOf(0, audible, 0)) {
                    volume(level)
                    awaitMuted(level == 0)
                    scenario.onActivity {
                        assertEquals(if (level == 0) View.VISIBLE else View.GONE,
                            it.findViewById<View>(R.id.volume_muted).visibility)
                    }
                    assertWidgets(level == 0)
                }
                scenario.moveToState(Lifecycle.State.CREATED)
                volume(audible)
                awaitMuted(false)
                assertWidgets(false)
                volume(0)
                awaitMuted(true)
                assertWidgets(true)
                scenario.moveToState(Lifecycle.State.RESUMED)
                scenario.onActivity { assertEquals(View.VISIBLE, it.findViewById<View>(R.id.volume_muted).visibility) }
            }
        } finally {
            volume(original)
            instrumentation.runOnMainSync { unsubscribe?.invoke() }
        }
    }
}
