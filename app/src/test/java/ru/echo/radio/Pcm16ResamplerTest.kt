package ru.echo.radio

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class Pcm16ResamplerTest {
    private fun tone(rate: Int, frequency: Int, count: Int): ByteArray = ByteArray(count * 2).apply {
        for (i in 0 until count) {
            val value = (16000 * sin(2 * PI * frequency * i / rate)).toInt()
            this[i * 2] = value.toByte(); this[i * 2 + 1] = (value shr 8).toByte()
        }
    }
    @Test fun packetBoundariesDoNotChangeSamples() {
        val input = tone(44100, 1000, 44100)
        val whole = Pcm16Resampler(44100).convert(input)
        val resampler = Pcm16Resampler(44100)
        val chunks = input.asList().chunked(4096).flatMap { resampler.convert(it.toByteArray()).asList() }.toFloatArray()
        assertArrayEquals(whole, chunks, 0.0001f)
        assertTrue(whole.size in 15980..16000)
    }
    @Test fun attenuatesAboveNyquistFrequencies() {
        fun rms(frequency: Int): Double {
            val output = Pcm16Resampler(48000).convert(tone(48000, frequency, 48000))
            return sqrt(output.drop(100).map { it.toDouble().pow(2) }.average())
        }
        assertTrue(rms(12000) < rms(1000) * 0.05)
    }
    @Test fun sixteenKilohertzNeedsNoResampling() {
        assertArrayEquals(floatArrayOf(0f, -1f), Pcm16Resampler(16000).convert(byteArrayOf(0,0,0,-128)), 0f)
    }
}
