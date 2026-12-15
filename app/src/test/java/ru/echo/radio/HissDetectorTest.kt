package ru.echo.radio

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class HissDetectorTest {
    @Test fun steadyNoiseAcrossPacketBoundariesGivesWayToVoicedSound() {
        val detector = HissDetector()
        val random = Random(42)
        repeat(10) { detector.accept(FloatArray(317) { random.nextFloat() - 0.5f }) }
        assertTrue(detector.steady)
        detector.accept(FloatArray(2048) { kotlin.math.sin(it * 0.08).toFloat() })
        assertFalse(detector.steady)
    }
}
