package ru.echo.radio

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.widget.LinearLayout

/** Keeps the identity and scrollable transcript inside the same radio surface. */
class RadioBodyLayout(context: Context, attrs: AttributeSet? = null) : LinearLayout(context, attrs) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val horizontal = orientation == HORIZONTAL
        val identity = findViewById<View>(R.id.radio_identity_area)
        val transcript = findViewById<View>(R.id.lower_half)
        val expanded = transcript.visibility != GONE
        val available = if (horizontal) MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
            else MeasureSpec.getSize(heightMeasureSpec) - paddingTop - paddingBottom
        val identitySize = if (expanded) available / 2 else available
        for (child in listOf(identity, transcript)) {
            val size = if (child === identity) identitySize else available - identitySize
            (child.layoutParams as LayoutParams).apply {
                weight = 0f
                width = if (horizontal) size else LayoutParams.MATCH_PARENT
                height = if (horizontal) LayoutParams.MATCH_PARENT else size
            }
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}
