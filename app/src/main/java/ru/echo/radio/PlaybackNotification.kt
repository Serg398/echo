package ru.echo.radio

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import androidx.media3.session.MediaSession

/** The service owns one notification and foreground lifetime, including network outages. */
@androidx.media3.common.util.UnstableApi
internal class PlaybackNotification(private val context: Context) {
    private var artworkData: ByteArray? = null
    private var artwork: android.graphics.Bitmap? = null

    init {
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.app_name), NotificationManager.IMPORTANCE_LOW))
    }

    fun build(session: MediaSession, player: androidx.media3.common.Player, requested: Boolean): Notification {
        // Read ExoPlayer directly: the session wrapper can still hold the previous event snapshot.
        val metadata = player.currentMediaItem?.mediaMetadata ?: player.mediaMetadata
        val data = metadata.artworkData
        if (data !== artworkData) {
            artworkData = data
            artwork = data?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
        }
        val open = PendingIntent.getActivity(context, 0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val action = if (requested) ACTION_PAUSE else ACTION_PLAY
        val toggle = PendingIntent.getService(context, 1, Intent(context, PlaybackService::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(context, 2, Intent(context, PlaybackService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification).setLargeIcon(artwork)
            .setContentTitle(metadata.title ?: context.getString(R.string.app_name))
            .setContentText(StreamPresentation.status(context, player))
            .setContentIntent(open).setOngoing(requested).setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC).setCategory(Notification.CATEGORY_TRANSPORT)
            .setShowWhen(false)
            .addAction(Notification.Action.Builder(if (requested) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                context.getString(if (requested) R.string.stop else R.string.play), toggle).build())
            .addAction(Notification.Action.Builder(android.R.drawable.ic_menu_close_clear_cancel,
                context.getString(R.string.stop), stop).build())
            .setStyle(Notification.MediaStyle().setMediaSession(session.platformToken).setShowActionsInCompactView(0))
            .build()
    }

    companion object {
        const val ID = 1001
        private const val CHANNEL = "echo_playback"
        const val ACTION_PLAY = "ru.echo.radio.PLAY"
        const val ACTION_PAUSE = "ru.echo.radio.PAUSE"
        const val ACTION_STOP = "ru.echo.radio.STOP"
        const val ACTION_KEEP_ALIVE = "ru.echo.radio.KEEP_ALIVE"
    }
}
