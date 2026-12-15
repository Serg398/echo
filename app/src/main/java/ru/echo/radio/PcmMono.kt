package ru.echo.radio

/** Signed 16-bit little-endian PCM, averaged across channels without overflow. */
internal object PcmMono {
    fun convert(input: ByteArray, channels: Int): ByteArray {
        require(channels > 0)
        if (channels == 1) return input
        val frames = input.size / (channels * 2)
        val output = ByteArray(frames * 2)
        var offset = 0
        for (frame in 0 until frames) {
            var sum = 0L
            repeat(channels) {
                sum += ((input[offset].toInt() and 255) or (input[offset + 1].toInt() shl 8)).toShort()
                offset += 2
            }
            val value = (sum / channels).toInt()
            output[frame * 2] = value.toByte()
            output[frame * 2 + 1] = (value shr 8).toByte()
        }
        return output
    }
}
