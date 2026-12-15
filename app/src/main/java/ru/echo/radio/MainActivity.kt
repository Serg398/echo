package ru.echo.radio

import android.content.ComponentName
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.Button
import android.widget.TextView
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture

@androidx.media3.common.util.UnstableApi
class MainActivity : ThemedActivity() {
    private var channelPickerOpen = false
    private lateinit var button: Button
    private val preferences by lazy { getSharedPreferences("radio", MODE_PRIVATE) }
    private val channels by lazy { ChannelStore(this) }
    private var stopObservingChannels: (() -> Unit)? = null
    private var stopObservingVolume: (() -> Unit)? = null
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private val uiHandler = Handler(Looper.getMainLooper())
    private val countdown = Runnable { render() }
    private val transcription by lazy { TranscriptionEngine.get(this) }
    private val speechDetector by lazy { SpeechDetector.get(this) }
    private val speechObserver: (SpeechDetector.State) -> Unit = { renderSpeech() }
    private var renderedSpeechState: SpeechDetector.State? = null
    private var renderedSpeechPlaying: Boolean? = null
    private val speechRefresh = object : Runnable {
        override fun run() {
            renderSpeech()
            uiHandler.postDelayed(this, 50)
        }
    }
    private var transcriptVisible = false
    private val transcriptObserver: (TranscriptionEngine.Snapshot) -> Unit = { renderTranscript(it) }
    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = render()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        button = findViewById(R.id.play_button)
        val heading = getString(R.string.transcript_title)
        val label = android.text.SpannableStringBuilder(heading).append(" ")
        val modelStart = label.length
        label.append(getString(R.string.transcript_model_label))
        label.setSpan(android.text.style.ForegroundColorSpan(getColor(R.color.muted)), modelStart, label.length, 0)
        label.setSpan(android.text.style.RelativeSizeSpan(0.75f), modelStart, label.length, 0)
        label.setSpan(android.text.style.StyleSpan(android.graphics.Typeface.NORMAL), modelStart, label.length, 0)
        findViewById<TextView>(R.id.transcript_heading).text = label
        renderChannel()
        findViewById<android.view.View>(R.id.channels_toggle).setOnClickListener {
            if (channelPickerOpen) closeChannelPicker() else showChannelPicker()
        }
        speechDetector.setSquelchEnabled(preferences.getBoolean("squelch_enabled", false))
        findViewById<android.view.View>(R.id.squelch_toggle).apply {
            isSelected = speechDetector.squelchEnabled
            setOnClickListener {
                val enabled = !speechDetector.squelchEnabled
                speechDetector.setSquelchEnabled(enabled)
                preferences.edit().putBoolean("squelch_enabled", enabled).apply()
                isSelected = enabled
                contentDescription = getString(if (enabled) R.string.squelch_disable else R.string.squelch_enable)
            }
            contentDescription = getString(if (isSelected) R.string.squelch_disable else R.string.squelch_enable)
        }
        findViewById<android.view.View>(R.id.settings_button).setOnClickListener { showSettings() }
        transcriptVisible = transcription.requested
        findViewById<android.view.View>(R.id.transcript_toggle).setOnClickListener {
            transcriptVisible = !transcriptVisible
            findViewById<RadioLayout>(R.id.root).showTranscript(transcriptVisible, animate = true)
            transcription.setRequested(transcriptVisible)
            renderTranscript(transcription.snapshot)
        }
        findViewById<android.view.View>(R.id.transcript_clear).setOnClickListener { transcription.clear() }
        findViewById<android.view.View>(R.id.transcript_action).setOnClickListener { transcription.retry() }
        renderTranscript(transcription.snapshot)

        button.setOnClickListener { togglePlayback() }
        requestPlaybackNotifications()
        if (savedInstanceState?.getBoolean("channel_picker_open") == true) showChannelPicker()
        val padding = resources.getDimensionPixelSize(R.dimen.screen_vertical_padding)
        val sidePadding = resources.getDimensionPixelSize(R.dimen.screen_horizontal_padding)
        findViewById<android.view.View>(R.id.root).setOnApplyWindowInsetsListener { view, insets ->
                @Suppress("DEPRECATION")
                view.setPadding(sidePadding + insets.systemWindowInsetLeft, padding + insets.systemWindowInsetTop,
                    sidePadding + insets.systemWindowInsetRight, padding + insets.systemWindowInsetBottom)
                insets
        }
    }

    private fun requestPlaybackNotifications() {
        if (android.os.Build.VERSION.SDK_INT < 33 ||
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED ||
            preferences.getBoolean("notifications_requested", false)) return
        preferences.edit().putBoolean("notifications_requested", true).apply()
        requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 100)
    }

    override fun onStart() {
        super.onStart()
        volumeControlStream = android.media.AudioManager.STREAM_MUSIC
        stopObservingVolume = MediaVolume.get(this).observe { muted ->
            findViewById<android.view.View>(R.id.volume_muted).visibility =
                if (muted) android.view.View.VISIBLE else android.view.View.GONE
        }
        transcription.observe(transcriptObserver)
        speechDetector.observe(speechObserver)
        uiHandler.post(speechRefresh)
        stopObservingChannels = channels.observe { render() }
        updateIndicator(R.string.connecting, getColor(R.color.status_waiting))
        val future = MediaController.Builder(this, SessionToken(this, ComponentName(this, PlaybackService::class.java)))
            .setListener(object : MediaController.Listener {
                override fun onExtrasChanged(controller: MediaController, extras: Bundle) { render() }
            }).buildAsync()
        controllerFuture = future
        future.addListener({
            if (controllerFuture === future) {
                try {
                    controller = future.get().also { it.addListener(listener) }
                    render()
                } catch (_: Exception) {
                    updateIndicator(R.string.connection_error, getColor(R.color.status_error))
                    button.isEnabled = false
                }
            }
        }, { command -> Handler(Looper.getMainLooper()).post(command) })
    }

    override fun onStop() {
        stopObservingVolume?.invoke()
        stopObservingVolume = null
        transcription.removeObserver(transcriptObserver)
        speechDetector.removeObserver(speechObserver)
        uiHandler.removeCallbacks(speechRefresh)
        stopObservingChannels?.invoke()
        stopObservingChannels = null
        uiHandler.removeCallbacks(countdown)
        controller?.removeListener(listener)
        controller = null
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        button.isEnabled = false
        super.onStop()
    }

    private fun togglePlayback() {
        val player = controller ?: return
        if (player.playWhenReady) {
            player.pause()
            player.stop()
            player.clearMediaItems()
        } else {
            val channel = channels.snapshot.selected
            if (channel == null || !StreamPlayback.start(player, channel)) {
                startActivity(android.content.Intent(this, ChannelsActivity::class.java))
                return
            }
        }
        render()
    }

    private fun render() {
        uiHandler.removeCallbacks(countdown)
        renderChannel()
        val player = controller ?: return
        val active = player.playWhenReady
        findViewById<RadioSurfaceLayout>(R.id.frequency_panel).setOnAir(player.isStreamPlaying)
        findViewById<android.widget.ImageView>(R.id.radio_symbol).apply {
            imageAlpha = if (player.isStreamPlaying) resources.getInteger(R.integer.radio_symbol_active_alpha) else 64
        }
        val selectedChannel = channels.snapshot.selected
        val configured = selectedChannel != null && StreamPlayback.validUrl(selectedChannel.url)
        button.isEnabled = true
        button.setText(if (active) R.string.stop else if (selectedChannel == null) R.string.select_channel else R.string.play)
        val playbackStatus = PlaybackStatus.resolve(player.isStreamPlaying, player.playWhenReady,
            player.streamPlaybackState, player.playbackSuppressionReason, player.hasStreamError, configured)
        val message = when (playbackStatus) {
            PlaybackStatus.PLAYING -> R.string.playing
            PlaybackStatus.RECONNECTING -> R.string.reconnecting
            PlaybackStatus.ERROR -> R.string.playback_error
            PlaybackStatus.CONNECTING -> R.string.connecting
            PlaybackStatus.BUFFERING -> R.string.buffering
            PlaybackStatus.AUDIO_FOCUS -> R.string.waiting_audio
            PlaybackStatus.OUTPUT_UNAVAILABLE -> R.string.waiting_output
            PlaybackStatus.ENDED -> R.string.stream_ended
            PlaybackStatus.WAITING -> R.string.waiting_playback
            PlaybackStatus.MISSING_URL -> R.string.missing_url
            PlaybackStatus.DISCONNECTED -> R.string.disconnected
        }
        val deadline = player.sessionExtras.getLong(ReconnectTiming.DEADLINE_KEY)
        var countdownText: String? = null
        if (active && deadline > 0) {
            val remaining = ReconnectTiming.secondsRemaining(deadline, SystemClock.elapsedRealtime())
            countdownText = if (remaining > 0) getString(R.string.short_reconnecting_countdown, remaining)
                else getString(R.string.reconnecting)
            uiHandler.postDelayed(countdown, 1000)
        }
        val color = when {
            player.isStreamPlaying -> getColor(R.color.status_playing)
            active -> getColor(R.color.status_waiting)
            player.hasStreamError -> getColor(R.color.status_error)
            else -> getColor(R.color.status_offline)
        }
        updateIndicator(message, color, countdownText)
        renderSpeech()
        renderTranscript(transcription.snapshot)
    }

    private fun renderSpeech() {
        val state = speechDetector.playbackState
        val playing = controller?.isStreamPlaying == true
        if (state == renderedSpeechState && playing == renderedSpeechPlaying) return
        renderedSpeechState = state
        renderedSpeechPlaying = playing
        findViewById<TextView>(R.id.speech_indicator).apply {
            setText(when {
                state == SpeechDetector.State.ERROR -> R.string.speech_detector_error
                !playing || state == SpeechDetector.State.OFF -> R.string.speech_inactive
                state == SpeechDetector.State.SPEECH -> R.string.speech_detected
                else -> R.string.speech_waiting
            })
            setTextColor(getColor(if (playing && state == SpeechDetector.State.SPEECH) R.color.amber else R.color.muted))
        }
    }

    private fun renderTranscript(value: TranscriptionEngine.Snapshot) {
        if (!BuildConfig.SPEECH_RECOGNITION) {
            findViewById<android.view.View>(R.id.transcript_toggle).visibility = android.view.View.GONE
            findViewById<RadioLayout>(R.id.root).showTranscript(false, animate = false)
            return
        }
        findViewById<android.view.View>(R.id.transcript_toggle).apply {
            isSelected = transcriptVisible
            contentDescription = getString(if (transcriptVisible) R.string.transcript_disable else R.string.transcript_enable)
        }
        findViewById<RadioLayout>(R.id.root).showTranscript(transcriptVisible, animate = false)
        if (!transcriptVisible) return
        findViewById<TranscriptListView>(R.id.transcript_messages).submit(value.messages)
        findViewById<android.view.View>(R.id.transcript_clear).isEnabled = value.messages.isNotEmpty()
        findViewById<TextView>(R.id.transcript_state).text = when (value.state) {
            TranscriptionEngine.State.OFF -> getString(R.string.transcript_start_radio)
            TranscriptionEngine.State.STARTING -> getString(R.string.transcript_starting)
            TranscriptionEngine.State.LISTENING -> getString(R.string.transcript_listening)
            TranscriptionEngine.State.STOPPING -> getString(R.string.transcript_stopping)
            TranscriptionEngine.State.ERROR -> getString(value.message)
        }
        findViewById<Button>(R.id.transcript_action).apply {
            visibility = if (value.state == TranscriptionEngine.State.ERROR)
                android.view.View.VISIBLE else android.view.View.GONE
            setText(R.string.transcript_retry)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("channel_picker_open", channelPickerOpen)
        super.onSaveInstanceState(outState)
    }

    private fun updateIndicator(message: Int, color: Int, countdownText: String? = null) {
        val label = when (message) {
            R.string.playing -> R.string.playing
            R.string.connecting -> R.string.short_connecting
            R.string.buffering -> R.string.short_buffering
            R.string.reconnecting -> R.string.short_reconnecting
            R.string.playback_error, R.string.connection_error -> R.string.short_error
            R.string.waiting_audio, R.string.waiting_output, R.string.waiting_playback -> R.string.short_waiting
            R.string.stream_ended -> R.string.short_ended
            R.string.missing_url -> R.string.short_missing_url
            else -> R.string.short_offline
        }
        findViewById<TextView>(R.id.indicator_label).apply {
            text = countdownText ?: getString(label)
            contentDescription = countdownText ?: getString(message)
            setTextColor(color)
        }
        findViewById<android.view.View>(R.id.live_indicator).apply {
            backgroundTintList = android.content.res.ColorStateList.valueOf(color)
            contentDescription = getString(message)
        }
    }

    private fun renderChannel() {
        val channel = channels.snapshot.selected
        findViewById<TextView>(R.id.channel_name).apply {
            text = channel?.name ?: getString(R.string.channel_not_selected)
        }
        findViewById<android.view.View>(R.id.channels_toggle).isSelected = channelPickerOpen
        findViewById<android.view.View>(R.id.channels_toggle).contentDescription = if (channelPickerOpen || channel == null)
            getString(R.string.select_channel) else getString(R.string.choose_named_channel, channel.name)
    }

    private fun closeChannelPicker() {
        channelPickerOpen = false
        findViewById<android.view.View>(R.id.channel_picker).visibility = android.view.View.GONE
        findViewById<android.view.View>(R.id.frequency_content).visibility = android.view.View.VISIBLE
        renderChannel()
    }

    internal fun showChannelPicker(): android.view.View {
        val content = findViewById<android.view.View>(R.id.channel_picker)
        val list = content.findViewById<android.widget.LinearLayout>(R.id.channel_picker_list)
        list.removeAllViews()
        channelPickerOpen = true
        findViewById<android.view.View>(R.id.frequency_content).visibility = android.view.View.GONE
        content.visibility = android.view.View.VISIBLE
        val state = channels.snapshot
        state.channels.forEach { channel ->
            val row = layoutInflater.inflate(R.layout.channel_picker_row, list, false)
            row.isSelected = state.selected?.id == channel.id
            row.findViewById<TextView>(R.id.channel_row_name).text = channel.name
            row.findViewById<android.view.View>(R.id.channel_selected).visibility =
                if (row.isSelected) android.view.View.VISIBLE else android.view.View.INVISIBLE
            row.setOnClickListener { channels.select(channel.id); closeChannelPicker(); render() }
            list.addView(row)
        }
        if (state.channels.isEmpty()) {
            list.addView(TextView(this).apply {
                setText(R.string.no_channels)
                setTextColor(getColor(R.color.muted))
                val padding = (16 * resources.displayMetrics.density).toInt()
                setPadding(padding, padding, padding, padding)
            })
        }
        renderChannel()
        return content
    }
    private fun showSettings() {
        startActivity(android.content.Intent(this, SettingsActivity::class.java))
    }
}
