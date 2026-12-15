package ru.echo.radio

import org.junit.Assert.*
import org.junit.Test

class RadioChannelTest {
    @Test fun normalizesNameAndUrl() {
        val channel = RadioChannel("id", " Север ", " https://radio.example/live ").normalized()
        assertEquals("Север", channel.name)
        assertEquals("https://radio.example/live", channel.url)
    }

}
