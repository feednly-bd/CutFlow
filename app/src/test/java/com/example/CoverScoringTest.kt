package com.example

import com.example.model.CoverCandidate
import com.example.model.coverCandidates
import com.example.model.coverCandidatesInRange
import com.example.model.coverFrameScore
import com.example.model.pickNextBestCover
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Long-press cover analysis: candidate moments spread over the whole timeline, the
 * clearest frame wins, and every long-press picks a NEW best (never the same moment
 * twice in a row; the cycle restarts when all candidates have been used).
 */
class CoverScoringTest {

    private fun argb(r: Int, g: Int, b: Int): Int =
        (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    private fun sharpColourful(width: Int = 64, height: Int = 64): IntArray =
        IntArray(width * height) { i ->
            val x = i % width
            val y = i / width
            if ((x / 4 + y / 4) % 2 == 0) argb(220, 90, 40) else argb(40, 140, 220)
        }

    private fun blurryColourful(width: Int = 64, height: Int = 64): IntArray =
        IntArray(width * height) { i ->
            val x = i % width
            val y = i / width
            if ((x / 32 + y / 32) % 2 == 0) argb(220, 90, 40) else argb(40, 140, 220)
        }

    @Test
    fun sharpColourfulFrameBeatsBlurryAndFlatFrames() {
        val sharp = coverFrameScore(sharpColourful(), 64, 64)
        val blurry = coverFrameScore(blurryColourful(), 64, 64)
        val flatGrey = coverFrameScore(IntArray(64 * 64) { argb(128, 128, 128) }, 64, 64)
        val black = coverFrameScore(IntArray(64 * 64) { argb(0, 0, 0) }, 64, 64)
        assertTrue("sharp $sharp should beat blurry $blurry", sharp > blurry)
        assertTrue("blurry $blurry should beat flat $flatGrey", blurry > flatGrey)
        assertTrue("black frame scores near zero, was $black", black < 0.2)
    }

    @Test
    fun candidatesCoverEveryClipProportionally() {
        val candidates = coverCandidates(listOf(20_000L, 2_000L), maxCandidates = 36)
        assertTrue(candidates.size <= 36)
        assertTrue(candidates.any { it.clipIndex == 0 })
        assertTrue(candidates.any { it.clipIndex == 1 })
        assertTrue(
            candidates.count { it.clipIndex == 0 } > candidates.count { it.clipIndex == 1 }
        )
        assertEquals(emptyList<Any>(), coverCandidates(emptyList()))
    }

    @Test
    fun precutRangeLimitsAnalysisToChosenMinute() {
        // Two 2-minute clips; choose 2:30–3:30 (the second clip's 30s–90s).
        val candidates = coverCandidatesInRange(
            listOf(120_000L, 120_000L), rangeStartMs = 150_000L, rangeEndMs = 210_000L
        )
        assertTrue(candidates.isNotEmpty())
        assertTrue(candidates.all { it.clipIndex == 1 })
        assertTrue(candidates.all { it.offsetMs in 30_000L..90_000L })
        // A longer choice is clamped to one minute.
        val clamped = coverCandidatesInRange(
            listOf(300_000L), rangeStartMs = 0L, rangeEndMs = 300_000L
        )
        assertTrue(clamped.all { it.offsetMs <= 60_000L })
    }

    @Test
    fun everyLongPressPicksANewBestCover() {
        val scored = listOf(
            Triple(CoverCandidate(0, 1_000L), "clipA", 9.0),
            Triple(CoverCandidate(0, 5_000L), "clipA", 8.0),
            Triple(CoverCandidate(1, 2_000L), "clipB", 7.0)
        )
        // First long-press: the best frame overall.
        val first = pickNextBestCover(scored, emptySet())!!
        assertEquals(1_000L, first.first.offsetMs)
        // Second: a new best, not the same moment (nor a near-duplicate of it).
        val second = pickNextBestCover(scored, setOf(first.first.key(first.second)))!!
        assertEquals(5_000L, second.first.offsetMs)
        // Third: the remaining best.
        val third = pickNextBestCover(
            scored,
            setOf(first.first.key(first.second), second.first.key(second.second))
        )!!
        assertEquals("clipB", third.second)
        // All used: the cycle restarts from the best.
        val fourth = pickNextBestCover(
            scored,
            setOf(
                first.first.key(first.second),
                second.first.key(second.second),
                third.first.key(third.second)
            )
        )!!
        assertEquals(1_000L, fourth.first.offsetMs)
    }
}
