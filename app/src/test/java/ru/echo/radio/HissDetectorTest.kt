package ru.echo.radio

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class HissDetectorTest {
    @Test fun gainDropAndBriefGapDoNotOpenGateOnHiss() {
        val detector = HissDetector()
        val random = Random(123)
        for (gain in listOf(1f, 1f, 1f, 1f, 0.25f, 0f, 1f, 1f, 1f)) {
            detector.accept(FloatArray(512) { gain * (random.nextFloat() - 0.5f) })
            if (gain < 1f) assertFalse(detector.acceptsSpeech(true, false))
        }
        assertFalse(detector.acceptsSpeech(true, false))
    }

    @Test fun steadyNoiseAcrossPacketBoundariesGivesWayToVoicedSound() {
        val detector = HissDetector()
        val random = Random(42)
        repeat(10) { detector.accept(FloatArray(317) { random.nextFloat() - 0.5f }) }
        assertFalse(detector.acceptsSpeech(true, false))
        detector.accept(FloatArray(2048) { kotlin.math.sin(it * 0.08).toFloat() })
        assertTrue(detector.acceptsSpeech(true, false))
    }

    @Test fun startupRejectionDoesNotCarryOverToNewSpeech() {
        val detector = HissDetector()
        val random = Random(13)
        repeat(70) { i ->
            val gain = if (i % 2 == 0) 1f else 0.1f
            detector.accept(FloatArray(512) { gain * (random.nextFloat() - 0.5f) })
            if (i >= 3) assertFalse(detector.acceptsSpeech(true, false))
        }
        assertFalse(detector.acceptsSpeech(false, false))
        assertTrue(detector.acceptsSpeech(true, false))
    }

    @Test fun voicedStartDoesNotHaveToWaitForWarmup() {
        val detector = HissDetector()
        detector.accept(FloatArray(2048) { kotlin.math.sin(it * 0.08).toFloat() })
        assertTrue(detector.acceptsSpeech(true, false))
    }
}
