package ru.echo.radio

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Bounded look-ahead keeps the speech pre-roll until the VAD decision is final. */
internal class SpeechGate {
    private var delay = ShortArray(0)
    private var cursor = 0
    private var frames = 0L
    private var gain = 0f
    private var passingSpeech = false
    val pendingBytes get() = delay.size * 2

    fun reset() { delay = ShortArray(0); cursor = 0; frames = 0; gain = 0f; passingSpeech = false }

    fun process(input: ByteBuffer, output: ByteBuffer, rate: Int, channels: Int,
        enabled: Boolean, activity: SpeechDetector.Activity) {
        val source = input.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        output.order(ByteOrder.LITTLE_ENDIAN)
        if (!enabled && delay.isEmpty()) {
            output.put(input)
            frames += source.remaining() / (channels * 2)
            return
        }
        val delayFrames = rate * SpeechTiming.LOOK_AHEAD_MS / 1000
        if (delay.size != delayFrames * channels) {
            delay = ShortArray(delayFrames * channels); cursor = 0; gain = 0f
        }
        // Once activated, keep the fixed delay until flush/EOS. Discarding it loses audio;
        // draining and rebuilding it on each toggle would accumulate latency and silence.
        val ramp = 1f / (rate * 0.005f)
        while (source.remaining() >= channels * 2) {
            val delayedFrame = frames - delayFrames
            // A decoder burst can outrun VAD. Lag alone must never open a closed gate.
            passingSpeech = when (activity.availability) {
                SpeechDetector.Availability.PREPARING -> false
                SpeechDetector.Availability.UNAVAILABLE -> false
                SpeechDetector.Availability.READY -> {
                    activity.intervals.any { delayedFrame in it } ||
                        (passingSpeech && delayedFrame >= activity.through)
                }
            }
            val open = !enabled || activity.availability == SpeechDetector.Availability.UNAVAILABLE || passingSpeech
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
