package com.example

import com.example.model.CanvasSpec
import com.example.model.ExportFps
import com.example.model.ExportResolution
import com.example.model.FrameRateGrid
import com.example.model.autoExportCombination
import com.example.model.allExportCombinations
import com.example.model.exportCombination
import com.example.model.exportFallbackOrder
import com.example.model.frameRatesFor
import com.example.model.resolutionsFor
import com.example.model.supportedExportCombinations
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Every export option is ALWAYS offered — all resolutions and all frame rates, whatever
 * the edited video's resolution / frame rate is and whatever the device supports.
 * Device capability only decides the initial selection; a manual pick beyond
 * the device is taken exactly (frames duplicated/dropped to the selected rate), and a
 * combination every encoder refuses falls back instead of erroring.
 */
class ExportOptionsTest {

    private val landscape = CanvasSpec(1920, 1080)
    private val portrait = CanvasSpec(1080, 1920)

    /** A device that encodes everything. */
    private val supportsAll = { _: Int, _: Int, _: Int -> true }

    @Test
    fun optionsAreInTheRequiredOrder() {
        assertEquals(
            listOf("720p HD", "1080p Full HD", "2K", "AI UHD 4K"),
            ExportResolution.entries.map { it.label }
        )
        assertEquals(listOf(24, 25, 30, 50, 60), ExportFps.entries.map { it.fps })
    }

    @Test
    fun deviceOffersEverythingWhateverTheSourceWas() {
        // No source profile is consulted at all: a 720p30 upload gets the same list as 4K60.
        val combos = supportedExportCombinations(landscape, supportsAll)
        assertEquals(ExportResolution.entries, combos.resolutionsFor(ExportFps.FPS_60))
        assertEquals(ExportFps.entries, combos.frameRatesFor(ExportResolution.FHD_1080P))
        // Exact output sizes, canvas ratio kept.
        assertEquals(1280 to 720, combos.first { it.resolution == ExportResolution.HD_720P }.let { it.width to it.height })
        assertEquals(1920 to 1080, combos.first { it.resolution == ExportResolution.FHD_1080P }.let { it.width to it.height })
        assertEquals(2560 to 1440, combos.first { it.resolution == ExportResolution.QHD_2K }.let { it.width to it.height })
        // AI UHD 4K really is 2160 on the short side, not capped at 1080.
        assertEquals(3840 to 2160, combos.first { it.resolution == ExportResolution.UHD_4K }.let { it.width to it.height })

        val portraitCombos = supportedExportCombinations(portrait, supportsAll)
        val sizes = ExportResolution.entries.map { res ->
            portraitCombos.first { it.resolution == res }.let { it.width to it.height }
        }
        assertEquals(
            listOf(720 to 1280, 1080 to 1920, 1440 to 2560, 2160 to 3840),
            sizes
        )
    }

    @Test
    fun autoSelectsTheBestTheDeviceSupports() {
        // Everything: 4K at 60 fps.
        val all = supportedExportCombinations(landscape, supportsAll)
        assertEquals(ExportResolution.UHD_4K, autoExportCombination(all)?.resolution)
        assertEquals(ExportFps.FPS_60, autoExportCombination(all)?.fps)

        // A phone whose encoder stops at 1080p60: The initial selection is 1080p60, not the source's size.
        val phone = { width: Int, height: Int, fps: Int ->
            minOf(width, height) <= 1080 && fps <= 60
        }
        val phoneCombos = supportedExportCombinations(landscape, phone)
        // The supported list (initial selection only) stops at 1080p; the offered list does not.
        assertEquals(
            listOf(ExportResolution.HD_720P, ExportResolution.FHD_1080P),
            phoneCombos.resolutionsFor(ExportFps.FPS_60)
        )
        assertEquals(
            ExportResolution.entries,
            allExportCombinations(landscape).resolutionsFor(ExportFps.FPS_60)
        )
        assertEquals(ExportResolution.FHD_1080P, autoExportCombination(phoneCombos)?.resolution)
        assertEquals(ExportFps.FPS_60, autoExportCombination(phoneCombos)?.fps)

        // 4K only up to 30 fps: The initial selection keeps the highest resolution, at its best rate.
        val fourK30 = { width: Int, height: Int, fps: Int ->
            minOf(width, height) < 2160 || fps <= 30
        }
        val combos = supportedExportCombinations(landscape, fourK30)
        assertEquals(ExportResolution.UHD_4K, autoExportCombination(combos)?.resolution)
        assertEquals(ExportFps.FPS_30, autoExportCombination(combos)?.fps)
    }

    @Test
    fun everyOptionIsAlwaysOfferedWhateverTheDeviceOrSource() {
        // A device whose encoder stops at 1080p30 still SHOWS 2K, 4K and 50/60 fps:
        // nothing is hidden, and a manual pick beyond the device is taken exactly.
        val weakDevice = { width: Int, height: Int, fps: Int ->
            minOf(width, height) <= 1080 && fps <= 30
        }
        val supported = supportedExportCombinations(landscape, weakDevice)
        assertEquals(
            listOf(ExportResolution.HD_720P, ExportResolution.FHD_1080P),
            supported.resolutionsFor(ExportFps.FPS_30)
        )
        // The initial selection is the best this device supports...
        assertEquals(ExportResolution.FHD_1080P, autoExportCombination(supported)?.resolution)
        assertEquals(ExportFps.FPS_30, autoExportCombination(supported)?.fps)
        // ...but the offered list is complete at every frame rate / resolution.
        val offered = allExportCombinations(landscape)
        ExportFps.entries.forEach { fps ->
            assertEquals(ExportResolution.entries, offered.resolutionsFor(fps))
        }
        ExportResolution.entries.forEach { resolution ->
            assertEquals(ExportFps.entries, offered.frameRatesFor(resolution))
        }
        // A manual 4K60 pick on that device is exact: 3840x2160 at 60 fps.
        val manual = exportCombination(landscape, ExportResolution.UHD_4K, ExportFps.FPS_60)
        assertEquals(3840 to 2160, manual.width to manual.height)
        assertEquals(ExportFps.FPS_60, manual.fps)
        assertTrue(offered.contains(manual))
        // If every encoder refuses it, the step-downs are the device-supported ones
        // below the pick, best first — never an error, never above the pick.
        val fallbacks = exportFallbackOrder(supported, ExportResolution.UHD_4K, ExportFps.FPS_60)
        assertEquals(ExportResolution.FHD_1080P, fallbacks.first().resolution)
        assertEquals(ExportFps.FPS_30, fallbacks.first().fps)
    }

    @Test
    fun extremeCanvasStillOffersEveryOption() {
        // 21:9 at AI UHD 4K would need 5040x2160; the long-side ceiling scales the
        // frame down proportionally, but the 4K option is still shown (the Export
        // page's output line shows the real size), never hidden.
        val wide = CanvasSpec(2520, 1080)
        val offered = allExportCombinations(wide)
        assertEquals(ExportResolution.entries, offered.resolutionsFor(ExportFps.FPS_30))
        assertEquals(ExportFps.entries, offered.frameRatesFor(ExportResolution.UHD_4K))
        // The initial pick, though, never claims a resolution the frame cannot reach.
        val supported = supportedExportCombinations(wide, supportsAll)
        assertEquals(
            listOf(ExportResolution.HD_720P, ExportResolution.FHD_1080P, ExportResolution.QHD_2K),
            supported.resolutionsFor(ExportFps.FPS_30)
        )
    }

    @Test
    fun frameRateGridDuplicatesToTheSelectedRate() {
        // 30 fps source exported at 60 fps: every frame shown twice, on the 60 fps grid.
        val grid = FrameRateGrid(60)
        val outputs = (0 until 30).flatMap { frame ->
            grid.outputsFor(frame * 1_000_000L / 30)
        } + grid.flushOutputs(1_000_000L)
        assertEquals(60, outputs.size)
        assertEquals((0 until 60).map { kotlin.math.round(it * 1_000_000.0 / 60).toLong() }, outputs)

        // 24 fps source at 30 fps: 30 output frames in the first second.
        val grid30 = FrameRateGrid(30)
        val out30 = (0 until 24).flatMap { frame ->
            grid30.outputsFor(frame * 1_000_000L / 24)
        } + grid30.flushOutputs(1_000_000L)
        assertEquals(30, out30.size)
    }

    @Test
    fun frameRateGridDropsToTheSelectedRate() {
        // 60 fps source exported at 24 fps: exactly the 24 fps grid, no duplicates.
        val grid = FrameRateGrid(24)
        val outputs = (0 until 60).flatMap { frame ->
            grid.outputsFor(frame * 1_000_000L / 60)
        } + grid.flushOutputs(1_000_000L)
        assertEquals(24, outputs.size)
        assertEquals(outputs.sorted().distinct(), outputs)
        assertEquals(0L, outputs.first())

        // Same rate in and out: every frame once, at its own time.
        val same = FrameRateGrid(30)
        val outSame = (0 until 30).flatMap { frame ->
            same.outputsFor(frame * 1_000_000L / 30)
        } + same.flushOutputs(1_000_000L)
        assertEquals(30, outSame.size)
    }

    @Test
    fun frameRateGridFillsGapsAndStartsAtZero() {
        // First frame late, then a gap: the grid is filled from 0 with the held frame.
        val grid = FrameRateGrid(30)
        assertEquals(listOf(0L, 33_333L), grid.outputsFor(50_000L))
        val afterGap = grid.outputsFor(200_000L)
        assertEquals(listOf(66_667L, 100_000L, 133_333L, 166_667L, 200_000L), afterGap)
    }
}
