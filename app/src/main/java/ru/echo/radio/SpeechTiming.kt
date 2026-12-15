package ru.echo.radio

/** The gate must wait at least as far ahead as the detector can revise a speech boundary. */
internal object SpeechTiming {
    const val PRE_ROLL_MS = 600
    const val LOOK_AHEAD_MS = 800

    fun preRollFrames(rate: Int): Long = rate * PRE_ROLL_MS / 1000L
}
