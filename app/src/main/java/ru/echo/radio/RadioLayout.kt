package ru.echo.radio

import android.content.Context
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout

/** Gives the receiver 60% of the space, retaining its size when the transcript is hidden. */
class RadioLayout(context: Context, attrs: AttributeSet? = null) : LinearLayout(context, attrs) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val horizontal = orientation == HORIZONTAL
        gravity = if (horizontal) Gravity.CENTER else Gravity.TOP or Gravity.CENTER_HORIZONTAL
        val available = if (horizontal) MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
            else MeasureSpec.getSize(heightMeasureSpec) - paddingTop - paddingBottom
        val receiverSize = (available * 3L / 5).toInt()
        for (index in 0 until childCount) {
            val child = getChildAt(index)
            val params = child.layoutParams as LayoutParams
            params.weight = 0f
            val size = if (child.id == R.id.upper_half) receiverSize else available - receiverSize
            if (horizontal) {
                params.width = size
                params.height = LayoutParams.MATCH_PARENT
            } else {
                params.width = LayoutParams.MATCH_PARENT
                params.height = size
            }
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    fun showTranscript(visible: Boolean, animate: Boolean) {
        val panel = findViewById<View>(R.id.transcript_panel)
        val half = findViewById<View>(R.id.lower_half)
        val target = if (visible) View.VISIBLE else View.GONE
        if (half.visibility == target && panel.visibility == target) return
        if (animate && orientation == HORIZONTAL && isLaidOut) {
            android.transition.TransitionManager.beginDelayedTransition(this,
                android.transition.AutoTransition().apply {
                    ordering = android.transition.TransitionSet.ORDERING_TOGETHER
                    duration = 280
                    interpolator = android.view.animation.AccelerateDecelerateInterpolator()
                })
        }
        panel.visibility = target
        half.visibility = target
    }
}
