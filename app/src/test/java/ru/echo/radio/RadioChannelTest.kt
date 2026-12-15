package ru.echo.radio

import org.junit.Assert.*
import org.junit.Test

class RadioChannelTest {
    @Test fun acceptsPositiveDecimalFrequencyAndPreservesPrecision() {
        for (frequency in listOf("100.000", "27,135", "0.001", "100")) assertTrue(frequency, RadioChannel.validFrequency(frequency))
        val channel = RadioChannel("id", " Север ", " 145,500 ", " https://radio.example/live ").normalized()
        assertEquals("Север", channel.name)
        assertEquals("145.500", channel.frequency)
        assertEquals("https://radio.example/live", channel.url)
    }

    @Test fun rejectsEmptyNegativeAndAmbiguousFrequency() {
        for (frequency in listOf("", "0", "0.000", "-145", "1.2.3", "NaN", "1e3", "148 МГц")) {
            assertFalse(frequency, RadioChannel.validFrequency(frequency))
        }
    }
}
