package ru.echo.radio

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.os.Build

/** System signals provide quick updates; an active-only check covers missing OEM signals. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class MediaVolume private constructor(private val context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val observers = linkedSetOf<(Boolean) -> Unit>()
    private var muted = readMuted()
    private var playbackActive = false
    private val recheck = object : Runnable {
        override fun run() {
            if (!needsRecheck()) return
            refresh()
            handler.postDelayed(this, recheckInterval())
        }
    }

    val isMuted: Boolean get() = readMuted()

    private fun readMuted() = audio.getStreamVolume(AudioManager.STREAM_MUSIC) == 0 ||
        audio.isStreamMute(AudioManager.STREAM_MUSIC)

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = refresh()
    }
    private val settingsObserver = object : ContentObserver(handler) {
        override fun onChange(selfChange: Boolean) = refresh()
    }
    private val devices = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) = refresh()
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) = refresh()
    }

    init {
        // Media3 also uses these platform signals. Always re-read AudioManager;
        // broadcast extras are not authoritative. Settings and route changes are fallbacks.
        val filter = IntentFilter().apply {
            addAction("android.media.VOLUME_CHANGED_ACTION")
            addAction("android.media.STREAM_MUTE_CHANGED_ACTION")
            addAction(AudioManager.ACTION_HEADSET_PLUG)
        }
        // These are optional accelerators, not a dependency on private OEM broadcasts.
        // Reading AudioManager keeps incoming broadcasts read-only.
        try {
            if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
            else {
                @Suppress("DEPRECATION", "UnspecifiedRegisterReceiverFlag")
                context.registerReceiver(receiver, filter)
            }
        } catch (_: SecurityException) {
            // Restricted firmware: active checks still read the public volume API.
        }
        try {
            context.contentResolver.registerContentObserver(Settings.System.CONTENT_URI, true, settingsObserver)
        } catch (_: SecurityException) {
            // Some firmware restricts observing settings. No extra permission is needed.
        }
        audio.registerAudioDeviceCallback(devices, handler)
    }

    fun observe(observer: (Boolean) -> Unit): () -> Unit {
        refresh()
        observers.add(observer)
        observer(muted)
        updateRecheck()
        return {
            observers.remove(observer)
            updateRecheck()
        }
    }

    fun setPlaybackActive(active: Boolean) {
        if (playbackActive == active) return
        playbackActive = active
        refresh()
        updateRecheck()
    }

    private fun needsRecheck() = playbackActive || observers.isNotEmpty()

    // Route, mute and volume events remain immediate. Poll less often for background widgets.
    private fun recheckInterval() = if (observers.isEmpty()) 5000L else 1000L

    private fun updateRecheck() {
        handler.removeCallbacks(recheck)
        if (needsRecheck()) handler.postDelayed(recheck, recheckInterval())
    }

    private fun refresh() {
        val value = readMuted()
        if (value == muted) return
        muted = value
        observers.toList().forEach { it(value) }
        RadioWidget.updateAll(context)
        TranscriptWidget.updateAll(context)
    }

    companion object {
        @Volatile private var instance: MediaVolume? = null
        fun get(context: Context): MediaVolume = instance ?: synchronized(this) {
            instance ?: MediaVolume(context.applicationContext).also { instance = it }
        }
    }
}
