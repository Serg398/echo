package ru.echo.radio

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class SpeechContextTest {
    @Test fun retainsQuietHalfSecondBeforeVadSpeechBoundary() {
        val context = SpeechContext()
        val audio = FloatArray(24000)
        for (sample in 8000 until 16000) audio[sample] = 0.01f
        for (sample in 16000 until 20000) audio[sample] = 0.5f
        context.append(audio)
        val expanded = context.expand(16000, audio.copyOfRange(16000, 20000))
        val quietStart = expanded.indexOfFirst { it == 0.01f }
        val loudStart = expanded.indexOfFirst { it == 0.5f }
        assertEquals("The recognizer must receive the whole quiet beginning", 8000, loudStart - quietStart)
    }

    @Test fun prependsOriginalSamplesBeforeSpeechBoundary() {
        val context = SpeechContext(capacity = 20, preRollSamples = 4)
        context.append(FloatArray(12) { it.toFloat() })
        assertArrayEquals(floatArrayOf(2f,3f,4f,5f,6f,7f,8f),
            context.expand(6, floatArrayOf(6f,7f,8f)), 0f)
    }

    @Test fun worksAfterHistoryWraps() {
        val context = SpeechContext(capacity = 8, preRollSamples = 3)
        context.append(FloatArray(10) { it.toFloat() })
        assertArrayEquals(floatArrayOf(4f,5f,6f,7f,8f), context.expand(7, floatArrayOf(7f,8f)), 0f)
    }

    @Test fun doesNotRepeatWordsFromPreviousSegment() {
        val context = SpeechContext(capacity = 20, preRollSamples = 6)
        context.append(FloatArray(16) { it.toFloat() })
        context.expand(5, floatArrayOf(5f,6f,7f,8f))
        assertArrayEquals(floatArrayOf(9f,10f,11f), context.expand(10, floatArrayOf(10f,11f)), 0f)
    }

    @Test fun streamResetDiscardsOldAudio() {
        val context = SpeechContext(capacity = 20, preRollSamples = 4)
        context.append(FloatArray(16) { 99f })
        context.reset()
        context.append(floatArrayOf(1f,2f,3f))
        assertArrayEquals(floatArrayOf(1f,2f,3f), context.expand(2, floatArrayOf(3f)), 0f)
    }
}
