package ru.echo.radio

import android.content.Context
import android.os.SystemClock
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

@androidx.media3.common.util.UnstableApi
@RunWith(AndroidJUnit4::class)
class SpeechIndicatorPlaybackTest {
    @Test fun indicatorFollowsAudioOutputWithSquelch() = checkPlayback(true)
    @Test fun indicatorFollowsAudioOutputWithoutSquelch() = checkPlayback(false)

    private fun checkPlayback(squelch: Boolean) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val detector = SpeechDetector.get(context)
        val previousSquelch = detector.squelchEnabled
        val rate = 44100
        val frameBytes = 4
        val speech = instrumentation.context.assets.open("russian-speech.pcm").use { it.readBytes() }.take(rate * frameBytes * 3).toByteArray()
        val leadSeconds = if (squelch) 3 else 1
        val pcm = ByteArray(rate * frameBytes * leadSeconds) + speech + ByteArray(rate * frameBytes * 2)
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(36 + pcm.size); put("WAVEfmt ".toByteArray())
            putInt(16); putShort(1); putShort(2); putInt(rate); putInt(rate * frameBytes)
            putShort(frameBytes.toShort()); putShort(16); put("data".toByteArray()); putInt(pcm.size)
        }.array()
        val file = File(context.cacheDir, "speech-indicator-test.wav").apply { writeBytes(header + pcm) }
        var player: ExoPlayer? = null
        var firstRaw: Long? = null
        var firstAudible: Long? = null
        var finished = false
        try {
            instrumentation.runOnMainSync {
                detector.setActive(false)
                detector.setSquelchEnabled(squelch)
                detector.setActive(true)
                val renderers = object : DefaultRenderersFactory(context) {
                    override fun buildAudioSink(context: Context, enableFloatOutput: Boolean,
                        enableAudioOutputPlaybackParams: Boolean): AudioSink {
                        val processor = TranscriptionAudioProcessor(TranscriptionEngine.get(context), detector)
                        val sink = DefaultAudioSink.Builder(context).setEnableFloatOutput(false)
                            .setAudioProcessors(arrayOf(processor)).build()
                        return SpeechTimedAudioSink(sink, processor, detector)
                    }
                }
                player = ExoPlayer.Builder(context, renderers).build().apply {
                    volume = 0f // Exercise real AudioTrack timing without playing test speech aloud.
                    setMediaItem(MediaItem.fromUri(file.toURI().toString()))
                    prepare(); play()
                }
            }
            val earliestSpeech = if (squelch) 3800L else 1000L
            val tailPosition = leadSeconds * 1000L + speech.size * 1000L / (rate * frameBytes) +
                (if (squelch) SpeechTiming.LOOK_AHEAD_MS else 0) + 700
            val deadline = SystemClock.elapsedRealtime() + 15_000
            while (!finished && SystemClock.elapsedRealtime() < deadline) {
                instrumentation.runOnMainSync {
                    val active = player!!
                    assertNull(active.playerError)
                    val position = active.currentPosition
                    if (detector.state == SpeechDetector.State.SPEECH && firstRaw == null) firstRaw = position
                    if (detector.playbackState == SpeechDetector.State.SPEECH) {
                        assertTrue("Indicator must not lead buffered speech: position=$position, earliest=$earliestSpeech", position >= earliestSpeech - 80)
                        if (firstAudible == null) firstAudible = position
                    }
                    if (position >= tailPosition) {
                        assertEquals("Indicator must return to waiting during the played silence", SpeechDetector.State.LISTENING, detector.playbackState)
                        finished = true
                    }
                }
                SystemClock.sleep(20)
            }
            assertTrue("Playback did not reach trailing silence", finished)
            assertNotNull("Raw VAD must detect the fixture", firstRaw)
            assertNotNull("Playback indicator must show the played speech", firstAudible)
            if (squelch) assertTrue("Indicator must wait for the look-ahead audio to play: raw=$firstRaw audible=$firstAudible", firstAudible!! - firstRaw!! >= 500)
            android.util.Log.i("EchoSpeechTimingTest", "squelch=$squelch rawMs=$firstRaw audibleMs=$firstAudible")
        } finally {
            instrumentation.runOnMainSync {
                player?.release()
                detector.setActive(false)
                detector.setSquelchEnabled(previousSquelch)
            }
            file.delete()
        }
    }
}
