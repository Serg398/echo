package ru.echo.radio

/** Bounded PCM history indexed in the same 16 kHz sample timeline as the VAD. */
internal class SpeechContext(
    private val capacity: Int = 16_000 * 12,
    private val preRollSamples: Int = (SpeechTiming.preRollFrames(16_000)).toInt(),
) {
    private val samples = FloatArray(capacity)
    private var total = 0L
    private var previousEnd = 0L

    fun append(input: FloatArray) {
        for (sample in input) { samples[(total % capacity).toInt()] = sample; total++ }
    }

    fun expand(start: Long, speech: FloatArray): FloatArray {
        val from = maxOf(0L, total - capacity, previousEnd, start - preRollSamples)
        val until = minOf(start, total)
        val prefixSize = (until - from).coerceAtLeast(0).toInt()
        val result = FloatArray(prefixSize + speech.size)
        for (i in 0 until prefixSize) result[i] = samples[((from + i) % capacity).toInt()]
        speech.copyInto(result, prefixSize)
        previousEnd = maxOf(previousEnd, start + speech.size)
        return result
    }

    fun reset() { total = 0; previousEnd = 0 }
}
