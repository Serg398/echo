package ru.echo.radio

import androidx.media3.common.Player

internal enum class PlaybackStatus {
    PLAYING, RECONNECTING, ERROR, CONNECTING, BUFFERING, AUDIO_FOCUS, OUTPUT_UNAVAILABLE,
    ENDED, WAITING, MISSING_URL, DISCONNECTED;

    companion object {
        fun resolve(isPlaying: Boolean, playWhenReady: Boolean, state: Int, suppression: Int,
            hasError: Boolean, configured: Boolean): PlaybackStatus = when {
            isPlaying -> PLAYING
            hasError && playWhenReady -> RECONNECTING
            hasError -> ERROR
            state == Player.STATE_ENDED -> if (playWhenReady) RECONNECTING else ENDED
            playWhenReady && suppression == Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS -> AUDIO_FOCUS
            playWhenReady && suppression != Player.PLAYBACK_SUPPRESSION_REASON_NONE -> OUTPUT_UNAVAILABLE
            playWhenReady && state == Player.STATE_BUFFERING -> BUFFERING
            playWhenReady && state == Player.STATE_IDLE -> CONNECTING
            playWhenReady -> WAITING
            !configured -> MISSING_URL
            else -> DISCONNECTED
        }
    }
}
