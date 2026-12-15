package ru.echo.radio

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.widget.LinearLayout
import android.widget.Button
import android.widget.TextView

/** Owns transitions inside the radio card; playback controls never move out of it. */
class RadioLayout(context: Context, attrs: AttributeSet? = null) : LinearLayout(context, attrs) {
    private val transcription by lazy { TranscriptionEngine.get(context) }
    private var transcriptVisible = false
    private val transcriptObserver: (TranscriptionEngine.Snapshot) -> Unit = { renderTranscript(it) }

    fun startObserving() = transcription.observe(transcriptObserver)
    fun stopObserving() = transcription.removeObserver(transcriptObserver)

    fun bindControls() {
        val heading = context.getString(R.string.transcript_title)
        val label = android.text.SpannableStringBuilder(heading).append(" ")
        val modelStart = label.length
        label.append(context.getString(R.string.transcript_model_label))
        label.setSpan(android.text.style.ForegroundColorSpan(context.getColor(R.color.muted)), modelStart, label.length, 0)
        label.setSpan(android.text.style.RelativeSizeSpan(0.75f), modelStart, label.length, 0)
        label.setSpan(android.text.style.StyleSpan(android.graphics.Typeface.NORMAL), modelStart, label.length, 0)
        findViewById<TextView>(R.id.transcript_heading).text = label
        transcriptVisible = transcription.requested
        findViewById<android.view.View>(R.id.transcript_toggle).setOnClickListener {
            transcriptVisible = !transcriptVisible
            showTranscript(transcriptVisible, animate = true)
            transcription.setRequested(transcriptVisible)
            renderTranscript(transcription.snapshot)
        }
        findViewById<android.view.View>(R.id.transcript_clear).setOnClickListener { transcription.clear() }
        findViewById<android.view.View>(R.id.transcript_action).setOnClickListener { transcription.retry() }
        renderTranscript(transcription.snapshot)
    }

    private fun renderTranscript(value: TranscriptionEngine.Snapshot) {
        findViewById<android.view.View>(R.id.transcript_toggle).apply {
            isSelected = transcriptVisible
            contentDescription = context.getString(if (transcriptVisible) R.string.transcript_disable else R.string.transcript_enable)
        }
        showTranscript(transcriptVisible, animate = false)
        if (!transcriptVisible) return
        findViewById<TranscriptListView>(R.id.transcript_messages).submit(value.messages)
        findViewById<android.view.View>(R.id.transcript_clear).isEnabled = value.messages.isNotEmpty()
        findViewById<TextView>(R.id.transcript_state).text = when (value.state) {
            TranscriptionEngine.State.OFF -> context.getString(R.string.transcript_start_radio)
            TranscriptionEngine.State.STARTING -> context.getString(R.string.transcript_starting)
            TranscriptionEngine.State.LISTENING -> context.getString(R.string.transcript_listening)
            TranscriptionEngine.State.STOPPING -> context.getString(R.string.transcript_stopping)
            TranscriptionEngine.State.ERROR -> context.getString(value.message)
        }
        findViewById<Button>(R.id.transcript_action).apply {
            visibility = if (value.state == TranscriptionEngine.State.ERROR)
                android.view.View.VISIBLE else android.view.View.GONE
            setText(R.string.transcript_retry)
        }
    }

    fun showTranscript(visible: Boolean, animate: Boolean) {
        val panel = findViewById<View>(R.id.transcript_panel)
        val half = findViewById<View>(R.id.lower_half)
        val target = if (visible) View.VISIBLE else View.GONE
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
