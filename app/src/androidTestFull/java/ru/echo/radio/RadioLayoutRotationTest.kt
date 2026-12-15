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
    @Test fun logoNameAndStatusMoveTogetherDuringBothLandscapeTransitions() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val preferences = context.getSharedPreferences("radio", 0)
        val hadRequest = preferences.contains("transcription_requested")
        val requested = preferences.getBoolean("transcription_requested", false)
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
                val deadline = SystemClock.elapsedRealtime() + 5000
                var landscape = false
                while (!landscape && SystemClock.elapsedRealtime() < deadline) {
                    scenario.onActivity {
                        landscape = it.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE &&
                            it.findViewById<RadioBodyLayout>(R.id.radio_body).orientation == android.widget.LinearLayout.HORIZONTAL
                    }
                    SystemClock.sleep(50)
                }
                assertTrue(landscape)
                scenario.onActivity {
                    if (it.findViewById<View>(R.id.lower_half).visibility == View.VISIBLE)
                        it.findViewById<View>(R.id.transcript_toggle).performClick()
                }
                SystemClock.sleep(500)
                repeat(2) {
                    val frames = mutableListOf<List<Float>>()
                    lateinit var observer: android.view.ViewTreeObserver.OnPreDrawListener
                    scenario.onActivity { activity ->
                        fun center(view: View): Float {
                            val location = IntArray(2)
                            view.getLocationOnScreen(location)
                            return location[0] + view.width / 2f
                        }
                        val group = activity.findViewById<View>(R.id.radio_identity_group)
                        observer = android.view.ViewTreeObserver.OnPreDrawListener {
                            frames.add(listOf(center(activity.findViewById(R.id.radio_symbol)),
                                center(activity.findViewById(R.id.channel_name)),
                                center(activity.findViewById<View>(R.id.indicator_label).parent as View)))
                            true
                        }
                        group.viewTreeObserver.addOnPreDrawListener(observer)
                        activity.findViewById<View>(R.id.transcript_toggle).performClick()
                    }
                    SystemClock.sleep(700)
                    scenario.onActivity { activity ->
                        activity.findViewById<View>(R.id.radio_identity_group).viewTreeObserver.removeOnPreDrawListener(observer)
                        assertTrue("Must sample the transition, not just its final frame", frames.size >= 3)
                        assertTrue("Identity must actually move", frames.maxOf { it[0] } - frames.minOf { it[0] } > 40)
                        frames.forEach { centers ->
                            assertTrue("Logo, name and status must retain a shared center: $centers",
                                centers.max() - centers.min() <= 2f)
                        }
                    }
                }
            }
        } finally {
            instrumentation.runOnMainSync {
                TranscriptionEngine.get(context).setRequested(requested)
                if (!hadRequest) preferences.edit().remove("transcription_requested").commit()
            }
        }
    }

    @Test fun portraitLandscapePortraitKeepsControlsInsideRadioWithAndWithoutTranscript() {
        var symbolSize: Pair<Int, Int>? = null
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
                        val layoutDeadline = SystemClock.elapsedRealtime() + 5000
                        var settled = false
                        while (!settled && SystemClock.elapsedRealtime() < layoutDeadline) {
                            scenario.onActivity { activity ->
                                val body = activity.findViewById<RadioBodyLayout>(R.id.radio_body)
                                val identity = activity.findViewById<View>(R.id.radio_identity_content)
                                val horizontal = body.orientation == android.widget.LinearLayout.HORIZONTAL
                                val size = if (horizontal) body.width else body.height
                                val actual = if (horizontal) identity.width else identity.height
                                settled = size > 0 && actual == if (visible) size / 2 else size
                            }
                            if (!settled) SystemClock.sleep(50)
                        }
                        assertTrue("Radio body transition did not settle", settled)
                        scenario.onActivity { activity ->
                            val symbol = activity.findViewById<View>(R.id.radio_symbol)
                            val actualSymbolSize = symbol.width to symbol.height
                            if (symbolSize == null) symbolSize = actualSymbolSize
                            else assertEquals("Logo size must stay fixed through toggles and rotations", symbolSize, actualSymbolSize)
                            val root = activity.findViewById<RadioLayout>(R.id.root)
                            val upper = activity.findViewById<View>(R.id.upper_half)
                            val available = if (root.orientation == android.widget.LinearLayout.HORIZONTAL)
                                root.width - root.paddingLeft - root.paddingRight
                                else root.height - root.paddingTop - root.paddingBottom
                            val actualSize = if (root.orientation == android.widget.LinearLayout.HORIZONTAL) upper.width else upper.height
                            assertEquals("Radio card must always fill the screen", available, actualSize)
                            val body = activity.findViewById<RadioBodyLayout>(R.id.radio_body)
                            val identity = activity.findViewById<View>(R.id.radio_identity_content)
                            val bodySize = if (body.orientation == android.widget.LinearLayout.HORIZONTAL) body.width else body.height
                            val identitySize = if (body.orientation == android.widget.LinearLayout.HORIZONTAL) identity.width else identity.height
                            assertEquals(if (visible) bodySize / 2 else bodySize, identitySize)
                            val bounds = Rect().also { upper.getGlobalVisibleRect(it) }
                            for (id in listOf(R.id.player_panel, R.id.play_button, R.id.squelch_toggle, R.id.transcript_toggle)) {
                                val view = activity.findViewById<View>(id)
                                val actual = Rect()
                                assertTrue(view.getGlobalVisibleRect(actual))
                                assertEquals("Control must not be vertically clipped: $id", view.height, actual.height())
                                assertTrue("Control must stay inside the upper area: $id", bounds.contains(actual))
                            }
                            val hero = activity.findViewById<View>(R.id.radio_identity_content)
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
