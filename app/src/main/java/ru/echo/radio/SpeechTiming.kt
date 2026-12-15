package ru.echo.radio

/** The gate must wait at least as far ahead as the detector can revise a speech boundary. */
internal object SpeechTiming {
    const val VAD_SILENCE_MS = 350
    const val SPEECH_TAIL_MS = 0
    const val PRE_ROLL_MS = 600
    const val LOOK_AHEAD_MS = 800
    const val STARTUP_MUTE_MS = 2000
    const val STARTUP_QUIET_MS = 500

    fun preRollFrames(rate: Int): Long = rate * PRE_ROLL_MS / 1000L
}

/** Only consecutive frames actually examined by Silero count towards startup silence. */
internal class StartupSilence(rate: Int) {
    private val earliest = rate.toLong() * SpeechTiming.STARTUP_MUTE_MS / 1000
    private val required = rate.toLong() * SpeechTiming.STARTUP_QUIET_MS / 1000
    private var quietStart = earliest
    private var previousEnd = 0L
    private var readyAt = Long.MAX_VALUE

    fun update(start: Long, end: Long, speech: Boolean): Long {
        if (readyAt != Long.MAX_VALUE) return readyAt
        if (start != previousEnd) quietStart = maxOf(earliest, start)
        previousEnd = end
        if (speech) quietStart = maxOf(earliest, end)
        if (end - quietStart >= required) readyAt = quietStart + required
        return readyAt
    }
}
