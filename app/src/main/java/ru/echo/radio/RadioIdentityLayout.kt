package ru.echo.radio

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.widget.LinearLayout

/** Shrinks the decorative symbol before the name, status or playback controls can be clipped. */
class RadioIdentityLayout(context: Context, attrs: AttributeSet? = null) : LinearLayout(context, attrs) {
    private var preferredSymbolSize = 0

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val symbol = findViewById<View>(R.id.radio_symbol)
        if (preferredSymbolSize == 0) preferredSymbolSize = symbol.layoutParams.height
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED) return
        var reserved = paddingTop + paddingBottom
        if (orientation == VERTICAL) {
            for (index in 0 until childCount) {
                val child = getChildAt(index)
                if (child === symbol || child.visibility == GONE) continue
                val params = child.layoutParams as LayoutParams
                reserved += child.measuredHeight + params.topMargin + params.bottomMargin
            }
        }
        val size = minOf(preferredSymbolSize, (MeasureSpec.getSize(heightMeasureSpec) - reserved).coerceAtLeast(0))
        if (symbol.layoutParams.height != size) {
            symbol.layoutParams.apply { width = size; height = size }
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }
    }
}
