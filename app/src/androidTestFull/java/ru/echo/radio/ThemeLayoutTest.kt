package ru.echo.radio

import android.content.res.Configuration
import android.graphics.Rect
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ThemeLayoutTest {
    @Test fun channelButtonMatchesStandardThemeInBothOrientations() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val base = instrumentation.targetContext
            for (landscape in listOf(false, true)) {
                var standard: List<Int>? = null
                for (night in listOf(false, true)) {
                    val config = Configuration(base.resources.configuration).apply {
                        orientation = if (landscape) Configuration.ORIENTATION_LANDSCAPE else Configuration.ORIENTATION_PORTRAIT
                        uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                            if (night) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
                    }
                    val context = ContextThemeWrapper(base.createConfigurationContext(config), R.style.AppTheme)
                    val root = LayoutInflater.from(context).inflate(R.layout.activity_main, null) as RadioLayout
                    root.showTranscript(true, false)
                    val density = context.resources.displayMetrics.density
                    root.measure(View.MeasureSpec.makeMeasureSpec(((if (landscape) 800 else 400) * density).toInt(), View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(((if (landscape) 400 else 800) * density).toInt(), View.MeasureSpec.EXACTLY))
                    root.layout(0, 0, root.measuredWidth, root.measuredHeight)
                    val panel = root.findViewById<android.view.ViewGroup>(R.id.frequency_panel)
                    val button = root.findViewById<TextView>(R.id.channels_toggle)
                    val rect = Rect(0, 0, button.width, button.height)
                    panel.offsetDescendantRectToMyCoords(button, rect)
                    if (landscape) {
                        val transcript = root.findViewById<android.view.View>(R.id.transcript_panel)
                        val transcriptBounds = Rect(0, 0, transcript.width, transcript.height)
                        panel.offsetDescendantRectToMyCoords(transcript, transcriptBounds)
                        assertEquals("Landscape transcript must start beside Channels, without an empty toolbar row",
                            rect.top, transcriptBounds.top)
                    }
                    val actual = listOf(rect.left, rect.top, rect.right, rect.bottom, button.baseline,
                        button.paddingLeft, button.paddingTop, button.paddingRight, button.paddingBottom,
                        button.translationY.toInt())
                    if (night) assertEquals("AMOLED must preserve standard button geometry; landscape=$landscape", standard, actual)
                    else { standard = actual; android.util.Log.i("EchoThemeTest", "landscape=$landscape geometry=$actual") }
                }
            }
        }
    }
}
