package ru.echo.radio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RadioGlowTest {
    @Test fun radiusAndSymbolSizeAreIdenticalInPortraitAndLandscape() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val context = instrumentation.targetContext
            val density = context.resources.displayMetrics.density
            val samples = mutableListOf<List<Int>>()
            val widths = mutableListOf<Int>()
            for ((w, h) in listOf(320 to 400, 640 to 180)) {
                val root = RadioSurfaceLayout(context).apply {
                    addView(LayoutInflater.from(context).inflate(R.layout.radio_identity, this, false),
                        android.widget.LinearLayout.LayoutParams(-1, -1))
                }
                val width = (w * density).toInt()
                val height = (h * density).toInt()
                root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
                root.layout(0, 0, width, height)
                val symbol = root.findViewById<ImageView>(R.id.radio_symbol)
                widths.add(symbol.width)
                symbol.setImageDrawable(null)
                val bounds = Rect(0, 0, symbol.width, symbol.height)
                root.offsetDescendantRectToMyCoords(symbol, bounds)
                val centerY = (bounds.top + bounds.height() * context.resources.getInteger(R.integer.radio_glow_center_percent) / 100f).toInt()
                root.setOnAir(true)
                val image = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                root.draw(Canvas(image))
                samples.add(listOf(50, 80, 100, 119, 125).map { distance ->
                    Color.alpha(image.getPixel(bounds.centerX() + (distance * density).toInt(), centerY))
                })
                image.recycle()
            }
            assertEquals("Symbol must retain its size across orientations", widths[0], widths[1])
            samples[0].zip(samples[1]).forEach { (portrait, landscape) ->
                assertEquals("Physical halo falloff must be identical across orientations", portrait.toDouble(), landscape.toDouble(), 1.0)
            }
            assertEquals(0, samples[0].last())
        }
    }

    @Test fun glowExtendsOutsideSymbolAndFadesBeforeContainerEdges() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val context = instrumentation.targetContext
            val root = RadioSurfaceLayout(context).apply {
                addView(LayoutInflater.from(context).inflate(R.layout.radio_identity, this, false),
                    android.widget.LinearLayout.LayoutParams(-1, -1))
            }
            val density = context.resources.displayMetrics.density
            val width = (320 * density).toInt()
            val height = (400 * density).toInt()
            root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
            root.layout(0, 0, width, height)
            val symbol = root.findViewById<ImageView>(R.id.radio_symbol)
            // Isolate the halo from the opaque logo pixels.
            symbol.setImageDrawable(null)
            val bounds = Rect(0, 0, symbol.width, symbol.height)
            root.offsetDescendantRectToMyCoords(symbol, bounds)
            val centerY = (bounds.top + bounds.height() * context.resources.getInteger(R.integer.radio_glow_center_percent) / 100f).toInt()
            val outsideX = (bounds.left - 8 * density).toInt()
            fun render(active: Boolean): Bitmap {
                root.setOnAir(active)
                return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { root.draw(Canvas(it)) }
            }
            val off = render(false)
            val on = render(true)
            assertEquals(0, Color.alpha(off.getPixel(outsideX, centerY)))
            assertTrue("Halo must extend past ImageView bounds", Color.alpha(on.getPixel(outsideX, centerY)) > 0)
            val centerX = bounds.centerX()
            val offset = (symbol.width * 0.3f).toInt()
            assertEquals("Halo must be circular, with equal falloff on both axes",
                Color.alpha(on.getPixel(centerX + offset, centerY)).toDouble(),
                Color.alpha(on.getPixel(centerX, centerY + offset)).toDouble(), 2.0)
            assertEquals("Halo must finish fading at the left edge", 0, Color.alpha(on.getPixel(0, centerY)))
            assertEquals("Halo must finish fading at the right edge", 0, Color.alpha(on.getPixel(width - 1, centerY)))
            for (x in 1 until width) {
                val step = kotlin.math.abs(Color.alpha(on.getPixel(x, centerY)) - Color.alpha(on.getPixel(x - 1, centerY)))
                assertTrue("Halo must have no abrupt cutoff: x=$x, alpha step=$step", step <= 4)
            }
            off.recycle()
            on.recycle()
        }
    }
}
