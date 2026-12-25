package com.example

import com.example.model.AdjustOption
import com.example.model.AdjustParams
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdjustParamsTest {
    @Test fun everyOptionReadsBackWhatWasWritten() {
        var p = AdjustParams()
        AdjustOption.entries.forEach { o -> p = p.with(o, 40f) }
        AdjustOption.entries.forEach { o -> assertEquals(40f, p.valueOf(o), 0f) }
        assertEquals(16, AdjustOption.entries.size)
    }

    @Test fun valuesAreClampedToTheOptionRange() {
        assertEquals(100f, AdjustParams().with(AdjustOption.EXPOSURE, 500f).exposure, 0f)
        assertEquals(-100f, AdjustParams().with(AdjustOption.EXPOSURE, -500f).exposure, 0f)
        assertEquals(0f, AdjustParams().with(AdjustOption.SHARPNESS, -30f).sharpness, 0f)
    }

    @Test fun changingOneOptionLeavesTheOthersAlone() {
        val p = AdjustParams().with(AdjustOption.CONTRAST, 25f)
        AdjustOption.entries.filter { it != AdjustOption.CONTRAST }.forEach { assertEquals(0f, p.valueOf(it), 0f) }
        assertEquals(1, p.changedCount)
    }

    @Test fun resetAndDefault() {
        val p = AdjustParams().with(AdjustOption.TINT, -20f).with(AdjustOption.VIGNETTE, 50f)
        assertFalse(p.isDefault)
        assertTrue(p.reset(AdjustOption.TINT).isChanged(AdjustOption.VIGNETTE))
        assertTrue(p.reset(AdjustOption.TINT).reset(AdjustOption.VIGNETTE).isDefault)
    }
}
