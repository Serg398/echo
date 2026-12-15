package ru.echo.radio

import android.app.Activity
import android.app.ActivityManager
import android.app.AlertDialog
import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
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
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(AndroidJUnit4::class)
@androidx.media3.common.util.UnstableApi
class ChannelsIntegrationTest {
    @Test fun addValidateEditAndSwitchChannelsUpdatesLiveAudioScreenAndNotification() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val preferences = context.getSharedPreferences("radio", Context.MODE_PRIVATE)
        val fixture = ChannelTestFixture(context)
        val store = ChannelStore(context)
        val engine = TranscriptionEngine.get(context)
        val oldRequest = engine.requested
        val hadSquelch = preferences.contains("squelch_enabled")
        val oldSquelch = preferences.getBoolean("squelch_enabled", false)
        val detector = SpeechDetector.get(context)
        val oldDetectorSquelch = detector.squelchEnabled
        val hadRequest = preferences.contains("transcription_requested")
        val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        val serving = AtomicBoolean(true)
        val requests = CopyOnWriteArrayList<String>()
        val pcm = ByteArray(16000 * 2 * 60)
        val wave = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(36 + pcm.size); put("WAVEfmt ".toByteArray())
            putInt(16); putShort(1); putShort(1); putInt(16000); putInt(32000)
            putShort(2); putShort(16); put("data".toByteArray()); putInt(pcm.size)
        }.array() + pcm
        val serverThread = Thread {
            while (serving.get()) {
                try {
                    server.accept().use { socket ->
                        socket.soTimeout = 5000
                        val reader = socket.getInputStream().bufferedReader()
                        requests.add(reader.readLine().orEmpty())
                        while (!reader.readLine().isNullOrEmpty()) { }
                        socket.getOutputStream().apply {
                            write("HTTP/1.1 200 OK\r\nContent-Type: audio/wav\r\nContent-Length: ${wave.size}\r\nConnection: close\r\n\r\n".toByteArray())
                            write(wave); flush()
                        }
                    }
                } catch (_: java.io.IOException) { if (!serving.get()) break }
            }
        }.apply { isDaemon = true; start() }
        var main: Activity? = null
        var channels: ChannelsActivity? = null
        var future: ListenableFuture<MediaController>? = null
        var controller: MediaController? = null
        fun await(message: String, condition: () -> Boolean) {
            val deadline = SystemClock.elapsedRealtime() + 15_000
            while (SystemClock.elapsedRealtime() < deadline) {
                var ready = false
                instrumentation.runOnMainSync { ready = condition() }
                if (ready) return
                SystemClock.sleep(50)
            }
            fail(message)
        }
        try {
            val baseUrl = "http://127.0.0.1:${server.localPort}"
            var first: RadioChannel? = null
            instrumentation.runOnMainSync {
                engine.setRequested(false)
                preferences.edit().remove("squelch_enabled").commit()
                detector.setSquelchEnabled(false)
                first = fixture.configure("$baseUrl/first.wav")
            }
            main = instrumentation.startActivitySync(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            instrumentation.runOnMainSync {
                future = MediaController.Builder(context, SessionToken(context, ComponentName(context, PlaybackService::class.java))).buildAsync()
            }
            controller = future!!.get(10, TimeUnit.SECONDS)
            val player = controller!!
            instrumentation.runOnMainSync { player.volume = 0f; assertTrue(StreamPlayback.start(player, first!!)) }
            await("First channel did not play") { player.isStreamPlaying }
            instrumentation.waitForIdleSync()
            instrumentation.runOnMainSync {
                assertFalse("Live radio highlighting must not select the disabled squelch button",
                    main!!.findViewById<android.view.View>(R.id.squelch_toggle).isSelected)
                assertFalse("Live radio highlighting must not select the disabled transcript button",
                    main!!.findViewById<android.view.View>(R.id.transcript_toggle).isSelected)
                assertFalse(detector.squelchEnabled)
            }
            channels = instrumentation.startActivitySync(Intent(context, ChannelsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as ChannelsActivity
            instrumentation.runOnMainSync {
                val editor = channels!!.showChannelEditor()
                val save = editor.getButton(AlertDialog.BUTTON_POSITIVE)
                save.performClick()
                assertTrue(editor.isShowing)
                assertNotNull(editor.findViewById<EditText>(R.id.channel_name_input).error)
                editor.findViewById<EditText>(R.id.channel_name_input).setText("Север")
                editor.findViewById<EditText>(R.id.channel_frequency_input).setText("0")
                save.performClick()
                assertNotNull(editor.findViewById<EditText>(R.id.channel_frequency_input).error)
                editor.findViewById<EditText>(R.id.channel_frequency_input).setText("145,500")
                editor.findViewById<EditText>(R.id.channel_url_input).setText("ftp://invalid.example")
                save.performClick()
                assertNotNull(editor.findViewById<EditText>(R.id.channel_url_input).error)
                assertEquals(first!!.id, store.snapshot.selected?.id)
                editor.findViewById<EditText>(R.id.channel_url_input).setText("$baseUrl/north.wav")
                save.performClick()
                assertFalse(editor.isShowing)
                assertEquals("Север", store.snapshot.selected?.name)
                assertEquals("145.500", store.snapshot.selected?.frequency)
            }
            val second = store.snapshot.selected!!
            await("Adding a selected channel did not switch the stream") {
                player.isStreamPlaying && player.currentMediaItem?.mediaId == second.id && requests.any { it.contains("/north.wav") }
            }
            await("Playback did not advance") { player.currentPosition >= 500 }
            var position = 0L
            instrumentation.runOnMainSync {
                position = player.currentPosition
                val editor = channels!!.showChannelEditor(second.id)
                editor.findViewById<EditText>(R.id.channel_name_input).setText("Север 2")
                editor.findViewById<EditText>(R.id.channel_frequency_input).setText("146.125")
                editor.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            }
            await("Metadata edit did not reach the media session") {
                player.mediaMetadata.title?.toString() == "Север 2" && player.mediaMetadata.subtitle?.toString() == context.getString(R.string.playing)
            }
            instrumentation.runOnMainSync {
                assertTrue(player.isStreamPlaying)
                assertTrue("Editing name/frequency must not restart the audio: before=$position, after=${player.currentPosition}", player.currentPosition >= position - 100)
                val notification = context.getSystemService(NotificationManager::class.java).activeNotifications
                    .first { it.id == PlaybackNotification.ID }.notification
                assertEquals("Север 2", notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
                assertTrue(notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString() == context.getString(R.string.playing))
                val index = store.snapshot.channels.indexOfFirst { it.id == first!!.id }
                channels!!.findViewById<LinearLayout>(R.id.channels_list).getChildAt(index).performClick()
            }
            await("Selecting an existing row did not switch channels") { player.isStreamPlaying && player.currentMediaItem?.mediaId == first!!.id }
            instrumentation.runOnMainSync {
                val index = store.snapshot.channels.indexOfFirst { it.id == second.id }
                channels!!.findViewById<LinearLayout>(R.id.channels_list).getChildAt(index).performClick()
                channels!!.finish()
            }
            await("Main screen did not display the selected channel") {
                main!!.findViewById<TextView>(R.id.channel_name).text.toString() == "Север 2" &&
                    main!!.findViewById<TextView>(R.id.indicator_label).text.toString() == context.getString(R.string.playing) && player.isStreamPlaying
            }
            assertEquals(second.id, ChannelStore(context).snapshot.selected?.id)
            instrumentation.runOnMainSync {
                val picker = (main!! as MainActivity).showChannelPicker()
                val index = store.snapshot.channels.indexOfFirst { it.id == first!!.id }
                picker.findViewById<LinearLayout>(R.id.channel_picker_list).getChildAt(index).performClick()
                assertEquals(android.view.View.GONE, picker.visibility)
            }
            await("Quick picker did not switch live playback") {
                player.isStreamPlaying && player.currentMediaItem?.mediaId == first!!.id
            }
            instrumentation.runOnMainSync {
                player.pause(); player.stop(); player.clearMediaItems()
                val picker = (main!! as MainActivity).showChannelPicker()
                val index = store.snapshot.channels.indexOfFirst { it.id == second.id }
                picker.findViewById<LinearLayout>(R.id.channel_picker_list).getChildAt(index).performClick()
                assertEquals(android.view.View.GONE, picker.visibility)
                assertEquals(second.id, store.snapshot.selected?.id)
            }
            instrumentation.waitForIdleSync()
            instrumentation.runOnMainSync { assertFalse("Choosing while stopped must not start audio", player.playWhenReady) }
            instrumentation.runOnMainSync {
                val widget = RadioWidget.views(context).apply(context, android.widget.FrameLayout(context))
                assertEquals("Север 2", widget.findViewById<TextView>(R.id.widget_name).text.toString())
                assertEquals(context.getString(R.string.short_offline), widget.findViewById<TextView>(R.id.widget_status).text.toString())
                widget.findViewById<android.view.View>(R.id.widget_toggle).performClick()
            }
            await("Widget play button did not start the selected channel") {
                player.isStreamPlaying && player.currentMediaItem?.mediaId == second.id
            }
            instrumentation.waitForIdleSync()
            instrumentation.runOnMainSync {
                val widget = RadioWidget.views(context).apply(context, android.widget.FrameLayout(context))
                assertEquals(context.getString(R.string.playing), widget.findViewById<TextView>(R.id.widget_status).text.toString())
                val density = context.resources.displayMetrics.density
                val width = (300 * density).toInt()
                val height = (64 * density).toInt()
                widget.measure(android.view.View.MeasureSpec.makeMeasureSpec(width, android.view.View.MeasureSpec.EXACTLY),
                    android.view.View.MeasureSpec.makeMeasureSpec(height, android.view.View.MeasureSpec.EXACTLY))
                widget.layout(0, 0, width, height)
                val bitmap = android.graphics.Bitmap.createBitmap(width, height, android.graphics.Bitmap.Config.ARGB_8888)
                widget.draw(android.graphics.Canvas(bitmap))
                java.io.File(context.getExternalFilesDir(null), "widget-preview.png").outputStream().use {
                    bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
                }
                bitmap.recycle()
                widget.findViewById<android.view.View>(R.id.widget_toggle).performClick()
            }
            await("Widget pause button did not stop the stream") { !player.playWhenReady && player.mediaItemCount == 0 }
            instrumentation.runOnMainSync {
                val widget = TranscriptWidget.views(context).apply(context, android.widget.FrameLayout(context))
                assertEquals("Север 2", widget.findViewById<TextView>(R.id.transcript_widget_name).text.toString())
                widget.findViewById<android.view.View>(R.id.transcript_widget_toggle).performClick()
            }
            await("Transcript widget must start the selected channel") { player.isStreamPlaying && player.currentMediaItem?.mediaId == second.id }
            instrumentation.runOnMainSync {
                TranscriptWidget.views(context).apply(context, android.widget.FrameLayout(context))
                    .findViewById<android.view.View>(R.id.transcript_widget_toggle).performClick()
            }
            await("Transcript widget must stop playback") { !player.playWhenReady && player.mediaItemCount == 0 }
        } finally {
            instrumentation.runOnMainSync {
                controller?.let { it.pause(); it.stop(); it.clearMediaItems(); it.volume = 1f }
                engine.setPlaybackActive(false); engine.setRequested(oldRequest)
                detector.setSquelchEnabled(oldDetectorSquelch)
                preferences.edit().apply {
                    if (hadSquelch) putBoolean("squelch_enabled", oldSquelch) else remove("squelch_enabled")
                }.commit()
                channels?.finish(); main?.finish()
                future?.let { MediaController.releaseFuture(it) }
                if (!hadRequest) preferences.edit().remove("transcription_requested").commit()
            }
            try {
                await("Playback service did not finish cleanup") {
                    @Suppress("DEPRECATION")
                    val running = context.getSystemService(ActivityManager::class.java).getRunningServices(50)
                    running.none { it.service.className == PlaybackService::class.java.name } && !engine.busy
                }
            } finally {
                instrumentation.runOnMainSync { fixture.restore() }
                serving.set(false); server.close(); serverThread.join(1000)
            }
        }
    }
}

