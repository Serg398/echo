package ru.echo.radio

/** Screen wording is selected directly from playback state, never from another string ID. */
internal data class PlaybackStatusText(val label: Int, val description: Int) {
    companion object {
        val CONTROLLER_ERROR = PlaybackStatusText(R.string.short_error, R.string.connection_error)

        fun from(status: PlaybackStatus): PlaybackStatusText = when (status) {
            PlaybackStatus.PLAYING -> PlaybackStatusText(R.string.playing, R.string.playing)
            PlaybackStatus.RECONNECTING -> PlaybackStatusText(R.string.short_reconnecting, R.string.reconnecting)
            PlaybackStatus.ERROR -> PlaybackStatusText(R.string.short_error, R.string.playback_error)
            PlaybackStatus.CONNECTING -> PlaybackStatusText(R.string.short_connecting, R.string.connecting)
            PlaybackStatus.BUFFERING -> PlaybackStatusText(R.string.short_buffering, R.string.buffering)
            PlaybackStatus.AUDIO_FOCUS -> PlaybackStatusText(R.string.short_waiting, R.string.waiting_audio)
            PlaybackStatus.OUTPUT_UNAVAILABLE -> PlaybackStatusText(R.string.short_waiting, R.string.waiting_output)
            PlaybackStatus.ENDED -> PlaybackStatusText(R.string.short_ended, R.string.stream_ended)
            PlaybackStatus.WAITING -> PlaybackStatusText(R.string.short_waiting, R.string.waiting_playback)
            PlaybackStatus.MISSING_URL -> PlaybackStatusText(R.string.short_missing_url, R.string.missing_url)
            PlaybackStatus.DISCONNECTED -> PlaybackStatusText(R.string.short_offline, R.string.disconnected)
        }
    }
}