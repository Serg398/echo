package ru.echo.radio

import android.content.Context
import androidx.media3.common.Player

/** System media controls reflect playback intent; app indicators reflect the actual stream. */
@androidx.media3.common.util.UnstableApi
internal object StreamPresentation {
    const val PLAYING = "ru.echo.radio.actual_playing"
    const val STATE = "ru.echo.radio.actual_state"
    const val ERROR = "ru.echo.radio.actual_error"

    fun status(context: Context, player: Player): String = context.getString(when {
        player.isPlaying -> R.string.playing
        player.playWhenReady && player.mediaItemCount > 0 -> R.string.reconnecting
        else -> R.string.disconnected
    })
}

@get:androidx.media3.common.util.UnstableApi
internal val Player.isStreamPlaying: Boolean
    get() = mediaMetadata.extras?.let { if (it.containsKey(StreamPresentation.PLAYING)) it.getBoolean(StreamPresentation.PLAYING) else null } ?: isPlaying

@get:androidx.media3.common.util.UnstableApi
internal val Player.streamPlaybackState: Int
    get() = mediaMetadata.extras?.let { if (it.containsKey(StreamPresentation.STATE)) it.getInt(StreamPresentation.STATE) else null } ?: playbackState

@get:androidx.media3.common.util.UnstableApi
internal val Player.hasStreamError: Boolean
    get() = mediaMetadata.extras?.let { if (it.containsKey(StreamPresentation.ERROR)) it.getBoolean(StreamPresentation.ERROR) else null } ?: (playerError != null)
