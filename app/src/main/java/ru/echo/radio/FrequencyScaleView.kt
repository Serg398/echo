package ru.echo.radio

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View

/** Decorative frequency scale; the stream itself is selected by URL. */
class FrequencyScaleView(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val unit = resources.displayMetrics.density
        val center = width / 2f
        val baseline = height - 8 * unit
        val step = 8 * unit
        val count = (width / step).toInt()
        paint.strokeWidth = unit
        for (i in -count / 2..count / 2) {
            val x = center + i * step
            val fade = (1f - kotlin.math.abs(x - center) / (width / 2f)).coerceIn(0f, 1f)
            val muted = context.getColor(R.color.muted)
            paint.color = Color.argb((40 + 100 * fade).toInt(), Color.red(muted), Color.green(muted), Color.blue(muted))
            val length = if (i % 5 == 0) 22 * unit else 10 * unit
            canvas.drawLine(x, baseline - length, x, baseline, paint)
        }
        paint.color = context.getColor(R.color.amber)
        paint.strokeWidth = 2 * unit
        canvas.drawLine(center, 5 * unit, center, baseline + 4 * unit, paint)
        canvas.drawCircle(center, 4 * unit, 2.5f * unit, paint)
    }
}
