package ru.echo.radio

import android.app.PendingIntent
import android.app.NotificationManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.content.Intent
import android.content.Context
import android.os.Bundle
import android.os.SystemClock
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionResult

@androidx.media3.common.util.UnstableApi
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private var streamPlayer: ExoPlayer? = null
    private lateinit var playbackNotification: PlaybackNotification
    private var foregroundOwned = false
    private var destroying = false
    private val preferences by lazy { getSharedPreferences("radio", MODE_PRIVATE) }
    private val channels by lazy { ChannelStore(this) }
    private var stopObservingChannels: (() -> Unit)? = null
    private var stopObservingTranscriptWidget: (() -> Unit)? = null
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var retryWakeLock: PowerManager.WakeLock
    private val reconnect = Runnable {
        publishDeadline(0)
        streamPlayer?.let { player ->
            if (player.playWhenReady && player.mediaItemCount > 0 && !player.isPlaying) {
                if (player.playbackState == Player.STATE_ENDED) player.seekToDefaultPosition()
                player.prepare()
            }
        }
    }

    private fun publishDeadline(deadline: Long) {
        session?.setSessionExtras(Bundle().apply { putLong(ReconnectTiming.DEADLINE_KEY, deadline) })
    }

    private fun scheduleReconnect() {
        val player = streamPlayer ?: return
        if (!player.playWhenReady || player.mediaItemCount == 0) return
        handler.removeCallbacks(reconnect)
        // ExoPlayer releases its own lock in the error/ended state. Bridge the retry interval.
        retryWakeLock.acquire(120_000L)
        publishDeadline(SystemClock.elapsedRealtime() + ReconnectTiming.DELAY_MS)
        handler.postDelayed(reconnect, ReconnectTiming.DELAY_MS)
        triggerNotificationUpdate()
    }

    private fun releaseRetryLock() {
        if (retryWakeLock.isHeld) retryWakeLock.release()
    }

    override fun onCreate() {
        super.onCreate()
        playbackNotification = PlaybackNotification(this)
        record("lifecycle_created")
        retryWakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ECHO:Reconnect").apply { setReferenceCounted(false) }
        val transcription = TranscriptionEngine.get(this)
        val speechDetector = SpeechDetector.get(this)
        val transcriptWidgetObserver: (TranscriptionEngine.Snapshot) -> Unit = { TranscriptWidget.updateAll(this) }
        transcription.observe(transcriptWidgetObserver)
        stopObservingTranscriptWidget = {
            transcription.removeObserver(transcriptWidgetObserver)
        }
        speechDetector.setSquelchEnabled(preferences.getBoolean("squelch_enabled", false))
        val renderers = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(context: Context, enableFloatOutput: Boolean,
                enableAudioOutputPlaybackParams: Boolean): AudioSink {
                val processor = TranscriptionAudioProcessor(transcription, speechDetector)
                val sink = DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(false)
                    .setAudioProcessors(arrayOf(processor))
                    .build()
                return SpeechTimedAudioSink(sink, processor, speechDetector)
            }
        }
        // One retry owner: avoid hidden loader retries with different intervals.
        val sources = DefaultMediaSourceFactory(this).setLoadErrorHandlingPolicy(
            object : DefaultLoadErrorHandlingPolicy(0) {
                override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long = C.TIME_UNSET
            })
        val player = ExoPlayer.Builder(this, renderers).setMediaSourceFactory(sources).build().apply {
            setWakeMode(C.WAKE_MODE_NETWORK)
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
                    .build(),
                // Do not request audio focus: mix the stream with other media apps.
                false,
            )
            setHandleAudioBecomingNoisy(false)
        }
        streamPlayer = player
        val openApp = PendingIntent.getActivity(this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        session = MediaSession.Builder(this, LiveSessionPlayer(player, this)).setSessionActivity(openApp)
            .setCallback(object : MediaSession.Callback {
                @Suppress("DEPRECATION")
                override fun onPlayerCommandRequest(session: MediaSession, controller: MediaSession.ControllerInfo,
                    playerCommand: Int): Int {
                    // System media controls use the platform session rather than notification intents.
                    if (controller.controllerVersion == MediaSession.ControllerInfo.LEGACY_CONTROLLER_VERSION &&
                        playerCommand == Player.COMMAND_PLAY_PAUSE && !player.playWhenReady) {
                        val channel = channels.snapshot.selected ?: return SessionResult.RESULT_ERROR_BAD_VALUE
                        if (!StreamPlayback.prepare(player, channel)) return SessionResult.RESULT_ERROR_BAD_VALUE
                    }
                    return SessionResult.RESULT_SUCCESS
                }
            }).build()
        player.addListener(object : Player.Listener {
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                record("playWhenReady=$playWhenReady reason=$reason state=${player.playbackState}")
            }

            override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) {
                record("suppression=$playbackSuppressionReason")
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                record("state=$playbackState requested=${player.playWhenReady}")
                if (playbackState == Player.STATE_ENDED) scheduleReconnect()
            }

            override fun onPlayerError(error: PlaybackException) {
                Log.w("EchoPlayback", "Stream error ${error.errorCodeName}", error)
                record("error=${error.errorCodeName}")
                scheduleReconnect()
            }

            override fun onEvents(player: Player, events: Player.Events) {
                val requested = player.playWhenReady && player.mediaItemCount > 0
                speechDetector.setActive(requested)
                val uri = if (requested) player.currentMediaItem?.localConfiguration?.uri?.toString() else null
                if (preferences.getBoolean("playback_requested", false) != requested ||
                    (requested && preferences.getString("playback_uri", null) != uri)) {
                    preferences.edit().putBoolean("playback_requested", requested)
                        .putString("playback_uri", uri).apply()
                }
                transcription.setPlaybackActive(requested)
                if (!player.playWhenReady || player.mediaItemCount == 0 || events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)) {
                    handler.removeCallbacks(reconnect)
                    publishDeadline(0)
                    releaseRetryLock()
                } else if (player.isPlaying) {
                    handler.removeCallbacks(reconnect)
                    publishDeadline(0)
                    releaseRetryLock()
                }
                updatePlaybackNotification()
            }
        })
        stopObservingChannels = channels.observe { state ->
            RadioWidget.updateAll(this)
            TranscriptWidget.updateAll(this)
            if (!destroying && player.mediaItemCount > 0) {
                val channel = state.selected
                val current = player.currentMediaItem
                if (channel == null) {
                    player.pause(); player.stop(); player.clearMediaItems()
                } else if (current?.mediaId != channel.id || current.localConfiguration?.uri?.toString() != channel.url) {
                    if (player.playWhenReady) StreamPlayback.start(player, channel)
                    else { player.stop(); player.setMediaItem(StreamPlayback.mediaItem(channel)) }
                } else if (current.mediaMetadata.title?.toString() != channel.name) {
                    player.replaceMediaItem(player.currentMediaItemIndex, StreamPlayback.mediaItem(channel))
                }
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    private fun record(event: String) {
        Log.i("EchoPlayback", event)
        val key = if (event.startsWith("foreground") || event.startsWith("lifecycle")) "foreground_diagnostics" else "playback_diagnostics"
        val history = preferences.getString(key, "").orEmpty()
        preferences.edit().putString(key,
            (history + "${System.currentTimeMillis()} $event\n").takeLast(8000)).apply()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val result = super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            RadioWidget.ACTION_TOGGLE -> streamPlayer?.apply {
                if (playWhenReady) { pause(); stop(); clearMediaItems() }
                else channels.snapshot.selected?.let { StreamPlayback.start(this, it) }
            }
            PlaybackNotification.ACTION_PAUSE -> streamPlayer?.pause()
            PlaybackNotification.ACTION_STOP -> streamPlayer?.apply { pause(); stop(); clearMediaItems() }
            PlaybackNotification.ACTION_PLAY -> streamPlayer?.apply {
                channels.snapshot.selected?.let { StreamPlayback.start(this, it) }
            }
        }
        // A null intent is a system restart, never a fresh launch or an explicit user stop.
        if (intent == null && preferences.getBoolean("playback_requested", false)) {
            val channel = channels.snapshot.selected
            session?.let { mediaSession ->
                if (channel != null && mediaSession.player.mediaItemCount == 0) {
                    addSession(mediaSession)
                    mediaSession.player.apply {
                        StreamPlayback.start(this, channel)
                    }
                }
            }
            if (channel == null) preferences.edit().putBoolean("playback_requested", false).remove("playback_uri").apply()
        }
        updatePlaybackNotification()
        if (streamPlayer?.let { it.playWhenReady && it.mediaItemCount > 0 } != true) stopSelf(startId)
        return result
    }

    override fun onUpdateNotification(session: MediaSession, startInForegroundRequired: Boolean) {
        // Do not delegate foreground ownership to Media3's idle/engagement timer or artwork callbacks.
        updatePlaybackNotification()
    }

    @android.annotation.SuppressLint("MissingPermission") // MediaStyle notifications are exempt from POST_NOTIFICATIONS.
    private fun updatePlaybackNotification() {
        if (destroying) return
        val mediaSession = session ?: return
        val player = streamPlayer ?: return
        val requested = player.playWhenReady && player.mediaItemCount > 0
        val manager = getSystemService(NotificationManager::class.java)
        MediaVolume.get(this).setPlaybackActive(requested)
        RadioWidget.publish(this, requested, player.isPlaying)
        TranscriptWidget.publishPlayback(this, requested, player.isPlaying)
        if (requested) {
            val notification = playbackNotification.build(mediaSession, player, true)
            if (!foregroundOwned) {
                startForegroundService(Intent(this, PlaybackService::class.java).setAction(PlaybackNotification.ACTION_KEEP_ALIVE))
                if (Build.VERSION.SDK_INT >= 29) startForeground(PlaybackNotification.ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
                else startForeground(PlaybackNotification.ID, notification)
                foregroundOwned = true
                record("foreground_started state=${player.playbackState}")
            } else manager.notify(PlaybackNotification.ID, notification)
        } else {
            if (foregroundOwned) {
                stopForeground(STOP_FOREGROUND_DETACH)
                foregroundOwned = false
                record("foreground_stopped requested=false")
                stopSelf()
            }
            if (player.mediaItemCount == 0) manager.cancel(PlaybackNotification.ID)
            else manager.notify(PlaybackNotification.ID, playbackNotification.build(mediaSession, player, false))
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val requested = session?.player?.let { it.playWhenReady && it.mediaItemCount > 0 } == true
        if (!requested) super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        destroying = true
        MediaVolume.get(this).setPlaybackActive(false)
        stopObservingTranscriptWidget?.invoke()
        stopObservingTranscriptWidget = null
        RadioWidget.publish(this, false, false)
        TranscriptWidget.publishPlayback(this, false, false)
        stopObservingChannels?.invoke()
        stopObservingChannels = null
        record("lifecycle_destroyed requested=${streamPlayer?.playWhenReady}")
        stopForeground(STOP_FOREGROUND_REMOVE)
        foregroundOwned = false
        SpeechDetector.get(this).setActive(false)
        TranscriptionEngine.get(this).setPlaybackActive(false)
        handler.removeCallbacksAndMessages(null)
        releaseRetryLock()
        session?.run {
            player.release()
            release()
        }
        session = null
        streamPlayer = null
        super.onDestroy()
    }
}
