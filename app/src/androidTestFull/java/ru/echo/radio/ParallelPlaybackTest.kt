package ru.echo.radio

import android.content.ComponentName
import android.content.Intent
import android.os.SystemClock
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.util.concurrent.ListenableFuture
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
@androidx.media3.common.util.UnstableApi
class ParallelPlaybackTest {
    @Test fun streamContinuesWhenAnotherPlayerAcquiresAudioFocus() = checkParallelPlayback(false)
    @Test fun streamContinuesWithVoiceMessagesFromAnotherAppUid() = checkParallelPlayback(true)

    @android.annotation.SuppressLint("UnspecifiedRegisterReceiverFlag")
    private fun checkParallelPlayback(external: Boolean) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val wave = java.io.File(context.cacheDir, "parallel-playback-test.wav")
        val pcm = ByteArray(16_000 * 2 * 30)
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(36 + pcm.size); put("WAVEfmt ".toByteArray())
            putInt(16); putShort(1); putShort(1); putInt(16000); putInt(32000)
            putShort(2); putShort(16); put("data".toByteArray()); putInt(pcm.size)
        }.array()
        wave.outputStream().use { it.write(header); it.write(pcm) }
        var future: ListenableFuture<MediaController>? = null
        var controller: MediaController? = null
        var other: ExoPlayer? = null
        var probeReceiver: android.content.BroadcastReceiver? = null
        val probe = java.util.concurrent.atomic.AtomicReference<Intent?>()
        val probeComponent = "${instrumentation.context.packageName}/ru.echo.radio.ExternalAudioProbeActivity"
        fun runProbe(arguments: String) {
            instrumentation.uiAutomation.executeShellCommand("am start -n $probeComponent --es targetPackage ${context.packageName} $arguments").use {
                android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes()
            }
        }
        val activity = instrumentation.startActivitySync(Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        fun await(condition: () -> Boolean): Boolean {
            val deadline = SystemClock.elapsedRealtime() + 15_000
            while (SystemClock.elapsedRealtime() < deadline) {
                var ready = false
                instrumentation.runOnMainSync { ready = condition() }
                if (ready) return true
                SystemClock.sleep(100)
            }
            return false
        }
        try {
            instrumentation.runOnMainSync {
                future = MediaController.Builder(context,
                    SessionToken(context, ComponentName(context, PlaybackService::class.java))).buildAsync()
            }
            controller = future!!.get(10, TimeUnit.SECONDS)
            val radio = controller!!
            instrumentation.runOnMainSync {
                radio.volume = 0f
                radio.setMediaItem(MediaItem.fromUri(android.net.Uri.fromFile(wave)))
                radio.prepare()
                radio.play()
            }
            assertTrue("Radio must start first", await { radio.isStreamPlaying })
            if (external) {
                probeReceiver = object : android.content.BroadcastReceiver() {
                    override fun onReceive(context: android.content.Context, intent: Intent) { probe.set(intent) }
                }
                val filter = android.content.IntentFilter("ru.echo.radio.test.FOCUS_PROBE")
                if (android.os.Build.VERSION.SDK_INT >= 33) {
                    context.registerReceiver(probeReceiver, filter, android.content.Context.RECEIVER_EXPORTED)
                } else {
                    @Suppress("DEPRECATION")
                    context.registerReceiver(probeReceiver, filter)
                }
                val scenarios = listOf(
                    android.media.AudioManager.AUDIOFOCUS_GAIN to android.media.AudioManager.STREAM_MUSIC,
                    android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT to android.media.AudioManager.STREAM_MUSIC,
                    android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK to android.media.AudioManager.STREAM_MUSIC,
                    android.media.AudioManager.AUDIOFOCUS_GAIN to android.media.AudioManager.STREAM_VOICE_CALL,
                )
                for ((gain, stream) in scenarios) {
                    probe.set(null)
                    runProbe("--ei gain $gain --ei stream $stream")
                    assertTrue("External focus probe must respond", await { probe.get() != null })
                    val result = probe.get()!!
                    assertNotEquals("Probe must use another app UID", android.os.Process.myUid(), result.getIntExtra("uid", -1))
                    assertEquals("Other app must acquire audio focus", android.media.AudioManager.AUDIOFOCUS_REQUEST_GRANTED,
                        result.getIntExtra("result", -1))
                    assertTrue("Other app must play audio", result.getBooleanExtra("playing", false))
                    instrumentation.runOnMainSync {
                        assertTrue("ECHO must keep playing for gain=$gain stream=$stream", radio.isStreamPlaying)
                        assertEquals(Player.PLAYBACK_SUPPRESSION_REASON_NONE, radio.playbackSuppressionReason)
                    }
                }
                return
            }
            instrumentation.runOnMainSync {
                other = ExoPlayer.Builder(context).build().apply {
                    setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
                    volume = 0f
                    setMediaItem(MediaItem.fromUri(android.net.Uri.fromFile(wave)))
                    prepare()
                    play()
                }
            }
            assertTrue("Both players must play together", await { other?.isPlaying == true && radio.isStreamPlaying })
            SystemClock.sleep(2000)
            instrumentation.runOnMainSync {
                assertTrue("Other media must continue playing", other!!.isPlaying)
                assertTrue("Audio focus takeover must not stop ECHO", radio.isStreamPlaying)
                assertTrue(radio.playWhenReady)
                assertEquals(Player.PLAYBACK_SUPPRESSION_REASON_NONE, radio.playbackSuppressionReason)
                assertTrue("Radio playback position must advance", radio.currentPosition >= 2000)
            }
        } finally {
            if (external) runProbe("--ez finish true")
            probeReceiver?.let { context.unregisterReceiver(it) }
            instrumentation.runOnMainSync {
                other?.release()
                controller?.let { it.pause(); it.stop(); it.clearMediaItems(); it.volume = 1f }
                future?.let { MediaController.releaseFuture(it) }
                activity.finish()
            }
            wave.delete()
        }
    }
}
