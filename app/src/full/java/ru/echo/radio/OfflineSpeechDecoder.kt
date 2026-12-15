package ru.echo.radio

import com.k2fsa.sherpa.onnx.*
import android.content.res.AssetManager

/** A local decoder consumes completed VAD phrases without changing playback audio. */
internal interface SpeechDecoder : AutoCloseable {
    fun decode(samples: FloatArray): String
}

internal class OfflineSpeechDecoder(assets: AssetManager) : SpeechDecoder {
    private val recognizer = OfflineRecognizer(assetManager = assets, config = OfflineRecognizerConfig(
        featConfig = FeatureConfig(sampleRate = 16000, featureDim = 64),
        modelConfig = OfflineModelConfig(
            nemo = OfflineNemoEncDecCtcModelConfig(model = "models/gigaam-v4-ctc-e2e/model.int8.onnx"),
            tokens = "models/gigaam-v4-ctc-e2e/tokens.txt", numThreads = 3, provider = "cpu"),
    ))

    override fun decode(samples: FloatArray): String {
        val stream = recognizer.createStream()
        try {
            stream.acceptWaveform(samples, 16000)
            recognizer.decode(stream)
            return recognizer.getResult(stream).text.trim()
        } finally { stream.release() }
    }

    override fun close() = recognizer.release()
}
