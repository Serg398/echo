package ru.echo.radio

import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class SpeechGateTest {
    @Test fun noTimeoutAndOnlyUninterruptedSilenceAfterTwoSecondsCounts() {
        val startup = StartupSilence(1000)
        assertEquals(Long.MAX_VALUE, startup.update(0, 2499, false))
        assertEquals(Long.MAX_VALUE, startup.update(2499, 9000, true))
        assertEquals(Long.MAX_VALUE, startup.update(9000, 9499, false))
        assertEquals(Long.MAX_VALUE, startup.update(9500, 9999, false))
        assertEquals(10000L, startup.update(9999, 10001, false))
        assertEquals(10000L, startup.update(10001, 12000, true))
    }

    @Test fun confirmedSpeechCannotOpenStartupGateWithoutQuietPeriod() {
        val gate = SpeechGate()
        val input = ByteBuffer.wrap(ByteArray(16000) { 42 })
        val output = ByteBuffer.allocate(input.remaining())
        gate.process(input, output, 1000, 1, true,
            SpeechDetector.Activity(8000, listOf(0L..8000L), SpeechDetector.Availability.READY))
        assertTrue(output.array().all { it == 0.toByte() })
    }

    @Test fun startupDiscardsEvenConfirmedSpeechAndDoesNotReplayItAfterDelay() {
        val gate = SpeechGate()
        val speech = SpeechDetector.Activity(10000, listOf(0L..10000L), SpeechDetector.Availability.READY, startupReadyAt = 2500)
        repeat(2) {
            val input = ByteBuffer.allocate(7000).order(ByteOrder.LITTLE_ENDIAN)
            repeat(3500) { input.putShort(if (it < 2500) 3000 else 500) }
            input.flip()
            val output = ByteBuffer.allocate(7000)
            gate.process(input, output, 1000, 1, true, speech)
            output.flip()
            repeat(3300) { assertEquals(0, output.short.toInt()) }
            repeat(5) { assertTrue(output.short.toInt() in 0..500) }
            while (output.hasRemaining()) assertEquals(500, output.short.toInt())
            gate.reset()
        }
    }

    @Test fun coldDetectorPreparationDoesNotLeakNoiseAndDisablingStillWorks() {
        val gate = SpeechGate(waitForSilence = false)
        fun render(enabled: Boolean, activity: SpeechDetector.Activity): ByteBuffer {
            val input = ByteBuffer.allocate(2000).order(ByteOrder.LITTLE_ENDIAN)
            repeat(1000) { input.putShort(1000) }
            input.flip()
            return ByteBuffer.allocate(2000).order(ByteOrder.LITTLE_ENDIAN).also {
                gate.process(input, it, 1000, 1, enabled, activity)
                it.flip()
            }
        }
        repeat(3) {
            val output = render(true, SpeechDetector.Activity(availability = SpeechDetector.Availability.PREPARING))
            while (output.hasRemaining()) assertEquals(0, output.short.toInt())
        }
        val ready = render(true, SpeechDetector.Activity(5000, listOf(0L..5000L), SpeechDetector.Availability.READY))
        assertEquals(1000, ready.getShort(100).toInt())
        val disabled = render(false, SpeechDetector.Activity(availability = SpeechDetector.Availability.PREPARING))
        assertEquals(1000, disabled.getShort(100).toInt())
    }

    @Test fun lateSpeechDecisionPreservesQuietBeginning() {
        val gate = SpeechGate(waitForSilence = false)
        val rendered = java.io.ByteArrayOutputStream()
        for (start in 0 until 3200 step 20) {
            val input = ByteBuffer.allocate(40).order(ByteOrder.LITTLE_ENDIAN)
            repeat(20) { offset ->
                input.putShort(when (start + offset) {
                    in 1000..1199 -> 123.toShort() // Quiet initial consonant.
                    in 1200..1799 -> 1000.toShort()
                    else -> 77.toShort()
                })
            }
            input.flip()
            val output = ByteBuffer.allocate(40)
            val intervals = if (start >= 1500) listOf(900L..2000L) else emptyList()
            gate.process(input, output, 1000, 1, true,
                SpeechDetector.Activity((start + 20).toLong(), intervals, SpeechDetector.Availability.READY))
            rendered.write(output.array())
        }
        val output = ByteBuffer.wrap(rendered.toByteArray()).order(ByteOrder.LITTLE_ENDIAN)
        val delayFrames = gate.pendingBytes / 2
        for (frame in 1000..1199) assertEquals("Quiet speech frame $frame was cut", 123,
            output.getShort((frame + delayFrames) * 2).toInt())
        assertEquals("Confirmed non-speech must still be muted", 0, output.getShort((2200 + delayFrames) * 2).toInt())
    }

    @Test fun firstVadPacketDoesNotOpenGateDuringDecoderBurst() {
        val gate = SpeechGate(waitForSilence = false)
        val input = ByteBuffer.allocate(2400 * 2).order(ByteOrder.LITTLE_ENDIAN)
        repeat(2400) { input.putShort(1000) }
        input.flip()
        val output = ByteBuffer.allocate(input.remaining()).order(ByteOrder.LITTLE_ENDIAN)
        gate.process(input, output, 1000, 1, true, SpeechDetector.Activity(1400, emptyList(), SpeechDetector.Availability.READY))
        assertTrue(output.array().all { it == 0.toByte() })
        val next = ByteBuffer.allocate(400)
        input.rewind()
        input.limit(400)
        gate.process(input, next, 1000, 1, true,
            SpeechDetector.Activity(1750, listOf(1500L..1750L), SpeechDetector.Availability.READY))
        assertEquals(1000, next.getShort(398).toInt())
    }

    @Test fun repeatedTogglesKeepAllFramesAndConstantDelay() {
        val gate = SpeechGate(waitForSilence = false)
        val input = ByteBuffer.allocate(2000).order(ByteOrder.LITTLE_ENDIAN)
        repeat(1000) { input.putShort((it + 1).toShort()) }
        input.flip()
        val before = ByteBuffer.allocate(2000).order(ByteOrder.LITTLE_ENDIAN)
        gate.process(input, before, 1000, 1, true, SpeechDetector.Activity())
        val delayFrames = gate.pendingBytes / 2
        assertEquals(1000 - delayFrames, before.getShort(1998).toInt())
        val next = ByteBuffer.allocate(804).order(ByteOrder.LITTLE_ENDIAN)
        for (sample in 1001..1402) next.putShort(sample.toShort())
        next.flip()
        val after = ByteBuffer.allocate(next.remaining()).order(ByteOrder.LITTLE_ENDIAN)
        gate.process(next, after, 1000, 1, false, SpeechDetector.Activity())
        after.flip()
        assertEquals((1001 - delayFrames..1402 - delayFrames).toList(), List(after.remaining() / 2) { after.short.toInt() })
        assertEquals(delayFrames * 2, gate.pendingBytes)
        val resumed = ByteBuffer.allocate(804).order(ByteOrder.LITTLE_ENDIAN)
        for (sample in 1403..1804) resumed.putShort(sample.toShort())
        resumed.flip()
        val enabledAgain = ByteBuffer.allocate(resumed.remaining()).order(ByteOrder.LITTLE_ENDIAN)
        gate.process(resumed, enabledAgain, 1000, 1, true, SpeechDetector.Activity())
        enabledAgain.flip()
        assertEquals((1403 - delayFrames..1804 - delayFrames).toList(), List(enabledAgain.remaining() / 2) { enabledAgain.short.toInt() })
        assertEquals(delayFrames * 2, gate.pendingBytes)
    }

    @Test fun disablingGateDuringWarmupPreservesShortStereoInput() {
        val gate = SpeechGate(waitForSilence = false)
        val input = ByteBuffer.allocate(400).order(ByteOrder.LITTLE_ENDIAN)
        repeat(100) { input.putShort(1000); input.putShort(-1000) }
        input.flip()
        gate.process(input, ByteBuffer.allocate(400), 1000, 2, true, SpeechDetector.Activity())
        val after = ByteBuffer.allocate(gate.pendingBytes).order(ByteOrder.LITTLE_ENDIAN)
        gate.process(ByteBuffer.allocate(after.capacity()), after, 1000, 2, false, SpeechDetector.Activity())
        after.flip()
        repeat(gate.pendingBytes / 4 - 100) { assertEquals(0, after.short.toInt()); assertEquals(0, after.short.toInt()) }
        repeat(100) { assertEquals(1000, after.short.toInt()); assertEquals(-1000, after.short.toInt()) }
    }

    @Test fun silenceIsMutedAndSpeechPassesWithLookAheadAndSmoothEdges() {
        val input = ByteBuffer.allocate(1600 * 4).order(ByteOrder.LITTLE_ENDIAN)
        repeat(1600) { input.putShort(1000); input.putShort(-1000) }
        input.flip()
        val output = ByteBuffer.allocate(input.remaining()).order(ByteOrder.LITTLE_ENDIAN)
        val gate = SpeechGate(waitForSilence = false)
        gate.process(input, output, 1000, 2, true,
            SpeechDetector.Activity(2000, listOf(500L..700L), SpeechDetector.Availability.READY))
        output.flip()
        val frames = List(1600) { output.short.toInt() to output.short.toInt() }
        val delayFrames = gate.pendingBytes / 4
        assertTrue(frames.take(500 + delayFrames).all { it.first == 0 && it.second == 0 })
        assertTrue(frames.subList(505 + delayFrames, 701 + delayFrames).all { it.first == 1000 && it.second == -1000 })
        assertTrue(frames.drop(706 + delayFrames).all { it.first == 0 && it.second == 0 })
        assertTrue(frames[500 + delayFrames].first in 1..999)
    }

    @Test fun disabledGateIsBitExactAndUnavailableDetectorFailsOpen() {
        val bytes = byteArrayOf(12, 3, -4, 5, 9, 10, 11, 12)
        val output = ByteBuffer.allocate(bytes.size)
        SpeechGate(waitForSilence = false).process(ByteBuffer.wrap(bytes), output, 16000, 2, false, SpeechDetector.Activity())
        assertArrayEquals(bytes, output.array())
        val gate = SpeechGate(waitForSilence = false)
        val source = ByteBuffer.allocate(1000 * 2).order(ByteOrder.LITTLE_ENDIAN)
        repeat(1000) { source.putShort(1000) }
        source.flip()
        val audible = ByteBuffer.allocate(source.remaining()).order(ByteOrder.LITTLE_ENDIAN)
        gate.process(source, audible, 1000, 1, true, SpeechDetector.Activity())
        audible.flip()
        val delayFrames = gate.pendingBytes / 2
        repeat(delayFrames) { assertEquals(0, audible.short.toInt()) }
        repeat(1000 - delayFrames) { assertEquals(1000, audible.short.toInt()) }
    }
}
