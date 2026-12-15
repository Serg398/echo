package ru.echo.radio

import android.content.Context
import java.nio.ByteBuffer

/** Lite audio pipeline: recognition is unavailable and never starts a worker or model. */
@Suppress("UNUSED_PARAMETER")
class TranscriptionEngine private constructor() {
    enum class State { OFF, STARTING, LISTENING, STOPPING, ERROR }
    data class Message(val id: Long, val timeMillis: Long, val text: String)
    data class Snapshot(val state: State, val messages: List<Message> = emptyList(), val message: Int = 0)
    val requested = false
    val enabled = false
    val busy = false
    val snapshot = Snapshot(State.OFF)
    fun observe(listener: (Snapshot) -> Unit) { listener(snapshot) }
    fun removeObserver(listener: (Snapshot) -> Unit) = Unit
    fun setRequested(value: Boolean) = Unit
    fun setPlaybackActive(value: Boolean) = Unit
    fun clear() = Unit
    fun retry() = Unit
    fun offer(input: ByteBuffer, rate: Int, channels: Int) = Unit
    fun discontinuity() = Unit
    companion object {
        private val instance = TranscriptionEngine()
        fun get(context: Context) = instance
    }
}
