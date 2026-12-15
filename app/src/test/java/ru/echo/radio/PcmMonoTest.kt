package ru.echo.radio

import org.junit.Assert.assertArrayEquals
import org.junit.Test

class PcmMonoTest {
    @Test fun monoIsUnchanged() {
        val pcm = byteArrayOf(0, 0, -1, 127, 0, -128)
        assertArrayEquals(floatArrayOf(0f, 32767 / 32768f, -1f), Pcm16Resampler(16000).convert(pcm), 0f)
    }

    @Test fun stereoAveragesSignedSamplesWithoutClipping() {
        // [32767,32767], [-32768,-32768], [1000,-1000], [-1000,0]
        val pcm = byteArrayOf(-1,127,-1,127, 0,-128,0,-128, -24,3,24,-4, 24,-4,0,0)
        assertArrayEquals(floatArrayOf(32767 / 32768f, -1f, 0f, -500 / 32768f),
            Pcm16Resampler(16000).convert(pcm, 2), 0f)
    }

    @Test fun incompleteFrameIsIgnored() {
        assertArrayEquals(floatArrayOf(0f), Pcm16Resampler(16000).convert(byteArrayOf(0,0,0,0,42), 2), 0f)
    }
}
