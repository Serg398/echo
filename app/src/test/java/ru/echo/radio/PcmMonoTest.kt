package ru.echo.radio

import org.junit.Assert.assertArrayEquals
import org.junit.Test

class PcmMonoTest {
    @Test fun monoIsUnchanged() {
        val pcm = byteArrayOf(0, 0, -1, 127, 0, -128)
        assertArrayEquals(pcm, PcmMono.convert(pcm, 1))
    }

    @Test fun stereoAveragesSignedSamplesWithoutClipping() {
        // [32767,32767], [-32768,-32768], [1000,-1000], [-1000,0]
        val pcm = byteArrayOf(-1,127,-1,127, 0,-128,0,-128, -24,3,24,-4, 24,-4,0,0)
        assertArrayEquals(byteArrayOf(-1,127, 0,-128, 0,0, 12,-2), PcmMono.convert(pcm, 2))
    }

    @Test fun incompleteFrameIsIgnored() {
        assertArrayEquals(byteArrayOf(0, 0), PcmMono.convert(byteArrayOf(0,0,0,0,42), 2))
    }
}
