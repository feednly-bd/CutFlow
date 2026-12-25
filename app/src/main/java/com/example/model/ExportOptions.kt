package com.example.model

import kotlin.math.min
import kotlin.math.roundToLong

/**
 * Export resolutions / frame rates: what is OFFERED, what is selected by default, and
 * what happens if an encoder refuses a selection.
 *
 * Every option is always offered — 720p, 1080p, 2K and AI UHD 4K, and 24, 25, 30, 50
 * and 60 fps — whatever the edited video's own resolution / frame rate is and whatever
 * this device's hardware encoder can do. Nothing is ever hidden: a low-resolution
 * source can be exported at 4K (upscaled, frames duplicated to the selected rate — see
 * FrameRateGrid), and a selection beyond the hardware encoder is still attempted at
 * exactly that size and rate (the export engine then also tries the software encoder;
 * only if every encoder refuses does it step down, with a notice, instead of erroring).
 *
 * Device capability has exactly one job: the AUTOMATIC default. Until the person picks
 * by hand, the best combination this device's encoder really supports is selected
 * ([autoExportCombination] over [supportedExportCombinations]). A manual selection is
 * never adapted, stepped down or hidden because of the device or the source.
 *
 * This file is pure logic (no Android calls) so the rules are unit-tested; the device
 * check itself is injected as [deviceSupports] by ExportCapability.
 */

/** One export choice: this resolution at this frame rate, at this exact output size. */
data class ExportCombination(
    val resolution: ExportResolution,
    val fps: ExportFps,
    val width: Int,
    val height: Int
)

/**
 * EVERY combination that is offered for [canvas]: all resolutions x all frame rates,
 * always, in resolution-then-frame-rate order. Neither the source media nor the device
 * limits this list. The size keeps the canvas aspect ratio (see CanvasSpec.exportSize).
 */
fun allExportCombinations(canvas: CanvasSpec): List<ExportCombination> =
    ExportResolution.entries.flatMap { resolution ->
        val size = canvas.exportSize(resolution.targetShortSide)
        ExportFps.entries.map { fps ->
            ExportCombination(resolution, fps, size.width, size.height)
        }
    }

/** The exact combination for a manual [resolution] / [fps] pick on [canvas]. */
fun exportCombination(
    canvas: CanvasSpec,
    resolution: ExportResolution,
    fps: ExportFps
): ExportCombination {
    val size = canvas.exportSize(resolution.targetShortSide)
    return ExportCombination(resolution, fps, size.width, size.height)
}

/**
 * The combinations this DEVICE's encoder really supports for [canvas]. Used only for
 * the initial selection and for the export engine's step-down order if every
 * encoder refuses a manual selection — never to hide an option. A combination counts
 * only when the exact output size really has the option's short side (an extreme
 * canvas is scaled down by the ceiling in CanvasSpec, which must not pass as this
 * resolution for the initial pick).
 */
fun supportedExportCombinations(
    canvas: CanvasSpec,
    deviceSupports: (width: Int, height: Int, fps: Int) -> Boolean
): List<ExportCombination> {
    val combinations = mutableListOf<ExportCombination>()
    ExportResolution.entries.forEach { resolution ->
        val size = canvas.exportSize(resolution.targetShortSide)
        if (min(size.width, size.height) != resolution.targetShortSide) return@forEach
        ExportFps.entries.forEach { fps ->
            if (deviceSupports(size.width, size.height, fps.fps)) {
                combinations += ExportCombination(resolution, fps, size.width, size.height)
            }
        }
    }
    return combinations
}

/** Resolutions in [this] list, in display order (all of them for [allExportCombinations]). */
fun List<ExportCombination>.resolutionsFor(fps: ExportFps): List<ExportResolution> =
    filter { it.fps == fps }.map { it.resolution }.distinct()

/** Frame rates in [this] list, in display order (all of them for [allExportCombinations]). */
fun List<ExportCombination>.frameRatesFor(resolution: ExportResolution): List<ExportFps> =
    filter { it.resolution == resolution }.map { it.fps }.distinct()

/**
 * The initial selection for this device (no Auto option): the highest resolution it can encode, at the
 * highest frame rate it can encode that resolution. Null only when nothing is supported.
 * This is the only place device capability decides anything.
 */
fun autoExportCombination(combinations: List<ExportCombination>): ExportCombination? =
    combinations.maxWithOrNull(
        compareBy<ExportCombination> { it.resolution.targetShortSide }.thenBy { it.fps.fps }
    )

/**
 * The combinations to fall back to, in order, if every encoder (hardware and software)
 * refuses the selected one while exporting: never above the selection on either axis,
 * best first. Trying these instead of failing is what keeps a resolution / frame-rate
 * selection from ever ending in an export error. [combinations] is the device-supported
 * list; the selection itself may be beyond it (a manual pick) and is still tried first
 * by the engine before any of these.
 */
fun exportFallbackOrder(
    combinations: List<ExportCombination>,
    selectedResolution: ExportResolution,
    selectedFps: ExportFps
): List<ExportCombination> = combinations
    .filter {
        it.resolution.targetShortSide <= selectedResolution.targetShortSide &&
            it.fps.fps <= selectedFps.fps &&
            !(it.resolution == selectedResolution && it.fps == selectedFps)
    }
    .sortedWith(
        compareByDescending<ExportCombination> { it.resolution.targetShortSide }
            .thenByDescending { it.fps.fps }
    )

/**
 * Turns the frames of a timeline into exactly [fps] frames per second.
 *
 * Feed it each frame's presentation time in order; it answers with the output timestamps
 * that frame must be shown at. A frame rate above the source duplicates frames (a 30 fps
 * source exported at 60 fps shows every frame twice), a rate below the source drops them
 * (60 fps at 24 fps keeps the frames nearest the 24 fps grid), and a gap in the source is
 * filled with the last frame — so the finished file really is the selected frame rate,
 * whatever the uploaded video's own frame rate was.
 */
class FrameRateGrid(private val fps: Int) {

    private var nextIndex = 0L

    /** Output timestamps (microseconds) for the frame presented at [presentationTimeUs]. */
    fun outputsFor(presentationTimeUs: Long): List<Long> {
        val outputs = mutableListOf<Long>()
        while (gridUs() <= presentationTimeUs) {
            outputs += gridUs()
            nextIndex++
        }
        return outputs
    }

    /**
     * Output timestamps still owed at the end of the stream: the last frame is shown
     * until [endUs] (its presentation time plus its own duration), so a 30 fps source
     * exported at 60 fps ends with the duplicated frame that completes the last second
     * instead of stopping one frame short.
     */
    fun flushOutputs(endUs: Long): List<Long> {
        val outputs = mutableListOf<Long>()
        while (gridUs() < endUs) {
            outputs += gridUs()
            nextIndex++
        }
        return outputs
    }

    private fun gridUs(): Long =
        (nextIndex * 1_000_000.0 / fps.coerceAtLeast(1)).roundToLong()

    fun reset() {
        nextIndex = 0L
    }
}
