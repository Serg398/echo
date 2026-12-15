package ru.echo.radio

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Streaming windowed-sinc resampling with an anti-alias filter and bounded history. */
internal class Pcm16Resampler(private val sourceRate: Int) {
    private val radius = 16
    private var positionNumerator = radius * 16000L
    private var samples = FloatArray(radius)
    private var retained = radius
    private val filters = Array(128) { phase ->
        val cutoff = minOf(1.0, 16000.0 / sourceRate) * 0.9
        val coefficients = DoubleArray(radius * 2) { tap ->
            val x = tap - radius + 1 - phase / 128.0
            val sinc = if (x == 0.0) cutoff else sin(PI * cutoff * x) / (PI * x)
            sinc * (0.5 + 0.5 * cos(PI * x / radius))
        }
        val sum = coefficients.sum()
        FloatArray(coefficients.size) { (coefficients[it] / sum).toFloat() }
    }

    fun convert(pcm: ByteArray, channels: Int = 1): FloatArray {
        val frames = pcm.size / (2 * channels)
        val offset = if (sourceRate == 16000) 0 else retained
        val end = offset + frames
        if (samples.size < end) samples = samples.copyOf(maxOf(end, samples.size * 2))
        var byte = 0
        for (i in offset until end) {
            var sum = 0L
            repeat(channels) {
                sum += ((pcm[byte].toInt() and 255) or (pcm[byte + 1].toInt() shl 8))
                byte += 2
            }
            samples[i] = (sum / channels) / 32768f
        }
        if (sourceRate == 16000) return samples.copyOf(end)
        // The recognizer can still own the previous output. Reuse only the input history.
        val span = ((end - radius) * 16000L - positionNumerator).coerceAtLeast(0)
        val output = FloatArray(((span + sourceRate - 1) / sourceRate).toInt())
        var count = 0
        while (count < output.size) {
            val base = (positionNumerator / 16000).toInt()
            val filter = filters[((positionNumerator % 16000) * 128 / 16000).toInt()]
            var value = 0f
            for (tap in filter.indices) value += samples[base - radius + 1 + tap] * filter[tap]
            output[count++] = value
            positionNumerator += sourceRate
        }
        val consumed = ((positionNumerator / 16000).toInt() - radius).coerceAtLeast(0)
        samples.copyInto(samples, 0, consumed, end)
        retained = end - consumed
        positionNumerator -= consumed * 16000L
        return output
    }
}
