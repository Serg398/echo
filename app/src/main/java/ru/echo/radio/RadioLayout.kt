package ru.echo.radio

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.widget.LinearLayout

/** Owns transitions inside the radio card; playback controls never move out of it. */
class RadioLayout(context: Context, attrs: AttributeSet? = null) : LinearLayout(context, attrs) {
    fun showTranscript(visible: Boolean, animate: Boolean) {
        val panel = findViewById<View>(R.id.transcript_panel)
        val half = findViewById<View>(R.id.lower_half)
        val target = if (visible && BuildConfig.SPEECH_RECOGNITION) View.VISIBLE else View.GONE
        if (half.visibility == target && panel.visibility == target) return
        if (animate && isLaidOut) {
            val body = findViewById<RadioBodyLayout>(R.id.radio_body)
            android.transition.TransitionManager.endTransitions(body)
            val bounds = android.transition.ChangeBounds().apply {
                // The label's own width must not animate independently of the logo.
                if (body.orientation == HORIZONTAL) {
                    excludeChildren(findViewById<View>(R.id.radio_identity_group), true)
                }
            }
            val fade = android.transition.Fade().apply { addTarget(half) }
            android.transition.TransitionManager.beginDelayedTransition(body,
                android.transition.TransitionSet().apply {
                    addTransition(bounds)
                    addTransition(fade)
                    ordering = android.transition.TransitionSet.ORDERING_TOGETHER
                    duration = 320
                    interpolator = android.view.animation.AccelerateDecelerateInterpolator()
                })
        }
        panel.visibility = target
        half.visibility = target
    }
}
