package ru.echo.radio

import org.junit.Assert.assertEquals
import org.junit.Test

class SpeechIntervalsTest {
    @Test fun delayedEndConfirmationDoesNotPassTheNoiseAfterSpeech() {
        val history = SpeechIntervals(600, 5000,
            (SpeechTiming.VAD_SILENCE_MS - SpeechTiming.SPEECH_TAIL_MS).toLong())
        history.update(true, 1000, 1100)
        history.update(true, 2300, 2350)
        // Voice ended at 2000 ms. Silero reported silence 350 ms later.
        assertEquals(listOf(400L..2000L), history.update(false, 2350, 2400))
    }

    @Test fun gateLeadInDoesNotChangeIndicatorBoundaries() {
        val gate = SpeechIntervals(600, 5000)
        val indicator = SpeechIntervals(0, 5000)
        assertEquals(listOf(400L..1100L), gate.update(true, 1000, 1100))
        assertEquals(listOf(1000L..1100L), indicator.update(true, 1000, 1100))
        assertEquals(listOf(400L..1300L), gate.update(false, 1200, 1300))
        assertEquals(listOf(1000L..1300L), indicator.update(false, 1200, 1300))
        assertEquals(emptyList<LongRange>(), gate.update(false, 6400, 6500))
        assertEquals(emptyList<LongRange>(), indicator.update(false, 6400, 6500))
    }

    @Test fun continuingSpeechRetainsItsStartAndSnapshotsRemainImmutable() {
        val history = SpeechIntervals(600, 5000)
        val first = history.update(true, 100, 200)
        assertEquals(listOf(0L..7000L), history.update(true, 6900, 7000))
        assertEquals(listOf(0L..200L), first)
        assertEquals(listOf(0L..7100L), history.update(false, 7000, 7100))
        assertEquals(listOf(0L..7100L, 6600L..7300L), history.update(true, 7200, 7300))
    }
}
