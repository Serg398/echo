package ru.echo.radio

/** Runs on the recognition worker. Silero already waits 350 ms before ending speech. */
internal class SpeechPhrases {
    private val history = SpeechContext(capacity = 9600)
    private val phrase = FloatArray(16000 * 8)
    private var size = 0
    private var quiet = 0
    private var preceding = 0L

    fun reset() {
        size = 0
        quiet = 0
        preceding = 0
        history.reset()
    }

    fun accept(samples: FloatArray, speech: Boolean): FloatArray? {
        if (size == 0 && !speech) {
            history.append(samples)
            preceding += samples.size
            return null
        }
        val input = if (size == 0) history.expand(preceding, samples) else samples
        val count = minOf(input.size, phrase.size - size)
        input.copyInto(phrase, size, 0, count)
        size += count
        quiet = if (speech) 0 else quiet + count
        if (quiet < 16000 * 150 / 1000 && size < phrase.size) return null
        val completed = phrase.copyOf(size)
        reset()
        if (speech && count < input.size) {
            input.copyInto(phrase, 0, count)
            size = input.size - count
        }
        return completed
    }
}
