package ru.echo.radio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class TranscriptWidgetTest {
    @Test fun widgetPreviewsRenderTheRealLayouts() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        instrumentation.runOnMainSync {
            val provider = android.appwidget.AppWidgetManager.getInstance(context).installedProviders
                .first { it.provider.className == TranscriptWidget::class.java.name }
            assertTrue("The launcher caption must be empty", provider.loadLabel(context.packageManager).isBlank())
            val radio = android.widget.RemoteViews(context.packageName, R.layout.radio_widget).apply {
                setTextViewText(R.id.widget_name, context.getString(R.string.channel_placeholder))
                setTextViewText(R.id.widget_status, context.getString(R.string.playing))
                setImageViewResource(R.id.widget_dot, R.drawable.widget_dot_live)
                setImageViewResource(R.id.widget_toggle, R.drawable.ic_widget_pause)
            }
            val transcript = android.widget.RemoteViews(context.packageName, R.layout.transcript_widget)
            for ((remote, size, name) in listOf(Triple(radio, 300 to 64, "radio-widget-preview.png"),
                Triple(transcript, 360 to 156, "transcript-widget-preview.png"))) {
                val view = remote.apply(context, FrameLayout(context))
                val width = (size.first * context.resources.displayMetrics.density).toInt()
                val height = (size.second * context.resources.displayMetrics.density).toInt()
                view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
                view.layout(0, 0, width, height)
                val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                view.draw(Canvas(bitmap))
                File(context.getExternalFilesDir(null), name).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                bitmap.recycle()
                assertTrue(view.width > 0 && view.height > 0)
            }
        }
    }

    @Test fun remoteViewsShowNewestPhraseStatusAndClearWithoutDemoText() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        instrumentation.runOnMainSync {
            val snapshot = TranscriptionEngine.Snapshot(TranscriptionEngine.State.LISTENING, listOf(
                TranscriptionEngine.Message(1, System.currentTimeMillis() - 60_000, "Предыдущая фраза"),
                TranscriptionEngine.Message(2, System.currentTimeMillis(), "Внимание, проводится проверка связи.")))
            fun render(state: TranscriptionEngine.Snapshot, enabled: Boolean = true, playing: Boolean = true): View =
                TranscriptWidget.render(context, state, enabled, true, playing)
                    .apply(context, FrameLayout(context))
            val view = render(snapshot)
            assertEquals("Внимание, проводится проверка связи.", view.findViewById<TextView>(R.id.transcript_widget_text).text.toString())
            assertEquals(ChannelStore(context).snapshot.selected?.name ?: context.getString(R.string.app_name),
                view.findViewById<TextView>(R.id.transcript_widget_name).text.toString())
            assertEquals(context.getString(R.string.playing), view.findViewById<TextView>(R.id.transcript_widget_status).text.toString())
            assertTrue(view.findViewById<TextView>(R.id.transcript_widget_time).text.isNotBlank())
            assertEquals(context.getString(R.string.reconnecting), render(snapshot, playing = false)
                .findViewById<TextView>(R.id.transcript_widget_status).text.toString())
            val empty = render(snapshot.copy(messages = emptyList()), enabled = false)
            assertEquals(context.getString(R.string.widget_enable_transcription), empty.findViewById<TextView>(R.id.transcript_widget_text).text.toString())
            assertEquals("", empty.findViewById<TextView>(R.id.transcript_widget_time).text.toString())
            val density = context.resources.displayMetrics.density
            for ((widthDp, heightDp) in listOf(360 to 156, 250 to 144)) {
                val width = (widthDp * density).toInt()
                val height = (heightDp * density).toInt()
                view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
                view.layout(0, 0, width, height)
                val text = view.findViewById<TextView>(R.id.transcript_widget_text)
                assertTrue("Text needs room for at least one line", text.height >= text.lineHeight)
                assertTrue("The final line must not be clipped", text.layout.getLineBottom(text.lineCount - 1) <= text.height)
                val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                view.draw(Canvas(bitmap))
                File(context.getExternalFilesDir(null), "transcript-widget-$widthDp.png").outputStream().use {
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
                }
                bitmap.recycle()
            }
        }
    }
}
