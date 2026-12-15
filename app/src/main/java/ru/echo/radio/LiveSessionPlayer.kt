package ru.echo.radio

import androidx.media3.common.ForwardingSimpleBasePlayer
import androidx.media3.common.Player

/** Some launchers show Play for BUFFERING. Keep Pause while a live stream is requested. */
@androidx.media3.common.util.UnstableApi
internal class LiveSessionPlayer(private val source: Player, private val context: android.content.Context) : ForwardingSimpleBasePlayer(source) {
    override fun getState(): State {
        val state = super.getState()
        val status = StreamPresentation.status(context, source)
        val metadata = (source.currentMediaItem?.mediaMetadata ?: source.mediaMetadata).buildUpon()
            .setSubtitle(status).setArtist(status).setDisplayTitle(source.currentMediaItem?.mediaMetadata?.title)
            .setExtras(android.os.Bundle().apply {
                putBoolean(StreamPresentation.PLAYING, source.isPlaying)
                putInt(StreamPresentation.STATE, source.playbackState)
                putBoolean(StreamPresentation.ERROR, source.playerError != null)
            }).build()
        val builder = state.buildUpon().setPlaylist(state.timeline, state.currentTracks, metadata)
        if (source.playWhenReady && source.mediaItemCount > 0) {
            builder.setPlayerError(null).setPlaybackState(Player.STATE_READY).setIsLoading(false)
        }
        return builder.build()
    }
}
