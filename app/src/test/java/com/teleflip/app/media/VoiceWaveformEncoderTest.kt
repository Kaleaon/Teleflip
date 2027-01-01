package com.teleflip.app.media

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceWaveformEncoderTest {
    @Test
    fun encode_emptyInput_returnsEmptyByteArray() {
        assertEquals(0, VoiceWaveformEncoder.encode(emptyList()).size)
    }

    @Test
    fun encode_allSilence_emitsAllZeroSamplesWithoutDivisionByZero() {
        val samples = List(8) { 0 }
        val encoded = VoiceWaveformEncoder.encode(samples)
        assertEquals(5, encoded.size)
        assertArrayEquals(ByteArray(5), encoded)
        assertEquals(List(8) { 0 }, decodeFiveBit(encoded, 8))
    }

    @Test
    fun encode_negativeValuesClampedToZero() {
        val encoded = VoiceWaveformEncoder.encode(listOf(-100, 0, -5, 1000))
        assertEquals(3, encoded.size)
        assertEquals(listOf(0, 0, 0, 31), decodeFiveBit(encoded, 4))
    }

    @Test
    fun encode_peakNormalization_mapsPeakTo31AndScalesIntermediateValues() {
        val samples = listOf(0, 500, 1000, 2000)
        val encoded = VoiceWaveformEncoder.encode(samples)
        assertEquals((4 * 5 + 7) / 8, encoded.size)
        assertEquals(listOf(0, 8, 16, 31), decodeFiveBit(encoded, 4))
    }

    @Test
    fun encode_shortRecordings_preserveExactSampleCountAndBitpackedSize() {
        val single = VoiceWaveformEncoder.encode(listOf(12345))
        assertEquals(1, single.size)
        assertEquals(listOf(31), decodeFiveBit(single, 1))

        val three = VoiceWaveformEncoder.encode(listOf(100, 50, 0))
        assertEquals(2, three.size)
        assertEquals(listOf(31, 16, 0), decodeFiveBit(three, 3))
    }

    @Test
    fun encode_bitpacksFiveBitValuesLsbFirst() {
        // 8 samples * 5 bits = 40 bits = 5 bytes exact
        // Expected normalized levels: [31, 0, 16, 15, 1, 31, 8, 4]
        val samples = listOf(3100, 0, 1600, 1500, 100, 3100, 800, 400)
        val encoded = VoiceWaveformEncoder.encode(samples)
        assertEquals(5, encoded.size)

        // Verify exact LSB-first byte layout:
        // byte 0: s0(31=11111) in bits 0..4, s1(0=00000) low 3 bits in bits 5..7 -> 0b000_11111 = 0x1F
        // byte 1: s1 high 2 bits (00) in bits 0..1, s2(16=10000) in bits 2..6, s3(15=01111) bit 0 (1) in bit 7 -> 0b1_10000_00 = 0xC0
        // byte 2: s3 bits 1..4 (0111) in bits 0..3, s4(1=00001) bits 0..3 (0001) in bits 4..7 -> 0b0001_0111 = 0x17
        // byte 3: s4 bit 4 (0) in bit 0, s5(31=11111) in bits 1..5, s6(8=01000) bits 0..1 (00) in bits 6..7 -> 0b00_11111_0 = 0x3E
        // byte 4: s6 bits 2..4 (010) in bits 0..2, s7(4=00100) in bits 3..7 -> 0b00100_010 = 0x22
        assertArrayEquals(
            byteArrayOf(0x1F, 0xC0.toByte(), 0x17, 0x3E, 0x22),
            encoded,
        )
        assertEquals(listOf(31, 0, 16, 15, 1, 31, 8, 4), decodeFiveBit(encoded, 8))
    }

    @Test
    fun encode_downsamplesAbove100SamplesTo100BarsPreservingPeaksAndPauses() {
        val samples =
            List(250) { idx ->
                when {
                    idx in 25..49 -> 20_000
                    idx in 125..149 -> 10_000
                    else -> 0
                }
            }
        val encoded = VoiceWaveformEncoder.encode(samples)
        assertEquals((VoiceWaveformEncoder.MAX_BARS * 5 + 7) / 8, encoded.size)
        assertEquals(63, encoded.size)

        val decoded = decodeFiveBit(encoded, VoiceWaveformEncoder.MAX_BARS)
        assertEquals(100, decoded.size)
        // Bucket 0..9 corresponds to samples 0..24 -> silence
        assertTrue("Leading pause should stay 0", decoded.subList(0, 10).all { it == 0 })
        // Bucket 10..19 corresponds to samples 25..49 -> peak 31
        assertTrue("First speech burst should reach peak 31", decoded.subList(10, 20).all { it == 31 })
        // Bucket 20..49 corresponds to samples 50..124 -> silence
        assertTrue("Middle pause should stay 0", decoded.subList(20, 50).all { it == 0 })
        // Bucket 50..59 corresponds to samples 125..149 -> half peak (~16)
        assertTrue("Second burst should scale near half peak", decoded.subList(50, 60).all { it == 16 })
        // Bucket 60..99 corresponds to samples 150..249 -> silence
        assertTrue("Trailing pause should stay 0", decoded.subList(60, 100).all { it == 0 })
    }

    @Test
    fun encodeIntArray_matchesListOverloadAcrossEmptyShortAndDownsampledInputs() {
        val inputs =
            listOf(
                emptyList(),
                listOf(0, 0, 0, 0, 0, 0, 0, 0),
                listOf(-100, 0, -5, 1000),
                listOf(12345),
                listOf(3100, 0, 1600, 1500, 100, 3100, 800, 400),
                List(100) { idx -> (idx * 300) % 25_000 },
                List(250) { idx ->
                    when {
                        idx in 25..49 -> 20_000
                        idx in 125..149 -> 10_000
                        else -> 0
                    }
                },
            )
        for (list in inputs) {
            val array = list.toIntArray()
            assertArrayEquals(
                "IntArray overload must match List<Int> overload for size=${list.size}",
                VoiceWaveformEncoder.encode(list),
                VoiceWaveformEncoder.encode(array),
            )
        }
    }

    @Test
    fun encodeIntArray_respectsExplicitCountAndDoesNotMutateInput() {
        val buffer = intArrayOf(-50, 500, 1_000, 2_000, 30_000, 30_000)
        val snapshot = buffer.copyOf()

        val encoded = VoiceWaveformEncoder.encode(buffer, count = 4)

        assertArrayEquals("Input IntArray must not be mutated", snapshot, buffer)
        assertArrayEquals(
            VoiceWaveformEncoder.encode(listOf(-50, 500, 1_000, 2_000)),
            encoded,
        )
        assertEquals(0, VoiceWaveformEncoder.encode(buffer, count = 0).size)
        assertEquals(0, VoiceWaveformEncoder.encode(buffer, count = -3).size)
        assertArrayEquals(
            VoiceWaveformEncoder.encode(buffer.toList()),
            VoiceWaveformEncoder.encode(buffer, count = buffer.size + 10),
        )
    }

    private fun decodeFiveBit(
        bytes: ByteArray,
        sampleCount: Int,
    ): List<Int> {
        val result = ArrayList<Int>(sampleCount)
        for (i in 0 until sampleCount) {
            val bitOffset = i * 5
            val byteIndex = bitOffset / 8
            val bitShift = bitOffset % 8
            var value = (bytes[byteIndex].toInt() and 0xFF) ushr bitShift
            if (bitShift > 3) {
                value = value or ((bytes[byteIndex + 1].toInt() and 0xFF) shl (8 - bitShift))
            }
            result.add(value and 0x1F)
        }
        return result
    }
}
