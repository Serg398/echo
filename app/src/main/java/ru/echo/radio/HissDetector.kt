package ru.echo.radio

/** Steady broadband hiss can trigger Silero before it learns the background.
 * Check the last four 32 ms windows only when opening a new speech interval.
 */
internal class HissDetector {
    private val power = DoubleArray(4)
    private var energy = 0.0
    private var startupSamples = SpeechTiming.STARTUP_MUTE_MS * 16
    private var rejectedOnset = false
    private val crossings = IntArray(4)
    private var index = 0
    private var count = 0
    private var previous = 0f
    private var changes = 0

    fun accept(samples: FloatArray) {
        startupSamples = (startupSamples - samples.size).coerceAtLeast(0)
        for (sample in samples) {
            energy += sample * sample
            if ((sample < 0) != (previous < 0)) changes++
            previous = sample
            if (++count == 512) {
                power[index] = energy
                energy = 0.0
                crossings[index] = changes
                index = (index + 1) % crossings.size
                changes = 0
                count = 0
            }
        }
    }

    private val startupHiss: Boolean get() = crossings.count { it > 512 * 0.22 } >= 2
    private val steady: Boolean get() = crossings.sum() > 2048 * 0.22 &&
        power.max() < 4 * power.min()

    fun acceptsSpeech(candidate: Boolean, speaking: Boolean): Boolean {
        if (!candidate || speaking) {
            rejectedOnset = false
            return candidate
        }
        // Do not reopen the same rejected burst just because the startup window ended.
        rejectedOnset = (startupSamples > 0 || rejectedOnset) && startupHiss
        return !rejectedOnset && !steady
    }
}
