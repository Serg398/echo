package ru.echo.radio

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews

/** Shares playback with the app, never creates another player. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class RadioWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { manager.updateAppWidget(it, views(context)) }
    }

    companion object {
        private var requested = false
        private var playing = false
        private var published = false

        fun publish(context: Context, requested: Boolean, playing: Boolean) {
            if (published && this.requested == requested && this.playing == playing) return
            published = true
            this.requested = requested
            this.playing = playing
            updateAll(context)
        }

        fun updateAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, RadioWidget::class.java))
            if (ids.isNotEmpty()) {
                val views = views(context)
                ids.forEach { manager.updateAppWidget(it, views) }
            }
        }

        internal fun views(context: Context): RemoteViews {
            val channel = ChannelStore(context).snapshot.selected
            val status = when {
                channel == null -> R.string.short_missing_url
                playing -> R.string.playing
                requested -> R.string.reconnecting
                else -> R.string.short_offline
            }
            val open = PendingIntent.getActivity(context, 20,
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val toggle = if (channel == null) open else PendingIntent.getForegroundService(context, 21,
                Intent(context, PlaybackService::class.java).setAction(ACTION_TOGGLE),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            return RemoteViews(context.packageName, R.layout.radio_widget).apply {
                setViewVisibility(R.id.widget_muted, if (MediaVolume.get(context).isMuted) android.view.View.VISIBLE else android.view.View.GONE)
                setTextViewText(R.id.widget_name, channel?.name ?: context.getString(R.string.app_name))
                setTextViewText(R.id.widget_status, context.getString(status))
                setImageViewResource(R.id.widget_dot, when {
                    playing -> R.drawable.widget_dot_live
                    requested -> R.drawable.widget_dot_waiting
                    else -> R.drawable.widget_dot_offline
                })
                setImageViewResource(R.id.widget_toggle, if (requested) R.drawable.ic_widget_pause else R.drawable.ic_widget_play)
                setContentDescription(R.id.widget_toggle, context.getString(if (channel == null) R.string.select_channel else if (requested) R.string.stop else R.string.play))
                setOnClickPendingIntent(R.id.widget_root, open)
                setOnClickPendingIntent(R.id.widget_toggle, toggle)
            }
        }

        const val ACTION_TOGGLE = "ru.echo.radio.WIDGET_TOGGLE"
    }
}
