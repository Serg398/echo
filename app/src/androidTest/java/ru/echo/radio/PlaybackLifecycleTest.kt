package ru.echo.radio

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.util.concurrent.ListenableFuture
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
@androidx.media3.common.util.UnstableApi
class PlaybackLifecycleTest {
    @Test fun notificationRestartsTranscriptionInBackgroundAndUsesUpdatedUrl() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val preferences = context.getSharedPreferences("radio", Context.MODE_PRIVATE)
        val channelFixture = ChannelTestFixture(context)
        val previousRequest = preferences.getBoolean("transcription_requested", false)
        val hadRequest = preferences.contains("transcription_requested")
        val engine = TranscriptionEngine.get(context)
        var future: ListenableFuture<MediaController>? = null
        var controller: MediaController? = null
        var activity: android.app.Activity? = null
        val notifications = context.getSystemService(NotificationManager::class.java)
        fun await(message: String, timeout: Long = 30_000, condition: () -> Boolean) {
            val deadline = SystemClock.elapsedRealtime() + timeout
            while (SystemClock.elapsedRealtime() < deadline) {
                var ready = false
                instrumentation.runOnMainSync { ready = condition() }
                if (ready) return
                SystemClock.sleep(50)
            }
            fail(message)
        }
        fun toggleNotification() {
            notifications.activeNotifications.first { it.id == PlaybackNotification.ID }
                .notification.actions[0].actionIntent.send()
        }
        try {
            activity = instrumentation.startActivitySync(Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            instrumentation.runOnMainSync {
                future = MediaController.Builder(context,
                    SessionToken(context, ComponentName(context, PlaybackService::class.java))).buildAsync()
            }
            controller = future!!.get(10, TimeUnit.SECONDS)
            val player = controller!!
            val firstUrl = "http://127.0.0.1:1/first.mp3"
            val secondUrl = "http://127.0.0.1:1/second.mp3"
            instrumentation.runOnMainSync {
                player.volume = 0f
                engine.setRequested(true)
                assertTrue(StreamPlayback.start(player, channelFixture.configure(firstUrl)))
            }
            await("Recognizer did not start") { engine.snapshot.state == TranscriptionEngine.State.LISTENING }
            instrumentation.runOnMainSync { assertTrue(activity!!.moveTaskToBack(true)) }
            await("Activity did not stop observing playback") { !activity!!.hasWindowFocus() }
            toggleNotification()
            await("Pause did not stop recognizer") { !engine.busy && !player.playWhenReady }
            instrumentation.runOnMainSync {
                assertTrue(engine.requested)
                channelFixture.configure(secondUrl)
            }
            toggleNotification()
            await("Background resume did not restart recognizer") {
                engine.snapshot.state == TranscriptionEngine.State.LISTENING && player.playWhenReady
            }
            instrumentation.runOnMainSync {
                assertFalse(activity!!.hasWindowFocus())
                assertEquals(secondUrl, player.currentMediaItem?.localConfiguration?.uri.toString())
                // A new engine instance must retain the user's choice after process recreation.
                assertTrue(TranscriptionEngine(context).requested)
            }
            val notification = notifications.activeNotifications.first { it.id == PlaybackNotification.ID }.notification
            @Suppress("DEPRECATION")
            val token = notification.extras.getParcelable<android.media.session.MediaSession.Token>(android.app.Notification.EXTRA_MEDIA_SESSION)!!
            val platform = android.media.session.MediaController(context, token)
            platform.transportControls.pause()
            await("System pause did not stop recognizer") { !engine.busy && !player.playWhenReady }
            val thirdUrl = "http://127.0.0.1:1/system.mp3"
            instrumentation.runOnMainSync { channelFixture.configure(thirdUrl) }
            platform.transportControls.play()
            await("System play did not use the updated URL and restart recognition") {
                player.playWhenReady && engine.snapshot.state == TranscriptionEngine.State.LISTENING &&
                    player.currentMediaItem?.localConfiguration?.uri.toString() == thirdUrl
            }
        } finally {
            instrumentation.runOnMainSync {
                controller?.let { it.pause(); it.stop(); it.clearMediaItems(); it.volume = 1f }
                engine.setPlaybackActive(false)
                engine.setRequested(previousRequest)
                activity?.finish()
                future?.let { MediaController.releaseFuture(it) }
                preferences.edit().apply {
                    if (!hadRequest) remove("transcription_requested")
                }.commit()
            }
            await("Playback service did not finish cleanup") {
                @Suppress("DEPRECATION")
                val services = context.getSystemService(android.app.ActivityManager::class.java).getRunningServices(50)
                services.none { it.service.className == PlaybackService::class.java.name } && !engine.busy
            }
            instrumentation.runOnMainSync { channelFixture.restore() }
        }
    }
}
