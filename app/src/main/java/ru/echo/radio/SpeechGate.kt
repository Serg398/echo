package ru.echo.radio

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Bounded look-ahead keeps the speech pre-roll until the VAD decision is final. */
internal class SpeechGate(private val waitForSilence: Boolean = true) {
    var mutedFrames = 0L
        private set
    private var delay = ShortArray(0)
    private var cursor = 0
    private var frames = 0L
    private var gain = 0f
    private var passingSpeech = false
    val pendingBytes get() = delay.size * 2

    fun reset() { delay = ShortArray(0); cursor = 0; frames = 0; gain = 0f; passingSpeech = false; mutedFrames = 0 }

    fun process(input: ByteBuffer, output: ByteBuffer, rate: Int, channels: Int,
        enabled: Boolean, activity: SpeechDetector.Activity) {
        output.order(ByteOrder.LITTLE_ENDIAN)
        if (frames == 0L && enabled && waitForSilence) mutedFrames = Long.MAX_VALUE
        if (mutedFrames == Long.MAX_VALUE) {
            if (!enabled) mutedFrames = 0
            else if (activity.availability == SpeechDetector.Availability.READY)
                mutedFrames = activity.startupReadyAt
        }
        if (!enabled && delay.isEmpty()) {
            frames += input.remaining() / (channels * 2)
            output.put(input)
            return
        }
        val source = input.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        val delayFrames = rate * SpeechTiming.LOOK_AHEAD_MS / 1000
        if (delay.size != delayFrames * channels) {
            delay = ShortArray(delayFrames * channels); cursor = 0; gain = 0f
        }
        // Once activated, keep the fixed delay until flush/EOS. Discarding it loses audio;
        // draining and rebuilding it on each toggle would accumulate latency and silence.
        val ramp = 1f / (rate * 0.005f)
        // Intervals are chronological and the delayed frame only moves forward.
        val ranges = activity.intervals
        var index = 0
        while (source.remaining() >= channels * 2) {
            val delayedFrame = frames - delayFrames
            while (index < ranges.size && ranges[index].last < delayedFrame) index++
            // A decoder burst can outrun VAD. Lag alone must never open a closed gate.
            passingSpeech = when (activity.availability) {
                SpeechDetector.Availability.PREPARING -> false
                SpeechDetector.Availability.UNAVAILABLE -> false
                SpeechDetector.Availability.READY -> {
                    (index < ranges.size && delayedFrame >= ranges[index].first) ||
                        (passingSpeech && delayedFrame >= activity.through)
                }
            }
            // Discard startup audio on the delayed timeline, even on a false VAD positive.
            val open = !enabled || ((mutedFrames == 0L || delayedFrame >= mutedFrames) &&
                (activity.availability == SpeechDetector.Availability.UNAVAILABLE || passingSpeech))
            val target = if (open) 1f else 0f
            gain = if (target > gain) minOf(target, gain + ramp) else maxOf(target, gain - ramp)
            repeat(channels) {
                val old = delay[cursor]
                delay[cursor] = source.short
                output.putShort((old * gain).toInt().toShort())
                cursor = (cursor + 1) % delay.size
            }
            frames++
        }
        input.position(input.limit())
    }
}
