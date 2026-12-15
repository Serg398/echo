package ru.echo.radio

import android.app.ActivityManager
import android.content.ComponentName
import android.content.Intent
import android.os.SystemClock
import androidx.media3.common.MediaItem
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.util.concurrent.ListenableFuture
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(AndroidJUnit4::class)
@androidx.media3.common.util.UnstableApi
class StreamRecoveryTest {
    @Test fun serviceReconnectsAfterHttpFailureAndEndOfStreamUntilStopped() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val preferences = context.getSharedPreferences("radio", android.content.Context.MODE_PRIVATE)
        val channelFixture = ChannelTestFixture(context)
        val available = AtomicBoolean(false)
        val requests = AtomicInteger()
        val requestTimes = CopyOnWriteArrayList<Long>()
        val serving = AtomicBoolean(true)
        val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        val pcm = ByteArray(16_000 * 2 * 3)
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(36 + pcm.size); put("WAVEfmt ".toByteArray())
            putInt(16); putShort(1); putShort(1); putInt(16000); putInt(32000)
            putShort(2); putShort(16); put("data".toByteArray()); putInt(pcm.size)
        }.array()
        val body = header + pcm
        val serverThread = Thread {
            while (serving.get()) {
                try {
                    server.accept().use { socket ->
                        socket.soTimeout = 5000
                        val reader = socket.getInputStream().bufferedReader()
                        while (!reader.readLine().isNullOrEmpty()) { /* Read request headers. */ }
                        requests.incrementAndGet()
                        requestTimes.add(SystemClock.elapsedRealtime())
                        val response = if (available.get())
                            "HTTP/1.1 200 OK\r\nContent-Type: audio/wav\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n"
                        else "HTTP/1.1 503 Service Unavailable\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                        socket.getOutputStream().apply {
                            write(response.toByteArray())
                            if (available.get()) write(body)
                            flush()
                        }
                    }
                } catch (_: java.io.IOException) { if (!serving.get()) break }
            }
        }.apply { isDaemon = true; start() }
        var future: ListenableFuture<MediaController>? = null
        var controller: MediaController? = null
        var startedActivity: android.app.Activity? = null
        fun await(timeoutMs: Long, condition: () -> Boolean): Boolean {
            val deadline = SystemClock.elapsedRealtime() + timeoutMs
            while (SystemClock.elapsedRealtime() < deadline) {
                var result = false
                instrumentation.runOnMainSync { result = condition() }
                if (result) return true
                SystemClock.sleep(100)
            }
            return false
        }
        try {
            channelFixture.configure("http://127.0.0.1:${server.localPort}/test.wav")
            val activity = instrumentation.startActivitySync(Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            startedActivity = activity
            instrumentation.runOnMainSync {
                future = MediaController.Builder(context,
                    SessionToken(context, ComponentName(context, PlaybackService::class.java))).buildAsync()
            }
            controller = future!!.get(10, TimeUnit.SECONDS)
            val player = controller!!
            instrumentation.runOnMainSync {
                player.volume = 0f
                player.setMediaItem(MediaItem.fromUri("http://127.0.0.1:${server.localPort}/test.wav"))
                player.prepare()
                player.play()
            }
            assertTrue("Expected retry after HTTP failure", await(30_000) {
                player.sessionExtras.getLong(ReconnectTiming.DEADLINE_KEY) > 0
            })
            instrumentation.runOnMainSync {
                assertEquals("System controls must retain Pause while reconnecting", androidx.media3.common.Player.STATE_READY, player.playbackState)
                assertFalse("System playback intent must not light the in-app live indicator", player.isStreamPlaying)
                assertNull("Recoverable stream failure must not turn into a terminal session error", player.playerError)
                assertTrue("System player must retain playback intent", player.playWhenReady)
            }
            val notifications = context.getSystemService(android.app.NotificationManager::class.java)
            fun notificationHasStatus(status: Int): Boolean = notifications.activeNotifications.any {
                it.id == PlaybackNotification.ID && it.notification.extras
                    .getCharSequence(android.app.Notification.EXTRA_TEXT).toString().contains(context.getString(status))
            }
            assertTrue("Outage must show reconnecting in the notification", await(3000) {
                notificationHasStatus(R.string.reconnecting)
            })
            assertTrue("Reconnect must retain an ongoing media notification", await(3000) {
                notifications.activeNotifications.any {
                    it.notification.flags and android.app.Notification.FLAG_ONGOING_EVENT != 0 &&
                        it.notification.extras.containsKey(android.app.Notification.EXTRA_MEDIA_SESSION) &&
                        !it.notification.actions.isNullOrEmpty()
                }
            })
            instrumentation.runOnMainSync {
                val mediaNotification = notifications.activeNotifications.first {
                    it.notification.extras.containsKey(android.app.Notification.EXTRA_MEDIA_SESSION)
                }.notification
                @Suppress("DEPRECATION")
                val token = mediaNotification.extras.getParcelable<android.media.session.MediaSession.Token>(android.app.Notification.EXTRA_MEDIA_SESSION)
                assertNotNull(token)
                val platform = android.media.session.MediaController(context, token!!)
                val playback = platform.playbackState!!
                assertEquals("System UI must keep the Pause button rather than showing Play",
                    android.media.session.PlaybackState.STATE_PLAYING, playback.state)
                assertEquals("Connection status must replace the frequency in system media metadata",
                    context.getString(R.string.reconnecting), platform.metadata!!.getString(android.media.MediaMetadata.METADATA_KEY_ARTIST))
                assertFalse(platform.metadata!!.description.toString().contains("100.000"))
                assertTrue("Pause must remain available while reconnecting",
                    playback.actions and android.media.session.PlaybackState.ACTION_PAUSE != 0L)
            }
            assertTrue(context.getSharedPreferences("radio", android.content.Context.MODE_PRIVATE)
                .getBoolean("playback_requested", false))
            assertTrue("Countdown must be visible: ${activity.findViewById<android.widget.TextView>(R.id.indicator_label).text}", await(3000) {
                activity.findViewById<android.widget.TextView>(R.id.indicator_label).text.startsWith("Повтор через")
            })
            instrumentation.runOnMainSync {
                assertTrue("Failure must not disable the requested stream", player.playWhenReady)
                val remaining = player.sessionExtras.getLong(ReconnectTiming.DEADLINE_KEY) - SystemClock.elapsedRealtime()
                assertTrue("Retry deadline must be within five seconds", remaining in 1..5000)
                @Suppress("DEPRECATION")
                val service = context.getSystemService(ActivityManager::class.java).getRunningServices(50)
                    .firstOrNull { it.service.className == PlaybackService::class.java.name }
                assertTrue("Reconnect must remain a foreground service", service?.foreground == true)
            }
            available.set(true)
            assertTrue("Did not recover after server returned", await(20_000) { player.isStreamPlaying })
            assertTrue("Recovery must show live status in the notification", await(3000) {
                notificationHasStatus(R.string.playing)
            })
            assertTrue("Retry must wait five seconds", requestTimes[1] - requestTimes[0] >= 4900)
            val firstConnection = requests.get()
            assertTrue("Did not reconnect after finite stream ended", await(20_000) {
                requests.get() > firstConnection && player.isStreamPlaying
            })
            available.set(false)
            assertTrue("A new outage must replace the previous live notification status", await(20_000) {
                !player.isStreamPlaying && notificationHasStatus(R.string.reconnecting)
            })
            available.set(true)
            assertTrue("Playback must recover after the second outage", await(20_000) { player.isStreamPlaying })
            // Exercise the native notification's intents, not just MediaController commands.
            notifications.activeNotifications.first().notification.actions[0].actionIntent.send()
            assertTrue("Notification pause must stop playback", await(3000) { !player.playWhenReady })
            assertTrue("Notification pause must release foreground ownership", await(3000) {
                @Suppress("DEPRECATION")
                context.getSystemService(ActivityManager::class.java).getRunningServices(50)
                    .firstOrNull { it.service.className == PlaybackService::class.java.name }?.foreground != true
            })
            notifications.activeNotifications.first().notification.actions[0].actionIntent.send()
            assertTrue("Notification play must resume playback", await(10_000) { player.isStreamPlaying })
            notifications.activeNotifications.first().notification.actions[1].actionIntent.send()
            assertTrue("Notification stop must clear the stream", await(3000) { player.mediaItemCount == 0 && !player.playWhenReady })
            instrumentation.runOnMainSync {
                activity.finish()
            }
            val afterStop = requests.get()
            assertTrue("Stop must unpin the media notification", await(3000) {
                notifications.activeNotifications.none {
                    it.notification.flags and android.app.Notification.FLAG_ONGOING_EVENT != 0
                }
            })
            assertFalse(context.getSharedPreferences("radio", android.content.Context.MODE_PRIVATE)
                .getBoolean("playback_requested", true))
            SystemClock.sleep(5000)
            assertEquals("Stop must cancel reconnect", afterStop, requests.get())
        } finally {
            instrumentation.runOnMainSync {
                controller?.let { it.pause(); it.stop(); it.clearMediaItems(); it.volume = 1f }
                future?.let { MediaController.releaseFuture(it) }
                startedActivity?.finish()
            }
            await(5000) { controller?.playWhenReady != true }
            instrumentation.runOnMainSync { channelFixture.restore() }
            serving.set(false)
            server.close()
            serverThread.join(1000)
        }
    }
}
