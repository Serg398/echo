package ru.echo.radio

import org.junit.Assert.*
import org.junit.Test

class SpeechPlaybackClockTest {
    @Test fun preparedAudioDoesNotAdvancePlayback() {
        val clock = SpeechPlaybackClock()
        clock.begin(9_000_000, 16000)
        clock.introduceDelay(0, 12800)
        assertNull(clock.sourceFrame())
        clock.updatePosition(9_500_000)
        assertNull(clock.sourceFrame())
        clock.updatePosition(10_000_000)
        assertEquals(3200L, clock.sourceFrame())
    }

    @Test fun undelayedAudioUsesTheSinkTimestampOrigin() {
        val clock = SpeechPlaybackClock()
        clock.begin(1_000_000_000_000, 48000)
        clock.updatePosition(1_000_000_250_000)
        assertEquals(12000L, clock.sourceFrame())
    }

    @Test fun enablingGateMidStreamDoesNotReplayPastSpeechDuringInitialSilence() {
        val clock = SpeechPlaybackClock()
        clock.begin(0, 1000)
        clock.introduceDelay(2000, 800)
        clock.updatePosition(1_999_000)
        assertEquals(1999L, clock.sourceFrame())
        clock.updatePosition(2_000_000)
        assertNull(clock.sourceFrame())
        clock.updatePosition(2_799_000)
        assertNull(clock.sourceFrame())
        clock.updatePosition(2_800_000)
        assertEquals(2000L, clock.sourceFrame())
        clock.updatePosition(4_000_000)
        assertEquals(3200L, clock.sourceFrame())
    }

    @Test fun discontinuityRejectsOldPositionsUntilNewAudioIsMapped() {
        val clock = SpeechPlaybackClock()
        clock.begin(0, 16000)
        clock.updatePosition(1_000_000)
        clock.reset()
        clock.updatePosition(1_200_000)
        assertNull(clock.sourceFrame())
        clock.begin(5_000_000, 16000)
        assertNull(clock.sourceFrame())
        clock.updatePosition(1_300_000)
        assertNull(clock.sourceFrame())
        clock.updatePosition(5_100_000)
        assertEquals(1600L, clock.sourceFrame())
    }
}
