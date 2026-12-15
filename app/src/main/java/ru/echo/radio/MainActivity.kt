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
    private val radioLayout by lazy { findViewById<RadioLayout>(R.id.root) }
    private lateinit var button: Button
    private val preferences by lazy { getSharedPreferences("radio", MODE_PRIVATE) }
    private val channels by lazy { ChannelStore(this) }
    private var stopObservingChannels: (() -> Unit)? = null
    private var stopObservingVolume: (() -> Unit)? = null
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private val uiHandler = Handler(Looper.getMainLooper())
    private val countdown = Runnable { render() }
    private val speechDetector by lazy { SpeechDetector.get(this) }
    private val speechObserver: (SpeechDetector.State) -> Unit = { renderSpeech() }
    private var renderedSpeechState: SpeechDetector.State? = null
    private var renderedSpeechPlaying: Boolean? = null
    private val speechRefresh = object : Runnable {
        override fun run() {
            renderSpeech()
            if (controller?.isStreamPlaying == true) uiHandler.postDelayed(this, 50)
        }
    }
    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = render()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        radioLayout.bindControls()
        button = findViewById(R.id.play_button)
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
        radioLayout.startObserving()
        speechDetector.observe(speechObserver)
        stopObservingChannels = channels.observe { render() }
        updateIndicator(PlaybackStatusText.from(PlaybackStatus.CONNECTING), getColor(R.color.status_waiting))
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
                    updateIndicator(PlaybackStatusText.CONTROLLER_ERROR, getColor(R.color.status_error))
                    button.isEnabled = false
                }
            }
        }, { command -> Handler(Looper.getMainLooper()).post(command) })
    }

    override fun onStop() {
        stopObservingVolume?.invoke()
        stopObservingVolume = null
        radioLayout.stopObserving()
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
        findViewById<RadioSurfaceLayout>(R.id.radio_panel).setOnAir(player.isStreamPlaying)
        findViewById<android.widget.ImageView>(R.id.radio_symbol).apply {
            imageAlpha = if (player.isStreamPlaying) resources.getInteger(R.integer.radio_symbol_active_alpha) else 64
        }
        val selectedChannel = channels.snapshot.selected
        val configured = selectedChannel != null && StreamPlayback.validUrl(selectedChannel.url)
        button.isEnabled = true
        button.setText(if (active) R.string.stop else if (selectedChannel == null) R.string.select_channel else R.string.play)
        val playbackStatus = PlaybackStatus.resolve(player.isStreamPlaying, player.playWhenReady,
            player.streamPlaybackState, player.playbackSuppressionReason, player.hasStreamError, configured)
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
        updateIndicator(PlaybackStatusText.from(playbackStatus), color, countdownText)
        uiHandler.removeCallbacks(speechRefresh)
        speechRefresh.run()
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

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("channel_picker_open", channelPickerOpen)
        super.onSaveInstanceState(outState)
    }

    private fun updateIndicator(status: PlaybackStatusText, color: Int, countdownText: String? = null) {
        findViewById<TextView>(R.id.indicator_label).apply {
            text = countdownText ?: getString(status.label)
            contentDescription = countdownText ?: getString(status.description)
            setTextColor(color)
        }
        findViewById<android.view.View>(R.id.live_indicator).apply {
            backgroundTintList = android.content.res.ColorStateList.valueOf(color)
            contentDescription = getString(status.description)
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
        findViewById<android.view.View>(R.id.radio_identity_content).visibility = android.view.View.VISIBLE
        renderChannel()
    }

    internal fun showChannelPicker(): android.view.View {
        val content = findViewById<android.view.View>(R.id.channel_picker)
        val list = content.findViewById<android.widget.LinearLayout>(R.id.channel_picker_list)
        list.removeAllViews()
        channelPickerOpen = true
        findViewById<android.view.View>(R.id.radio_identity_content).visibility = android.view.View.GONE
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
