package ru.echo.radio

/** Converts the audio sink's played timestamp into the original PCM frame seen by VAD. */
internal class SpeechPlaybackClock {
    private data class Mapping(val originUs: Long, val rate: Int,
        val delayStart: Long = Long.MAX_VALUE, val delayFrames: Long = 0)
    @Volatile private var mapping: Mapping? = null
    @Volatile private var playedUs: Long? = null

    fun reset() { mapping = null; playedUs = null }
    fun begin(originUs: Long, rate: Int) {
        playedUs = null
        mapping = Mapping(originUs, rate)
    }
    fun introduceDelay(startFrame: Long, frames: Long) {
        mapping = mapping?.copy(delayStart = startFrame, delayFrames = frames)
    }
    fun updatePosition(positionUs: Long) { playedUs = positionUs }

    fun sourceFrame(): Long? {
        val current = mapping ?: return null
        val position = playedUs ?: return null
        if (position < current.originUs) return null
        val outputFrame = (position - current.originUs) * current.rate / 1_000_000L
        if (outputFrame < current.delayStart) return outputFrame
        // Initial look-ahead output is silence, not a repeat of the preceding speech.
        if (outputFrame - current.delayStart < current.delayFrames) return null
        return outputFrame - current.delayFrames
    }
}
