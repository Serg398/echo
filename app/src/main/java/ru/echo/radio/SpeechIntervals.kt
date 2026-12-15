package ru.echo.radio

/** Worker-owned speech history with an explicit lead-in and bounded retention. */
internal class SpeechIntervals(private val leadInFrames: Long, private val retentionFrames: Long,
    private val confirmationFrames: Long = 0) {
    private val completed = mutableListOf<LongRange>()
    private var start: Long? = null

    fun update(detected: Boolean, packetStart: Long, packetEnd: Long): List<LongRange> {
        if (detected && start == null) start = maxOf(0L, packetStart - leadInFrames)
        if (!detected) {
            start?.let {
                // Backdate only confirmed ends. The look-ahead still holds this audio.
                val end = if (confirmationFrames == 0L) packetEnd else packetStart - confirmationFrames
                completed.add(it..maxOf(it, end))
            }
            start = null
        }
        completed.removeAll { it.last < packetEnd - retentionFrames }
        return completed.toList() + listOfNotNull(start?.let { it..packetEnd })
    }
}
