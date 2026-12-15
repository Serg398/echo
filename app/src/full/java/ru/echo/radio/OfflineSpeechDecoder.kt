package ru.echo.radio

import com.k2fsa.sherpa.onnx.*
import android.content.res.AssetManager

/** A local decoder consumes completed VAD phrases without changing playback audio. */
internal interface SpeechDecoder : AutoCloseable {
    fun reset()
    fun accept(pcm: ByteArray, sourceRate: Int): List<String>
}

internal class OfflineSpeechDecoder(assets: AssetManager) : SpeechDecoder {
    private val recognizer = OfflineRecognizer(assetManager = assets, config = OfflineRecognizerConfig(
        featConfig = FeatureConfig(sampleRate = 16000, featureDim = 64),
        modelConfig = OfflineModelConfig(
            nemo = OfflineNemoEncDecCtcModelConfig(model = "models/gigaam-v4-ctc-e2e/model.int8.onnx"),
            tokens = "models/gigaam-v4-ctc-e2e/tokens.txt", numThreads = 3, provider = "cpu"),
    ))
    private val vad = try {
        Vad(assetManager = assets, config = VadModelConfig(sileroVadModelConfig = SileroVadModelConfig(
            model = "models/silero-vad/silero_vad.onnx",
            threshold = 0.5f, minSilenceDuration = 0.5f, minSpeechDuration = 0.2f,
            maxSpeechDuration = 8f), sampleRate = 16000, numThreads = 1))
    } catch (error: Throwable) { recognizer.release(); throw error }
    private var rate = 0
    private var resampler: Pcm16Resampler? = null
    private val context = SpeechContext()

    override fun reset() { vad.reset(); vad.clear(); context.reset(); rate = 0; resampler = null }

    override fun accept(pcm: ByteArray, sourceRate: Int): List<String> {
        if (rate != sourceRate) { reset(); rate = sourceRate; resampler = Pcm16Resampler(sourceRate) }
        val samples = resampler!!.convert(pcm)
        context.append(samples)
        vad.acceptWaveform(samples)
        val results = mutableListOf<String>()
        while (!vad.empty()) {
            val segment = vad.front()
            try {
                recognizer.createStream().use { stream ->
                    // Include quiet initial consonants preceding the detector's speech boundary.
                    stream.acceptWaveform(context.expand(segment.start, segment.samples), 16000)
                    recognizer.decode(stream)
                    val text = recognizer.getResult(stream).text.trim()
                    if (text.isNotEmpty()) results.add(text)
                }
            } finally { vad.pop() }
        }
        return results
    }

    override fun close() { vad.release(); recognizer.release() }
}
