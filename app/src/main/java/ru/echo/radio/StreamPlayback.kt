package ru.echo.radio

import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.Player

/** A fresh live connection uses the currently configured URL on every user start. */
internal object StreamPlayback {
    fun validUrl(url: String): Boolean {
        val uri = Uri.parse(url)
        return (uri.scheme == "http" || uri.scheme == "https") && !uri.host.isNullOrBlank() && uri.userInfo == null
    }

    fun start(player: Player, channel: RadioChannel): Boolean {
        if (!prepare(player, channel)) return false
        player.play()
        return true
    }

    fun prepare(player: Player, channel: RadioChannel): Boolean {
        if (!validUrl(channel.url)) return false
        player.setMediaItem(mediaItem(channel))
        player.prepare()
        return true
    }

    fun mediaItem(channel: RadioChannel): MediaItem = MediaItem.Builder().setMediaId(channel.id)
        .setUri(channel.url).setMediaMetadata(RadioMetadata.create(channel)).build()
}
