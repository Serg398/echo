package ru.echo.radio

import android.content.Context
import android.util.AttributeSet
import android.widget.LinearLayout
import android.widget.FrameLayout

/** Keeps one fixed logo size while centering the identity group in its available area. */
class RadioIdentityLayout(context: Context, attrs: AttributeSet? = null) : FrameLayout(context, attrs) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val group = findViewById<LinearLayout>(R.id.radio_identity_group)
        val availableWidth = (MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight).coerceAtLeast(0)
        group.layoutParams.width = minOf((280 * resources.displayMetrics.density).toInt(), availableWidth)
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}
