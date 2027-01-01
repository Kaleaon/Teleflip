package com.teleflip.app.media

/**
 * Encodes raw microphone amplitude samples into Telegram's 5-bit LSB-first
 * bitpacked waveform format used by `TdApi.InputVoiceNote` and MTProto
 * `documentAttributeAudio`.
 */
object VoiceWaveformEncoder {
    const val MAX_BARS = 100
    const val MAX_LEVEL = 31
    private const val BITS_PER_SAMPLE = 5
    private const val SAMPLE_MASK = 0x1F
    private const val BYTE_MASK = 0xFF
    private const val BITS_PER_BYTE = 8
    private const val SPILL_SHIFT_THRESHOLD = BITS_PER_BYTE - BITS_PER_SAMPLE

    fun encode(samples: List<Int>): ByteArray {
        if (samples.isEmpty()) return byteArrayOf()
        return encodeResampled(resample(samples))
    }

    fun encode(
        samples: IntArray,
        count: Int = samples.size,
    ): ByteArray {
        val effectiveCount = count.coerceAtMost(samples.size)
        if (effectiveCount <= 0) return byteArrayOf()
        return encodeResampled(resample(samples, effectiveCount))
    }

    private fun encodeResampled(resampled: IntArray): ByteArray {
        val peak = resampled.maxOrNull() ?: 0
        val byteCount = (resampled.size * BITS_PER_SAMPLE + BITS_PER_BYTE - 1) / BITS_PER_BYTE
        val output = ByteArray(byteCount)
        if (peak <= 0) return output

        for (i in resampled.indices) {
            val normalized =
                ((resampled[i].toLong() * MAX_LEVEL + peak / 2) / peak)
                    .toInt()
                    .coerceIn(0, MAX_LEVEL)
            writeFiveBitSample(output, i, normalized)
        }
        return output
    }

    private fun resample(samples: List<Int>): IntArray {
        val count = samples.size
        if (count <= MAX_BARS) {
            return IntArray(count) { index -> samples[index].coerceAtLeast(0) }
        }
        return IntArray(MAX_BARS) { bar ->
            val start = (bar.toLong() * count / MAX_BARS).toInt()
            val end =
                (((bar + 1).toLong() * count) / MAX_BARS)
                    .toInt()
                    .coerceAtLeast(start + 1)
                    .coerceAtMost(count)
            var bucketPeak = 0
            for (idx in start until end) {
                val value = samples[idx].coerceAtLeast(0)
                if (value > bucketPeak) {
                    bucketPeak = value
                }
            }
            bucketPeak
        }
    }

    private fun resample(
        samples: IntArray,
        count: Int,
    ): IntArray {
        if (count <= MAX_BARS) {
            return IntArray(count) { index -> samples[index].coerceAtLeast(0) }
        }
        return IntArray(MAX_BARS) { bar ->
            val start = (bar.toLong() * count / MAX_BARS).toInt()
            val end =
                (((bar + 1).toLong() * count) / MAX_BARS)
                    .toInt()
                    .coerceAtLeast(start + 1)
                    .coerceAtMost(count)
            var bucketPeak = 0
            for (idx in start until end) {
                val value = samples[idx].coerceAtLeast(0)
                if (value > bucketPeak) {
                    bucketPeak = value
                }
            }
            bucketPeak
        }
    }

    private fun writeFiveBitSample(
        output: ByteArray,
        index: Int,
        value: Int,
    ) {
        val bits = value and SAMPLE_MASK
        val bitOffset = index * BITS_PER_SAMPLE
        val byteIndex = bitOffset / BITS_PER_BYTE
        val bitShift = bitOffset % BITS_PER_BYTE
        output[byteIndex] = (output[byteIndex].toInt() or ((bits shl bitShift) and BYTE_MASK)).toByte()
        if (bitShift > SPILL_SHIFT_THRESHOLD) {
            output[byteIndex + 1] =
                (output[byteIndex + 1].toInt() or (bits ushr (BITS_PER_BYTE - bitShift))).toByte()
        }
    }
}
