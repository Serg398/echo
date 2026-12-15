package ru.echo.radio

import android.content.Context

/** Lite audio pipeline: recognition is unavailable and never starts a worker or model. */
@Suppress("UNUSED_PARAMETER")
class TranscriptionEngine private constructor() {
    val requested = false
    val enabled = false
    val busy = false
    fun setRequested(value: Boolean) = Unit
    fun setPlaybackActive(value: Boolean) = Unit
    internal val inputEpoch = -1
    internal fun offer(samples: FloatArray, speech: Boolean, inputEpoch: Int, stream: Int) = Unit
    fun discontinuity() = Unit
    companion object {
        private val instance = TranscriptionEngine()
        fun get(context: Context) = instance
    }
}
