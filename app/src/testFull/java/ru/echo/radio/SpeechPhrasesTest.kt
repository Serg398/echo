package ru.echo.radio

import org.junit.Assert.*
import org.junit.Test

class SpeechPhrasesTest {
    @Test fun shortPauseJoinsWordsAndCompletedAudioIsNotRepeated() {
        val phrases = SpeechPhrases()
        phrases.accept(FloatArray(12000) { 1f }, false)
        phrases.accept(FloatArray(1000) { 2f }, true)
        assertNull(phrases.accept(FloatArray(2300), false))
        phrases.accept(FloatArray(1000) { 3f }, true)
        val result = phrases.accept(FloatArray(2400), false)!!
        assertEquals(9600 + 1000 + 2300 + 1000 + 2400, result.size)
        assertEquals(3f, result[result.size - 2401], 0f)
        phrases.accept(floatArrayOf(4f), true)
        assertEquals(2401, phrases.accept(FloatArray(2400), false)!!.size)
    }

    @Test fun longSpeechSplitsWithoutDroppingSamplesAndResetDropsPendingSpeech() {
        val phrases = SpeechPhrases()
        repeat(127) { assertNull(phrases.accept(FloatArray(1000), true)) }
        val last = FloatArray(1500) { it.toFloat() }
        assertEquals(128000, phrases.accept(last, true)!!.size)
        val next = phrases.accept(FloatArray(2400), false)!!
        assertArrayEquals(last.copyOfRange(1000, 1500), next.copyOf(500), 0f)
        phrases.accept(last, true)
        phrases.reset()
        assertNull(phrases.accept(FloatArray(2400), false))
    }
}
