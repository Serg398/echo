package ru.echo.radio

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Streaming windowed-sinc resampling with an anti-alias filter and bounded history. */
internal class Pcm16Resampler(private val sourceRate: Int) {
    private val radius = 16
    private val step = sourceRate / 16000.0
    private var positionNumerator = radius * 16000L
    private var history = FloatArray(radius)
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

    fun convert(pcm: ByteArray): FloatArray {
        val input = FloatArray(pcm.size / 2) { i ->
            ((pcm[i * 2].toInt() and 255) or (pcm[i * 2 + 1].toInt() shl 8)).toShort() / 32768f
        }
        if (sourceRate == 16000) return input
        val samples = history + input
        val output = FloatArray((input.size / step).toInt() + 64)
        var count = 0
        while (positionNumerator / 16000 + radius < samples.size) {
            val base = (positionNumerator / 16000).toInt()
            val filter = filters[((positionNumerator % 16000) * 128 / 16000).toInt()]
            var value = 0f
            for (tap in filter.indices) value += samples[base - radius + 1 + tap] * filter[tap]
            output[count++] = value
            positionNumerator += sourceRate
        }
        val consumed = ((positionNumerator / 16000).toInt() - radius).coerceAtLeast(0)
        history = samples.copyOfRange(consumed, samples.size)
        positionNumerator -= consumed * 16000L
        return output.copyOf(count)
    }
}
