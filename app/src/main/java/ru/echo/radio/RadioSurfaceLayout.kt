package ru.echo.radio

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import android.view.ViewTreeObserver
import android.widget.LinearLayout

/** A fixed physical halo belongs to the card, not to the resizable logo cell. */
class RadioSurfaceLayout(context: Context, attrs: AttributeSet? = null) : LinearLayout(context, attrs) {
    private val radius = resources.getDimension(R.dimen.radio_glow_radius)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(0f, 0f, radius,
            intArrayOf(context.getColor(R.color.radio_glow_inner), context.getColor(R.color.radio_glow_middle), 0),
            floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
    }
    private val bounds = Rect()
    private var onAir = false
    private var centerX = Float.NaN
    private var centerY = Float.NaN
    private var glowVisible = false
    private val positionObserver = ViewTreeObserver.OnPreDrawListener {
        updateCenter()
        true
    }

    fun setOnAir(value: Boolean) {
        if (onAir == value) return
        onAir = value
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        viewTreeObserver.addOnPreDrawListener(positionObserver)
    }

    override fun onDetachedFromWindow() {
        viewTreeObserver.removeOnPreDrawListener(positionObserver)
        super.onDetachedFromWindow()
    }

    private fun updateCenter() {
        val symbol = findViewById<View>(R.id.radio_symbol)
        val visible = onAir && symbol != null && visibleInsideSurface(symbol)
        if (visible) {
            bounds.set(0, 0, symbol.width, symbol.height)
            offsetDescendantRectToMyCoords(symbol, bounds)
            val x = bounds.exactCenterX()
            val y = bounds.top + bounds.height() * resources.getInteger(R.integer.radio_glow_center_percent) / 100f
            if (x != centerX || y != centerY) {
                centerX = x
                centerY = y
                invalidate()
            }
        }
        if (glowVisible != visible) {
            glowVisible = visible
            invalidate()
        }
    }

    private fun visibleInsideSurface(symbol: View): Boolean {
        var current: View? = symbol
        while (current != null) {
            if (current.visibility != VISIBLE) return false
            if (current === this) return true
            current = current.parent as? View
        }
        return false
    }

    override fun dispatchDraw(canvas: Canvas) {
        updateCenter()
        if (glowVisible) {
            val saved = canvas.save()
            canvas.translate(centerX, centerY)
            canvas.drawCircle(0f, 0f, radius, paint)
            canvas.restoreToCount(saved)
        }
        super.dispatchDraw(canvas)
    }
}
