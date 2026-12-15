package ru.echo.radio

import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TranscriptListViewTest {
    @Test fun receiverAndTranscriptSplitByOrientationAndReceiverFillsScreenWhenHidden() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            for (landscape in listOf(false, true)) {
                val configuration = android.content.res.Configuration(instrumentation.targetContext.resources.configuration)
                configuration.orientation = if (landscape) android.content.res.Configuration.ORIENTATION_LANDSCAPE
                    else android.content.res.Configuration.ORIENTATION_PORTRAIT
                val context = instrumentation.targetContext.createConfigurationContext(configuration)
                val root = android.view.LayoutInflater.from(context).inflate(R.layout.activity_main, null) as RadioLayout
                val density = context.resources.displayMetrics.density
                fun measure() {
                    root.measure(android.view.View.MeasureSpec.makeMeasureSpec(((if (landscape) 800 else 400) * density).toInt(), android.view.View.MeasureSpec.EXACTLY),
                        android.view.View.MeasureSpec.makeMeasureSpec(((if (landscape) 400 else 800) * density).toInt(), android.view.View.MeasureSpec.EXACTLY))
                    root.layout(0, 0, root.measuredWidth, root.measuredHeight)
                }
                fun export(suffix: String) {
                    val preview = android.graphics.Bitmap.createBitmap(root.width, root.height, android.graphics.Bitmap.Config.ARGB_8888)
                    val canvas = android.graphics.Canvas(preview)
                    canvas.drawColor(context.getColor(R.color.background))
                    root.draw(canvas)
                    val orientation = if (landscape) "landscape" else "portrait"
                    java.io.File(context.getExternalFilesDir(null), "echo-$orientation$suffix.png")
                        .outputStream().use { preview.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                    preview.recycle()
                }
                root.showTranscript(true, animate = false)
                measure()
                val body = root.findViewById<RadioBodyLayout>(R.id.radio_body)
                val receiver = root.findViewById<android.view.View>(R.id.radio_identity_area)
                val transcript = root.findViewById<android.view.View>(R.id.lower_half)
                if (landscape) {
                    val available = body.width - body.paddingLeft - body.paddingRight
                    assertEquals(available / 2, receiver.width)
                    assertEquals(available - receiver.width, transcript.width)
                    assertEquals(receiver.right, transcript.left)
                    val player = root.findViewById<android.view.View>(R.id.player_panel)
                    assertEquals("Landscape player must start at the top", 0, player.top)
                } else {
                    val available = body.height - body.paddingTop - body.paddingBottom
                    assertEquals(available / 2, receiver.height)
                    assertEquals(available - receiver.height, transcript.height)
                    assertEquals(receiver.bottom, transcript.top)
                }
                root.showTranscript(false, animate = false)
                measure()
                assertEquals(android.view.View.GONE, transcript.visibility)
                export("-radio")
                assertEquals(body.width - body.paddingLeft - body.paddingRight, receiver.width)
                assertEquals(body.height - body.paddingTop - body.paddingBottom, receiver.height)
                assertTrue(kotlin.math.abs((receiver.left + receiver.right) - (body.paddingLeft + body.width - body.paddingRight)) <= 1)
                if (landscape) {
                    assertTrue(kotlin.math.abs((receiver.top + receiver.bottom) - (body.paddingTop + body.height - body.paddingBottom)) <= 1)
                } else {
                    assertEquals(body.paddingTop, receiver.top)
                }
                root.showTranscript(true, animate = false)
                measure()
                assertEquals(android.view.View.VISIBLE, transcript.visibility)
                val list = root.findViewById<TranscriptListView>(R.id.transcript_messages)
                list.submit(List(12) { TranscriptionEngine.Message(it.toLong(), 1_700_000_000_000 + it * 1000,
                    "Проверка связи. Эхо на приёме.") })
                measure()
                export("")
            }
        }
    }

    @Test fun historyScrollsInsideFixedFrameWithoutGrowingThePage() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val context = instrumentation.targetContext
            val root = android.view.LayoutInflater.from(context).inflate(R.layout.activity_main, null) as RadioLayout
            root.showTranscript(true, false)
            val list = root.findViewById<TranscriptListView>(R.id.transcript_messages)
            val scroll = root.findViewById<android.widget.ScrollView>(R.id.transcript_scroll)
            val density = context.resources.displayMetrics.density
            fun measure() {
                root.measure(android.view.View.MeasureSpec.makeMeasureSpec((400 * density).toInt(), android.view.View.MeasureSpec.EXACTLY),
                    android.view.View.MeasureSpec.makeMeasureSpec((800 * density).toInt(), android.view.View.MeasureSpec.EXACTLY))
                root.layout(0, 0, root.measuredWidth, root.measuredHeight)
            }
            measure()
            val upper = root.findViewById<android.view.View>(R.id.upper_half)
            val lower = root.findViewById<android.view.View>(R.id.lower_half)
            val body = root.findViewById<RadioBodyLayout>(R.id.radio_body)
            assertEquals("Transcript must be inside the radio body", body, lower.parent)
            val playerPanel = root.findViewById<android.view.View>(R.id.player_panel)
            val upperContent = (upper as android.widget.FrameLayout).getChildAt(0)
            assertEquals("Player must fill the upper half without an empty gap", upperContent.height, playerPanel.bottom)
            val panelHeight = root.findViewById<android.view.View>(R.id.transcript_panel).height
            val panelBottom = root.findViewById<android.view.View>(R.id.transcript_panel).bottom
            val settings = root.findViewById<android.view.View>(R.id.settings_button)
            val settingsTop = settings.top
            list.submit(List(100) { TranscriptionEngine.Message(it.toLong(), 1_700_000_000_000 + it * 1000,
                "Проверка связи. Сообщение эфира для проверки прокрутки списка.") })
            measure()
            assertTrue(panelHeight > 0)
            assertEquals(panelHeight, root.findViewById<android.view.View>(R.id.transcript_panel).height)
            assertTrue("Divider and transcript must fit inside their shared area", panelHeight <= lower.height)
            assertEquals(panelBottom, root.findViewById<android.view.View>(R.id.transcript_panel).bottom)
            assertEquals(settingsTop, settings.top)
            assertTrue(scroll.canScrollVertically(1))
            scroll.scrollTo(0, (400 * density).toInt())
            assertTrue(scroll.scrollY > 0)
            assertEquals(0, root.scrollY)
            scroll.scrollTo(0, 0)
            val preview = android.graphics.Bitmap.createBitmap(root.width, root.height, android.graphics.Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(preview)
            canvas.drawColor(context.getColor(R.color.background))
            root.draw(canvas)
            java.io.File(context.getExternalFilesDir(null), "echo-layout-preview.png").outputStream().use {
                preview.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
            }
            preview.recycle()
        }
    }

    @Test fun newestMessageIsHighlightedAndExistingRowsAreReused() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val list = TranscriptListView(instrumentation.targetContext)
            val first = TranscriptionEngine.Message(1, 1_700_000_000_000, "Проверка связи")
            val second = TranscriptionEngine.Message(2, 1_700_000_005_000, "ЭХО на связи")
            list.submit(listOf(first))
            val originalRow = list.getChildAt(0)
            list.submit(listOf(first, second))
            assertEquals(2, list.childCount)
            assertSame(originalRow, list.getChildAt(1))
            assertTrue(list.getChildAt(0).isSelected)
            assertFalse(list.getChildAt(1).isSelected)
            assertEquals(second.text, list.getChildAt(0).findViewById<TextView>(R.id.message_text).text.toString())
            assertTrue(list.getChildAt(0).findViewById<TextView>(R.id.message_time).text.matches(Regex("\\d{2}:\\d{2}:\\d{2}")))
            assertNotEquals(list.getChildAt(0).findViewById<TextView>(R.id.message_text).currentTextColor,
                list.getChildAt(1).findViewById<TextView>(R.id.message_text).currentTextColor)
            list.submit(emptyList())
            assertEquals(0, list.childCount)
        }
    }
}
