package ru.echo.radio

/** Steady broadband hiss can trigger Silero before it learns the background.
 * Check the last four 32 ms windows only when opening a new speech interval.
 */
internal class HissDetector {
    private val power = DoubleArray(4)
    private val crossings = IntArray(4)
    private var index = 0
    private var count = 0
    private var previous = 0f
    private var energy = 0.0
    private var changes = 0

    fun accept(samples: FloatArray) {
        for (sample in samples) {
            energy += sample * sample
            if ((sample < 0) != (previous < 0)) changes++
            previous = sample
            if (++count == 512) {
                power[index] = energy
                crossings[index] = changes
                index = (index + 1) % power.size
                energy = 0.0
                changes = 0
                count = 0
            }
        }
    }

    // Frequent sign changes and less than 6 dB variation across the window.
    val steady: Boolean get() = crossings.sum() > 2048 * 0.22 &&
        power.max() < 4 * power.min()
}
