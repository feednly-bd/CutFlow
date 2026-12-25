package com.example.model

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * On-demand cover analysis (long-press on the Export preview only — never automatic).
 * Candidate moments spread over every main clip; each sampled frame is scored for
 * sharpness, exposure, contrast and colour, and the best one becomes the cover.
 * Pure logic, unit-tested; CoverAnalyzer feeds it small bitmaps.
 */
data class CoverCandidate(val clipIndex: Int, val offsetMs: Long) {
    /** Stable identity of this moment, stored so the next long-press picks a NEW best. */
    fun key(clipId: String): String = "$clipId:$offsetMs"
}

/**
 * Candidate moments across the timeline: every clip gets at least one, longer clips
 * get proportionally more, total capped at [maxCandidates]. Offsets sit at slice
 * centres, kept away from the very edges of each clip.
 */
fun coverCandidates(clipDurationsMs: List<Long>, maxCandidates: Int = 36): List<CoverCandidate> {
    val durations = clipDurationsMs.map { it.coerceAtLeast(0L) }
    if (durations.isEmpty() || durations.all { it == 0L }) return emptyList()
    val total = durations.sum().coerceAtLeast(1L)
    val counts = durations.map { duration ->
        if (duration == 0L) 0
        else maxOf(1, (maxCandidates * duration / total).toInt())
    }.toMutableList()
    // Trim the largest allocations until within budget (never below 1 per clip).
    while (counts.sum() > maxCandidates) {
        val idx = counts.indices.maxByOrNull { counts[it] } ?: break
        if (counts[idx] <= 1) break
        counts[idx]--
    }
    return durations.flatMapIndexed { clipIndex, duration ->
        val count = counts[clipIndex]
        if (count == 0 || duration == 0L) emptyList()
        else (0 until count).map { i ->
            val centre = duration * (2L * i + 1L) / (2L * count)
            val margin = minOf(150L, duration / 10L)
            CoverCandidate(clipIndex, centre.coerceIn(margin, maxOf(margin, duration - margin)))
        }
    }
}

/** Longest part that may be chosen for cover analysis: one minute. */
const val COVER_ANALYSIS_MAX_MS = 60_000L

/**
 * Candidate moments inside the Precut-chosen part [rangeStartMs, rangeEndMs] of
 * the timeline only (clamped to at most [COVER_ANALYSIS_MAX_MS]), so analysis
 * stays fast. Offsets are clip-local, like [coverCandidates].
 */
fun coverCandidatesInRange(
    clipDurationsMs: List<Long>,
    rangeStartMs: Long,
    rangeEndMs: Long,
    maxCandidates: Int = 36
): List<CoverCandidate> {
    val total = clipDurationsMs.sum()
    if (total <= 0L) return emptyList()
    val start = rangeStartMs.coerceIn(0L, total)
    val end = rangeEndMs.coerceIn(start, minOf(total, start + COVER_ANALYSIS_MAX_MS))
    if (end <= start) return emptyList()
    var clipStart = 0L
    val overlaps = clipDurationsMs.map { duration ->
        val overlapStart = maxOf(start, clipStart)
        val overlapEnd = minOf(end, clipStart + duration)
        clipStart += duration
        if (overlapEnd > overlapStart) (overlapStart - (clipStart - duration)) to (overlapEnd - overlapStart)
        else null
    }
    val overlapDurations = overlaps.map { it?.second ?: 0L }
    return coverCandidates(overlapDurations, maxCandidates).map { candidate ->
        val localStart = overlaps[candidate.clipIndex]?.first ?: 0L
        candidate.copy(offsetMs = localStart + candidate.offsetMs)
    }
}

/**
 * Picks the best scored candidate that is not one of the [excludedKeys] moments
 * (nor within 750 ms of one in the same clip), so every long-press sets a NEW best
 * cover. When every candidate has been used, the cycle restarts from the best.
 * [scored] pairs each candidate with its clip id and score.
 */
fun pickNextBestCover(
    scored: List<Triple<CoverCandidate, String, Double>>,
    excludedKeys: Set<String>
): Triple<CoverCandidate, String, Double>? {
    if (scored.isEmpty()) return null
    val sorted = scored.sortedByDescending { it.third }
    val excludedMoments = excludedKeys.mapNotNull { key ->
        val sep = key.lastIndexOf(':')
        if (sep <= 0) null
        else key.substring(0, sep) to (key.substring(sep + 1).toLongOrNull() ?: return@mapNotNull null)
    }
    fun isExcluded(candidate: CoverCandidate, clipId: String): Boolean =
        excludedMoments.any { (id, offset) ->
            id == clipId && abs(offset - candidate.offsetMs) <= 750L
        }
    return sorted.firstOrNull { (candidate, clipId, _) -> !isExcluded(candidate, clipId) }
        ?: sorted.first()
}

/**
 * Quality score of one sampled frame (ARGB pixels): sharpness (Laplacian variance,
 * log-scaled) + exposure (mean luma near 0.45) + contrast + Hasler–Süsstrunk
 * colourfulness, penalised by clipped black/white areas. Higher is better; a
 * black or blown-out frame scores near zero.
 */
fun coverFrameScore(pixels: IntArray, width: Int, height: Int): Double {
    if (width < 3 || height < 3 || pixels.size < width * height) return 0.0
    val luma = DoubleArray(width * height)
    var sumLuma = 0.0
    var clipped = 0
    var sumRg = 0.0
    var sumYb = 0.0
    var sumRg2 = 0.0
    var sumYb2 = 0.0
    for (i in 0 until width * height) {
        val p = pixels[i]
        val r = (p shr 16) and 0xFF
        val g = (p shr 8) and 0xFF
        val b = p and 0xFF
        val y = (0.299 * r + 0.587 * g + 0.114 * b) / 255.0
        luma[i] = y
        sumLuma += y
        if (y < 0.02 || y > 0.98) clipped++
        val rg = (r - g).toDouble()
        val yb = 0.5 * (r + g) - b
        sumRg += rg
        sumYb += yb
        sumRg2 += rg * rg
        sumYb2 += yb * yb
    }
    val n = (width * height).toDouble()
    val meanLuma = sumLuma / n
    var varLuma = 0.0
    for (y in luma) varLuma += (y - meanLuma) * (y - meanLuma)
    val contrast = sqrt(varLuma / n)

    // Laplacian variance over interior pixels = edge strength / sharpness.
    var lapSum = 0.0
    var lapSum2 = 0.0
    var lapCount = 0
    for (yy in 1 until height - 1) {
        for (xx in 1 until width - 1) {
            val i = yy * width + xx
            val lap = 4.0 * luma[i] - luma[i - 1] - luma[i + 1] - luma[i - width] - luma[i + width]
            lapSum += lap
            lapSum2 += lap * lap
            lapCount++
        }
    }
    val lapMean = lapSum / lapCount
    val lapVar = (lapSum2 / lapCount - lapMean * lapMean).coerceAtLeast(0.0)
    val sharpness = ln(1.0 + lapVar * 4000.0) / ln(4001.0)

    val exposure = (1.0 - abs(meanLuma - 0.45) / 0.45).coerceIn(0.0, 1.0)
    val meanRg = sumRg / n
    val meanYb = sumYb / n
    val stdRg = sqrt((sumRg2 / n - meanRg * meanRg).coerceAtLeast(0.0))
    val stdYb = sqrt((sumYb2 / n - meanYb * meanYb).coerceAtLeast(0.0))
    val colourfulness = ((sqrt(stdRg * stdRg + stdYb * stdYb) +
        0.3 * sqrt(meanRg * meanRg + meanYb * meanYb)) / 110.0).coerceIn(0.0, 1.0)
    val clippedFraction = clipped / n

    return (2.2 * sharpness + 1.4 * exposure + 1.1 * (contrast * 3.0).coerceIn(0.0, 1.0) +
        1.2 * colourfulness) * (1.0 - 0.75 * clippedFraction)
}
