package ru.echo.radio

import org.junit.Assert.assertEquals
import org.junit.Test

class ReconnectTimingTest {
    @Test fun retryDelayIsAlwaysFiveSeconds() {
        assertEquals(5000L, ReconnectTiming.DELAY_MS)
    }
    @Test fun countdownRoundsUpAndDoesNotGoNegative() {
        assertEquals(5L, ReconnectTiming.secondsRemaining(6000, 1000))
        assertEquals(5L, ReconnectTiming.secondsRemaining(6000, 1001))
        assertEquals(4L, ReconnectTiming.secondsRemaining(6000, 2000))
        assertEquals(1L, ReconnectTiming.secondsRemaining(6000, 5999))
        assertEquals(0L, ReconnectTiming.secondsRemaining(6000, 6000))
        assertEquals(0L, ReconnectTiming.secondsRemaining(6000, 9000))
    }
}
