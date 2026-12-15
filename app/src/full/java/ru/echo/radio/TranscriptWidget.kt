package ru.echo.radio

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.text.format.DateFormat
import android.widget.RemoteViews

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class TranscriptWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val views = views(context)
        ids.forEach { manager.updateAppWidget(it, views) }
    }

    companion object {
        private var requested = false
        private var playing = false

        fun observe(context: Context, engine: TranscriptionEngine): () -> Unit {
            val observer: (TranscriptionEngine.Snapshot) -> Unit = { updateAll(context) }
            engine.observe(observer)
            return { engine.removeObserver(observer) }
        }

        fun publishPlayback(context: Context, requested: Boolean, playing: Boolean) {
            if (this.requested == requested && this.playing == playing) return
            this.requested = requested
            this.playing = playing
            updateAll(context)
        }

        fun updateAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, TranscriptWidget::class.java))
            if (ids.isEmpty()) return
            val views = views(context)
            ids.forEach { manager.updateAppWidget(it, views) }
        }

        internal fun views(context: Context): RemoteViews {
            val engine = TranscriptionEngine.get(context)
            return render(context, engine.snapshot, engine.requested, requested, playing)
        }

        internal fun render(context: Context, snapshot: TranscriptionEngine.Snapshot, transcriptionRequested: Boolean,
            playbackRequested: Boolean, playing: Boolean): RemoteViews {
            val message = snapshot.messages.lastOrNull()
            val channel = ChannelStore(context).snapshot.selected
            val status = when {
                channel == null -> R.string.short_missing_url
                playing -> R.string.playing
                playbackRequested -> R.string.reconnecting
                else -> R.string.short_offline
            }
            val text = message?.text
                ?: context.getString(if (!transcriptionRequested) R.string.widget_enable_transcription else R.string.widget_transcript_empty)
            val open = PendingIntent.getActivity(context, 30,
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val toggle = if (channel == null) open else PendingIntent.getForegroundService(context, 31,
                Intent(context, PlaybackService::class.java).setAction(RadioWidget.ACTION_TOGGLE),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            return RemoteViews(context.packageName, R.layout.transcript_widget).apply {
                setViewVisibility(R.id.transcript_widget_muted, if (MediaVolume.get(context).isMuted) android.view.View.VISIBLE else android.view.View.GONE)
                setTextViewText(R.id.transcript_widget_name, channel?.name ?: context.getString(R.string.app_name))
                setTextViewText(R.id.transcript_widget_status, context.getString(status))
                setImageViewResource(R.id.transcript_widget_dot, when {
                    playing -> R.drawable.widget_dot_live
                    playbackRequested -> R.drawable.widget_dot_waiting
                    else -> R.drawable.widget_dot_offline
                })
                setTextViewText(R.id.transcript_widget_text, text)
                setTextViewText(R.id.transcript_widget_time, message?.let { DateFormat.format("HH:mm:ss", it.timeMillis) } ?: "")
                setViewVisibility(R.id.transcript_widget_time, if (message == null) android.view.View.GONE else android.view.View.VISIBLE)
                setImageViewResource(R.id.transcript_widget_toggle, if (playbackRequested) R.drawable.ic_widget_pause else R.drawable.ic_widget_play)
                setContentDescription(R.id.transcript_widget_toggle, context.getString(if (channel == null) R.string.select_channel else if (playbackRequested) R.string.stop else R.string.play))
                setOnClickPendingIntent(R.id.transcript_widget_toggle, toggle)
                setOnClickPendingIntent(R.id.transcript_widget_root, open)
            }
        }
    }
}
