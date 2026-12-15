package ru.echo.radio

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import java.nio.ByteBuffer
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Low-latency VAD, independent of the slower phrase recognizer. Never changes playback PCM. */
class SpeechDetector private constructor(context: Context) {
    enum class State { OFF, LISTENING, SPEECH, ERROR }
    data class Activity(val through: Long = 0, val intervals: List<LongRange> = emptyList(), val available: Boolean = false,
        val speechIntervals: List<LongRange> = intervals, val preparing: Boolean = false)
    internal val playbackClock = SpeechPlaybackClock()
    @Volatile var activity = Activity()
        private set
    @Volatile var squelchEnabled = false
        private set
    fun setSquelchEnabled(enabled: Boolean) {
        if (squelchEnabled != enabled) Log.i("EchoSpeechDetector", "squelch=$enabled")
        squelchEnabled = enabled
    }
    private data class Packet(val pcm: ByteArray, val rate: Int, val channels: Int, val epoch: Int, val start: Long)
    private val assets = context.applicationContext.assets
    private val main = Handler(Looper.getMainLooper())
    private val listeners = mutableSetOf<(State) -> Unit>()
    private val epoch = AtomicInteger()
    @Volatile private var generation = 0
    @Volatile private var queue: ArrayBlockingQueue<Packet>? = null
    @Volatile var state = State.OFF
        private set
    val playbackState: State get() {
        if (state == State.OFF || state == State.ERROR) return state
        val frame = playbackClock.sourceFrame() ?: return State.LISTENING
        val detected = activity
        return if (detected.available && detected.speechIntervals.any { frame in it }) State.SPEECH else State.LISTENING
    }

    fun observe(listener: (State) -> Unit) { listeners.add(listener); listener(state) }
    fun removeObserver(listener: (State) -> Unit) { listeners.remove(listener) }
    private fun publish(value: State) {
        if (value == state) return
        state = value
        listeners.toList().forEach { it(value) }
    }

    fun setActive(active: Boolean) {
        if (active == (queue != null)) return
        val token = ++generation
        queue = null
        activity = Activity(preparing = active)
        if (!active) { publish(State.OFF); return }
        val packets = ArrayBlockingQueue<Packet>(16)
        queue = packets
        publish(State.LISTENING)
        Thread({
            var vad: Vad? = null
            try {
                vad = Vad(assetManager = assets, config = VadModelConfig(
                    sileroVadModelConfig = SileroVadModelConfig(
                        model = "models/silero-vad/silero_vad.onnx",
                        threshold = 0.5f, minSpeechDuration = 0.128f,
                        minSilenceDuration = 0.35f, maxSpeechDuration = 8f),
                    sampleRate = 16000, numThreads = 1))
                var rate = 0
                var currentEpoch = -1
                var resampler: Pcm16Resampler? = null
                var lastPacket = SystemClock.elapsedRealtime()
                var speaking = false
                val intervals = mutableListOf<LongRange>()
                var speechStart: Long? = null
                var indicatorStart: Long? = null
                val indicatorIntervals = mutableListOf<LongRange>()
                fun report(value: Boolean) {
                    if (speaking == value) return
                    speaking = value
                    Log.d("EchoSpeechDetector", "speech=$value squelch=$squelchEnabled")
                    main.post { if (token == generation) publish(if (value) State.SPEECH else State.LISTENING) }
                }
                while (token == generation) {
                    val packet = packets.poll(100, TimeUnit.MILLISECONDS)
                    if (token != generation) break
                    if (packet == null) {
                        if (SystemClock.elapsedRealtime() - lastPacket > 1000) {
                            vad.reset(); vad.clear(); report(false)
                        }
                        continue
                    }
                    lastPacket = SystemClock.elapsedRealtime()
                    if (rate != packet.rate || currentEpoch != packet.epoch) {
                        vad.reset(); vad.clear(); report(false)
                        rate = packet.rate; currentEpoch = packet.epoch
                        resampler = Pcm16Resampler(rate)
                        intervals.clear(); speechStart = null
                        indicatorIntervals.clear(); indicatorStart = null
                    }
                    vad.acceptWaveform(resampler!!.convert(PcmMono.convert(packet.pcm, packet.channels)))
                    val detected = vad.isSpeechDetected()
                    val end = packet.start + packet.pcm.size / (packet.channels * 2)
                    // The gate's pre-roll includes quiet lead-in; it must not light the indicator.
                    if (detected && indicatorStart == null) indicatorStart = packet.start
                    if (!detected && indicatorStart != null) {
                        indicatorIntervals.add(indicatorStart!!..end); indicatorStart = null
                    }
                    indicatorIntervals.removeAll { it.last < end - rate * 5L }
                    if (detected && speechStart == null) speechStart = maxOf(0L, packet.start - SpeechTiming.preRollFrames(rate))
                    if (!detected && speechStart != null) {
                        intervals.add(speechStart!!..end); speechStart = null
                    }
                    intervals.removeAll { it.last < end - rate * 5L }
                    if (token == generation && packet.epoch == epoch.get()) {
                        activity = Activity(end, intervals.toList() + listOfNotNull(speechStart?.let { it..end }), true,
                            indicatorIntervals.toList() + listOfNotNull(indicatorStart?.let { it..end }))
                    }
                    report(detected)
                    // Completed phrases are not needed here; do not retain their audio.
                    while (!vad.empty()) vad.pop()
                }
            } catch (error: Throwable) {
                Log.e("EchoSpeechDetector", "Speech detection failed", error)
                main.post { if (token == generation) { queue = null; activity = Activity(); publish(State.ERROR) } }
            } finally { vad?.release() }
        }, "echo-speech-detector").apply { priority = Thread.NORM_PRIORITY - 1; start() }
    }

    fun offer(input: ByteBuffer, rate: Int, channels: Int, startFrame: Long) {
        val packets = queue ?: return
        val copy = input.duplicate()
        val frameBytes = channels * 2
        var inputFrames = startFrame
        while (copy.remaining() >= frameBytes) {
            val bytes = ByteArray(minOf(copy.remaining() / frameBytes, 2048) * frameBytes)
            copy.get(bytes)
            val start = inputFrames
            inputFrames += bytes.size / frameBytes
            if (!packets.offer(Packet(bytes, rate, channels, epoch.get(), start))) {
                packets.clear(); epoch.incrementAndGet(); break
            }
        }
    }

    fun discontinuity() { queue?.clear(); epoch.incrementAndGet(); activity = Activity(preparing = queue != null); playbackClock.reset() }

    companion object {
        @Volatile private var instance: SpeechDetector? = null
        fun get(context: Context): SpeechDetector = instance ?: synchronized(this) {
            instance ?: SpeechDetector(context).also { instance = it }
        }
    }
}
