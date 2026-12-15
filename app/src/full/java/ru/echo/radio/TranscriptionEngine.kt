package ru.echo.radio

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.io.File
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.atomic.AtomicInteger

/** One local recognizer, independent of screens. No microphone or audio upload. */
class TranscriptionEngine internal constructor(context: Context,
    decoderFactory: (() -> SpeechDecoder)? = null) {
    enum class State { OFF, STARTING, LISTENING, STOPPING, ERROR }
    data class Message(val id: Long, val timeMillis: Long, val text: String)
    data class Snapshot(val state: State, val messages: List<Message> = emptyList(),
        val message: Int = 0)
    private data class Packet(val samples: FloatArray, val speech: Boolean, val epoch: Int, val stream: Int)

    private val widgetContext = context.applicationContext
    private val filesDir = context.applicationContext.filesDir
    private val preferences = context.applicationContext.getSharedPreferences("radio", Context.MODE_PRIVATE)
    private val assets = context.applicationContext.assets
    private val createDecoder: () -> SpeechDecoder = decoderFactory ?: { OfflineSpeechDecoder(assets) }
    private val main = Handler(Looper.getMainLooper())
    private val queue = ArrayBlockingQueue<Packet>(512)
    private val epoch = AtomicInteger()
    @Volatile private var generation = 0
    private var worker: Thread? = null
    private var nextMessageId = 0L
    private val listeners = mutableSetOf<(Snapshot) -> Unit>()
    @Volatile var enabled = false
        private set
    var snapshot = Snapshot(State.OFF)
        private set
    val busy get() = enabled || worker != null
    // Default to off on a fresh install, then retain the user's explicit choice.
    var requested = preferences.getBoolean("transcription_requested", false)
        private set
    private var playbackActive = false
    fun setRequested(value: Boolean) {
        requested = value
        preferences.edit().putBoolean("transcription_requested", value).apply()
        reconcilePlayback()
        TranscriptWidget.updateAll(widgetContext)
    }

    fun setPlaybackActive(value: Boolean) {
        playbackActive = value
        reconcilePlayback()
    }

    fun retry() {
        if (requested && playbackActive && !busy) start()
    }

    private fun reconcilePlayback() {
        if (requested && playbackActive) {
            if (snapshot.state == State.OFF && !busy) start()
        } else if (enabled || snapshot.state == State.ERROR) stop()
    }

    init {
        // Remove only retired engine files; preserve channels and transcription history.
        preferences.edit().remove("speech_backend").remove("recognition_model").apply()
        val retired = listOf(File(filesDir, "zipformer-small-ru-int8"),
            File(filesDir, "zipformer-small-ru-int8-staging"), File(filesDir, "vosk-model-small-ru-0.22"),
            File(filesDir, "speech-model-staging"),
            File(context.applicationContext.cacheDir, "vosk-model-small-ru-0.22.zip.part"))
        if (retired.any { it.exists() }) Thread({
            retired.forEach { if (!it.deleteRecursively()) Log.w("EchoTranscription", "Could not remove retired model") }
        }, "echo-model-cleanup").start()
    }

    fun observe(listener: (Snapshot) -> Unit) {
        check(Looper.myLooper() == Looper.getMainLooper())
        listeners.add(listener)
        listener(snapshot)
    }
    fun removeObserver(listener: (Snapshot) -> Unit) { listeners.remove(listener) }
    private fun update(value: Snapshot) {
        snapshot = value
        listeners.toList().forEach { it(value) }
    }
    fun clear() { discontinuity(); update(snapshot.copy(messages = emptyList())) }

    fun start() {
        if (busy) return
        discontinuity()
        enabled = true
        val token = ++generation
        queue.clear()
        update(snapshot.copy(state = State.STARTING, message = 0))
        worker = Thread({
            var decoder: SpeechDecoder? = null
            var currentEpoch = -1
            var currentStream = -1
            val phrases = SpeechPhrases()
            try {
                decoder = createDecoder()
                post(token) { update(snapshot.copy(state = State.LISTENING)) }
                while (enabled && token == generation) {
                    val packet = queue.poll(250, java.util.concurrent.TimeUnit.MILLISECONDS) ?: continue
                    if (token != generation) break
                    if (packet.epoch != epoch.get()) continue
                    if (packet.epoch != currentEpoch || packet.stream != currentStream) {
                        phrases.reset()
                        currentEpoch = packet.epoch
                        currentStream = packet.stream
                    }
                    phrases.accept(packet.samples, packet.speech)?.let { phrase ->
                        val text = decoder.decode(phrase)
                        val formatted = SpeechText.capitalizeSentences(text)
                        val receivedAt = System.currentTimeMillis()
                        if (formatted.isNotEmpty()) post(token) {
                            if (packet.epoch != epoch.get()) return@post
                            val message = Message(++nextMessageId, receivedAt, formatted)
                            update(snapshot.copy(messages = (snapshot.messages + message).takeLast(100)))
                        }
                    }
                }
            } catch (error: Exception) {
                Log.e("EchoTranscription", "Recognition failed", error)
                reportFailure(token)
            } catch (error: LinkageError) {
                Log.e("EchoTranscription", "Native recognizer unavailable", error)
                reportFailure(token)
            } finally {
                decoder?.close()
                val completed = Thread.currentThread()
                main.post {
                    if (worker === completed) worker = null
                    update(if (snapshot.state == State.STOPPING) snapshot.copy(state = State.OFF) else snapshot)
                    reconcilePlayback()
                }
            }
        }, "echo-recognizer").apply { priority = Thread.NORM_PRIORITY - 1; start() }
    }

    private fun reportFailure(token: Int) = post(token) {
        enabled = false
        update(snapshot.copy(state = State.ERROR, message = R.string.transcript_engine_error))
    }
    fun stop() {
        enabled = false
        generation++
        discontinuity()
        update(snapshot.copy(state = if (worker != null) State.STOPPING
            else State.OFF, message = 0))
    }

    internal val inputEpoch: Int get() = if (enabled) epoch.get() else -1

    /** Samples are immutable after resampling. Never wait for GigaAM on the detector thread. */
    internal fun offer(samples: FloatArray, speech: Boolean, inputEpoch: Int, stream: Int) {
        if (!enabled || inputEpoch != epoch.get()) return
        if (!queue.offer(Packet(samples, speech, inputEpoch, stream))) discontinuity()
    }
    fun discontinuity() { epoch.incrementAndGet(); queue.clear() }
    private fun post(token: Int, action: () -> Unit) { main.post { if (token == generation) action() } }

    companion object {
        @Volatile private var instance: TranscriptionEngine? = null
        fun get(context: Context): TranscriptionEngine = instance ?: synchronized(this) {
            instance ?: TranscriptionEngine(context).also { instance = it }
        }
    }
}
