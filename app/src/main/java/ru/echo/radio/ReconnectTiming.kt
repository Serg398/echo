package ru.echo.radio

internal object ReconnectTiming {
    const val DELAY_MS = 5_000L
    const val DEADLINE_KEY = "echo.reconnect_deadline"
    fun secondsRemaining(deadline: Long, now: Long): Long =
        if (deadline <= now) 0 else (deadline - now + 999) / 1000
}
