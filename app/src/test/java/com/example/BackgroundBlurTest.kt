package com.example

import com.example.model.BackgroundBlur
import com.example.model.BackgroundConfig
import com.example.model.BackgroundMode
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BackgroundBlurTest {

    @Test fun levelsAreNoLightThenExistingLevels() {
        assertEquals(listOf(0f, 0.5f, 1f, 2f, 3f, 4f), BackgroundBlur.levels)
        assertEquals("No Blur", BackgroundBlur.label(BackgroundBlur.NO))
        assertEquals("Light Blur", BackgroundBlur.label(BackgroundBlur.LIGHT))
        assertEquals("Blur 1", BackgroundBlur.label(1f))
        assertEquals("Blur 4", BackgroundBlur.label(4f))
    }

    @Test fun noBlurIsSharpAndLightIsHalfOfLevelOne() {
        assertEquals(0f, BackgroundBlur.sigma(BackgroundBlur.NO), 0.001f)
        assertNull(BackgroundBlur.smallSide(BackgroundBlur.NO))
        assertEquals(BackgroundBlur.sigma(1f) / 2f, BackgroundBlur.sigma(BackgroundBlur.LIGHT), 0.001f)
        assertEquals(192, BackgroundBlur.smallSide(BackgroundBlur.LIGHT))
        // Existing levels keep their exact strength.
        assertEquals(2.5f, BackgroundBlur.sigma(1f), 0.001f)
        assertEquals(10f, BackgroundBlur.sigma(4f), 0.001f)
        assertEquals(96, BackgroundBlur.smallSide(1f))
        assertEquals(48, BackgroundBlur.smallSide(2f))
        assertEquals(32, BackgroundBlur.smallSide(3f))
        assertEquals(24, BackgroundBlur.smallSide(4f))
    }

    @Test fun oldSavedIntegerLevelStillLoads() {
        val old = Json.decodeFromString<BackgroundConfig>(
            """{"mode":"BLUR","blurLevel":3}"""
        )
        assertEquals(BackgroundMode.BLUR, old.mode)
        assertEquals(3f, old.blurLevel, 0.001f)
    }
}
