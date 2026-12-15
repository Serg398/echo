package ru.echo.radio

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Rect
import android.os.SystemClock
import android.view.View
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@androidx.media3.common.util.UnstableApi
@RunWith(AndroidJUnit4::class)
class ChannelPickerAreaTest {
    @Test fun pickerReplacesOnlyIdentityAndKeepsTranscriptVisible() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val preferences = context.getSharedPreferences("radio", 0)
        val hadRequest = preferences.contains("transcription_requested")
        val engine = TranscriptionEngine.get(context)
        val requested = engine.requested
        try {
            instrumentation.runOnMainSync { engine.setRequested(BuildConfig.SPEECH_RECOGNITION) }
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                for (orientation in listOf(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE)) {
                    scenario.onActivity { it.requestedOrientation = orientation }
                    val expected = if (orientation == ActivityInfo.SCREEN_ORIENTATION_PORTRAIT)
                        Configuration.ORIENTATION_PORTRAIT else Configuration.ORIENTATION_LANDSCAPE
                    val deadline = SystemClock.elapsedRealtime() + 5000
                    var ready = false
                    while (!ready && SystemClock.elapsedRealtime() < deadline) {
                        scenario.onActivity { ready = it.resources.configuration.orientation == expected && it.findViewById<View>(R.id.radio_body).isLaidOut }
                        SystemClock.sleep(50)
                    }
                    assertTrue(ready)
                    scenario.onActivity { it.showChannelPicker() }
                    instrumentation.waitForIdleSync()
                    scenario.onActivity { activity ->
                        val body = activity.findViewById<View>(R.id.radio_body)
                        val area = activity.findViewById<View>(R.id.radio_identity_area)
                        val picker = activity.findViewById<View>(R.id.channel_picker)
                        assertTrue(body.isShown)
                        assertTrue(picker.isShown)
                        assertEquals(View.GONE, activity.findViewById<View>(R.id.radio_identity_content).visibility)
                        val bounds = Rect().also { area.getGlobalVisibleRect(it) }
                        assertSame(area, picker.parent)
                        assertTrue(bounds.contains(Rect().also { picker.getGlobalVisibleRect(it) }))
                        if (BuildConfig.SPEECH_RECOGNITION) {
                            val text = activity.findViewById<View>(activity.resources.getIdentifier("transcript_panel", "id", activity.packageName))
                            assertTrue("Transcript must remain visible while choosing a channel", text.isShown)
                            assertFalse(Rect.intersects(bounds, Rect().also { text.getGlobalVisibleRect(it) }))
                            val length = if (expected == Configuration.ORIENTATION_LANDSCAPE) area.width else area.height
                            val total = if (expected == Configuration.ORIENTATION_LANDSCAPE) body.width else body.height
                            assertEquals(total / 2, length)
                        } else {
                            assertEquals(body.width, area.width)
                            assertEquals(body.height, area.height)
                        }
                        activity.findViewById<View>(R.id.channels_toggle).performClick()
                        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.radio_identity_content).visibility)
                    }
                }
            }
        } finally {
            instrumentation.runOnMainSync {
                engine.setRequested(requested)
                if (!hadRequest) preferences.edit().remove("transcription_requested").commit()
            }
        }
    }
}
