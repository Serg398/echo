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

@RunWith(AndroidJUnit4::class)
class RadioLayoutRotationTest {
    @Test fun portraitLandscapePortraitKeepsControlsInsideRadioWithAndWithoutTranscript() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val preferences = context.getSharedPreferences("radio", 0)
        val hadRequest = preferences.contains("transcription_requested")
        val requested = preferences.getBoolean("transcription_requested", false)
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                for (orientation in listOf(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,
                    ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, ActivityInfo.SCREEN_ORIENTATION_PORTRAIT)) {
                    scenario.onActivity { it.requestedOrientation = orientation }
                    val expected = if (orientation == ActivityInfo.SCREEN_ORIENTATION_PORTRAIT)
                        Configuration.ORIENTATION_PORTRAIT else Configuration.ORIENTATION_LANDSCAPE
                    val deadline = SystemClock.elapsedRealtime() + 5000
                    var ready = false
                    while (!ready && SystemClock.elapsedRealtime() < deadline) {
                        scenario.onActivity { ready = it.resources.configuration.orientation == expected && it.findViewById<View>(R.id.root).isLaidOut }
                        SystemClock.sleep(50)
                    }
                    assertTrue("Rotation did not settle", ready)
                    for (visible in listOf(true, false)) {
                        scenario.onActivity {
                            if ((it.findViewById<View>(R.id.lower_half).visibility == View.VISIBLE) != visible)
                                it.findViewById<View>(R.id.transcript_toggle).performClick()
                        }
                        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
                        scenario.onActivity { activity ->
                            val upper = activity.findViewById<View>(R.id.upper_half)
                            val bounds = Rect().also { upper.getGlobalVisibleRect(it) }
                            for (id in listOf(R.id.player_panel, R.id.play_button, R.id.squelch_toggle, R.id.transcript_toggle)) {
                                val view = activity.findViewById<View>(id)
                                val actual = Rect()
                                assertTrue(view.getGlobalVisibleRect(actual))
                                assertEquals("Control must not be vertically clipped: $id", view.height, actual.height())
                                assertTrue("Control must stay inside the upper area: $id", bounds.contains(actual))
                            }
                            val hero = activity.findViewById<View>(R.id.frequency_content)
                            val heroBounds = Rect().also { hero.getGlobalVisibleRect(it) }
                            for (id in listOf(R.id.radio_symbol, R.id.channel_name, R.id.indicator_label)) {
                                val actual = Rect()
                                assertTrue(activity.findViewById<View>(id).getGlobalVisibleRect(actual))
                                assertTrue("Identity must fit its available area: $id", heroBounds.contains(actual))
                            }
                        }
                    }
                }
            }
        } finally {
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                TranscriptionEngine.get(context).setRequested(requested)
                if (!hadRequest) preferences.edit().remove("transcription_requested").commit()
            }
        }
    }
}
