package ru.echo.radio

/** Converts the audio sink's played timestamp into the original PCM frame seen by VAD. */
internal class SpeechPlaybackClock {
    private data class Mapping(val originUs: Long, val rate: Int,
        val delayStart: Long = Long.MAX_VALUE, val delayFrames: Long = 0, val mutedFrames: Long = 0)
    @Volatile private var mapping: Mapping? = null
    @Volatile private var playedUs: Long? = null

    fun reset() { mapping = null; playedUs = null }
    fun begin(originUs: Long, rate: Int) {
        playedUs = null
        mapping = Mapping(originUs, rate)
    }
    fun introduceDelay(startFrame: Long, frames: Long, mutedFrames: Long = 0) {
        mapping = mapping?.copy(delayStart = startFrame, delayFrames = frames, mutedFrames = mutedFrames)
    }
    fun updatePosition(positionUs: Long) { playedUs = positionUs }
    fun updateMutedFrames(frames: Long) {
        val current = mapping ?: return
        if (current.mutedFrames != frames) mapping = current.copy(mutedFrames = frames)
    }

    fun sourceFrame(squelchEnabled: Boolean = true): Long? {
        val current = mapping ?: return null
        val position = playedUs ?: return null
        if (position < current.originUs) return null
        val outputFrame = (position - current.originUs) * current.rate / 1_000_000L
        if (outputFrame < current.delayStart) return outputFrame
        // Initial look-ahead output is silence, not a repeat of the preceding speech.
        if (outputFrame - current.delayStart < current.delayFrames) return null
        val source = outputFrame - current.delayFrames
        return if (squelchEnabled && source < current.mutedFrames) null else source
    }
}
