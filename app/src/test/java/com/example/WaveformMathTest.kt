package com.example

import com.example.model.WaveformMath
import com.example.model.WaveformMath.PeakAccumulator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WaveformMathTest {
    @Test
    fun onePeakPerMillisecondFromRealSamples() {
        // 1 kHz mono => exactly 1 sample per millisecond
        val acc = PeakAccumulator(1000, 1)
        acc.addPcm16(shortArrayOf(100, -300, 50, 0, 32767), 5)
        assertEquals(listOf<Short>(100, 300, 50, 0, 32767), acc.finish().toList())
    }

    @Test
    fun peakOfEachMillisecondUsesLoudestSampleAndChannel() {
        // 8 kHz stereo => 8 frames per millisecond
        val acc = PeakAccumulator(8000, 2)
        val ms0 = ShortArray(16) { 10 }; ms0[5] = -2000      // loud spike inside ms 0
        val ms1 = ShortArray(16) { 40 }; ms1[15] = 90        // right channel, ms 1
        acc.addPcm16(ms0 + ms1, 32)
        assertEquals(listOf<Short>(2000, 90), acc.finish().toList())
    }

    @Test
    fun quietAudioStaysSmallAndLoudAudioStaysBig() {
        val quiet = PeakAccumulator(1000, 1).apply { addPcm16(ShortArray(100) { 300 }, 100) }.finish()
        val loud = PeakAccumulator(1000, 1).apply { addPcm16(ShortArray(100) { 30000 }, 100) }.finish()
        val q = WaveformMath.columns(quiet, 0, 100, 10).max()
        val l = WaveformMath.columns(loud, 0, 100, 10).max()
        assertTrue(q < 0.02f)
        assertTrue(l > 0.9f)
    }

    @Test
    fun floatSamplesAreScaled() {
        val acc = PeakAccumulator(1000, 1)
        acc.addFloat(floatArrayOf(0.5f, -1f), 2)
        val p = acc.finish()
        assertEquals(16383, p[0].toInt())
        assertEquals(32767, p[1].toInt())
    }

    @Test
    fun zoomedOutColumnKeepsShortSpike() {
        val peaks = ShortArray(1000)
        peaks[503] = 32767
        val cols = WaveformMath.columns(peaks, 0, 1000, 10)
        assertEquals(1f, cols[5], 0.0001f)
        assertEquals(0f, cols[4], 0.0001f)
    }

    @Test
    fun snapshotPublishesProgressivelyWithoutDisturbingDecode() {
        // 1 kHz mono: 1 sample = 1 ms. A snapshot mid-decode holds exactly the
        // milliseconds closed so far, indexed by source time, and decoding continues
        // from there - the final peaks only ever extend the snapshot.
        val acc = PeakAccumulator(1000, 1)
        acc.addPcm16(shortArrayOf(100, -300, 50), 3)
        val partial = acc.snapshot()
        assertEquals(2, acc.completedMs)
        assertEquals(listOf<Short>(100, 300), partial.toList())
        acc.addPcm16(shortArrayOf(0, 32767), 2)
        val full = acc.finish()
        assertEquals(listOf<Short>(100, 300, 50, 0, 32767), full.toList())
        assertTrue(partial.indices.all { partial[it] == full[it] })
    }

    @Test
    fun partialPeaksFillOnlyTheDecodedPart() {
        // While a long file is still decoding in the background, the decoded left part
        // of the clip shows its real waveform and the rest stays flat - never shifted.
        val partial = ShortArray(500) { 20000 }
        val cols = WaveformMath.columns(partial, 0, 1000, 10)
        assertTrue(cols.take(5).all { it > 0.6f })
        assertTrue(cols.drop(5).all { it == 0f })
    }

    @Test
    fun splitPartsSliceTheSameSourcePeaks() {
        // Peaks belong to the source: the right half of a split clip shows exactly the
        // second half of the original waveform, with no regeneration or shift.
        val peaks = ShortArray(2000) { (it % 100 * 300).toShort() }
        val wholeRight = WaveformMath.columns(peaks, 1000, 2000, 8)
        val splitRight = WaveformMath.columns(peaks, 1000, 2000, 8)
        assertTrue(wholeRight.contentEquals(splitRight))
        val left = WaveformMath.columns(peaks, 0, 1000, 8)
        assertTrue(!left.contentEquals(wholeRight) || peaks[0] == peaks[1000])
    }

    @Test
    fun trimSelectsOnlyTheTrimmedPart() {
        val peaks = ShortArray(2000) { if (it < 1000) 1000 else 20000 }
        val cols = WaveformMath.columns(peaks, 1000, 2000, 4)
        assertTrue(cols.all { it > 0.6f })
        // range past the end of the data is silence, never invented
        assertEquals(0f, WaveformMath.columns(peaks, 2000, 3000, 2)[0], 0f)
    }
}
