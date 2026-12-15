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
    enum class Availability { UNAVAILABLE, PREPARING, READY }
    data class Activity(val through: Long = 0, val intervals: List<LongRange> = emptyList(),
        val availability: Availability = Availability.UNAVAILABLE, val speechIntervals: List<LongRange> = intervals,
        val startupReadyAt: Long = Long.MAX_VALUE)
    internal val playbackClock = SpeechPlaybackClock()
    @Volatile var activity = Activity(availability = Availability.PREPARING)
        private set
    @Volatile var squelchEnabled = false
        private set
    fun setSquelchEnabled(enabled: Boolean) {
        if (squelchEnabled != enabled) Log.i("EchoSpeechDetector", "squelch=$enabled")
        squelchEnabled = enabled
        reconcilePlayback()
    }
    private data class Packet(val pcm: ByteArray, val rate: Int, val channels: Int, val epoch: Int, val start: Long,
        val engine: TranscriptionEngine, val inputEpoch: Int)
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
        val frame = playbackClock.sourceFrame(squelchEnabled) ?: return State.LISTENING
        val detected = activity
        return if (detected.availability == Availability.READY && detected.speechIntervals.any { frame in it }) State.SPEECH else State.LISTENING
    }

    private var playbackEngine: TranscriptionEngine? = null

    fun setPlaybackEngine(engine: TranscriptionEngine?) {
        playbackEngine = engine
        if (engine == null) setActive(false) else reconcilePlayback()
    }

    private fun reconcilePlayback() {
        val engine = playbackEngine ?: return
        setActive(squelchEnabled || engine.requested || listeners.isNotEmpty())
    }

    fun observe(listener: (State) -> Unit) {
        listeners.add(listener)
        listener(state)
        reconcilePlayback()
    }
    fun removeObserver(listener: (State) -> Unit) {
        listeners.remove(listener)
        reconcilePlayback()
    }
    private fun publish(value: State) {
        if (value == state) return
        state = value
        listeners.toList().forEach { it(value) }
    }

    fun setActive(active: Boolean) {
        if (active == (queue != null)) return
        val token = ++generation
        queue = null
        activity = Activity(availability = Availability.PREPARING)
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
                        minSilenceDuration = SpeechTiming.VAD_SILENCE_MS / 1000f, maxSpeechDuration = 8f),
                    sampleRate = 16000, numThreads = 1))
                var rate = 0
                var currentEpoch = -1
                var resampler: Pcm16Resampler? = null
                var stream = 0
                var lastPacket = SystemClock.elapsedRealtime()
                var speaking = false
                lateinit var gateIntervals: SpeechIntervals
                lateinit var indicatorIntervals: SpeechIntervals
                lateinit var hiss: HissDetector
                lateinit var startup: StartupSilence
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
                        if (rate != 0 && SystemClock.elapsedRealtime() - lastPacket > 1000) {
                            rate = 0
                            vad.reset(); vad.clear(); report(false)
                        }
                        continue
                    }
                    lastPacket = SystemClock.elapsedRealtime()
                    if (rate != packet.rate || currentEpoch != packet.epoch) {
                        vad.reset(); vad.clear(); report(false)
                        rate = packet.rate; currentEpoch = packet.epoch
                        stream++
                        resampler = Pcm16Resampler(rate)
                        hiss = HissDetector()
                        startup = StartupSilence(rate)
                        val confirmation = rate.toLong() * (SpeechTiming.VAD_SILENCE_MS - SpeechTiming.SPEECH_TAIL_MS) / 1000
                        gateIntervals = SpeechIntervals(SpeechTiming.preRollFrames(rate), rate * 5L, confirmation)
                        indicatorIntervals = SpeechIntervals(0, rate * 5L, confirmation)
                    }
                    val samples = resampler!!.convert(packet.pcm, packet.channels)
                    hiss.accept(samples)
                    vad.acceptWaveform(samples)
                    val candidate = vad.isSpeechDetected()
                    val detected = hiss.acceptsSpeech(candidate, speaking)
                    val end = packet.start + packet.pcm.size / (packet.channels * 2)
                    // The gate's pre-roll includes quiet lead-in; it must not light the indicator.
                    val speech = indicatorIntervals.update(detected, packet.start, end)
                    val gate = gateIntervals.update(detected, packet.start, end)
                    if (token == generation && packet.epoch == epoch.get()) {
                        activity = Activity(end, gate, Availability.READY, speech,
                            startup.update(packet.start, end, candidate))
                        if (packet.inputEpoch >= 0) {
                            packet.engine.offer(samples, detected, packet.inputEpoch, stream)
                        }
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

    fun offer(input: ByteBuffer, rate: Int, channels: Int, startFrame: Long, engine: TranscriptionEngine) {
        val packets = queue ?: return
        val inputEpoch = engine.inputEpoch
        val copy = input.duplicate()
        val frameBytes = channels * 2
        var inputFrames = startFrame
        while (copy.remaining() >= frameBytes) {
            val bytes = ByteArray(minOf(copy.remaining() / frameBytes, 2048) * frameBytes)
            copy.get(bytes)
            val start = inputFrames
            inputFrames += bytes.size / frameBytes
            if (!packets.offer(Packet(bytes, rate, channels, epoch.get(), start, engine, inputEpoch))) {
                packets.clear(); epoch.incrementAndGet(); break
            }
        }
    }

    fun discontinuity() {
        queue?.clear()
        epoch.incrementAndGet()
        activity = Activity(availability = if (state == State.ERROR) Availability.UNAVAILABLE else Availability.PREPARING)
        playbackClock.reset()
    }

    companion object {
        @Volatile private var instance: SpeechDetector? = null
        fun get(context: Context): SpeechDetector = instance ?: synchronized(this) {
            instance ?: SpeechDetector(context).also { instance = it }
        }
    }
}
