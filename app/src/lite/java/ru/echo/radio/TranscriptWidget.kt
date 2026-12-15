package ru.echo.radio

import android.content.Context

/** No transcript widget is registered in the Lite manifest. */
@Suppress("UNUSED_PARAMETER")
internal object TranscriptWidget {
    fun observe(context: Context, engine: TranscriptionEngine): (() -> Unit)? = null
    fun updateAll(context: Context) = Unit
    fun publishPlayback(context: Context, requested: Boolean, playing: Boolean) = Unit
}
