package com.example

import com.example.model.ColorMath
import org.junit.Assert.assertEquals
import org.junit.Test

class ColorMathTest {

    @Test fun hsvPrimariesAndGreys() {
        assertEquals(0xFFFF0000L, ColorMath.hsvToArgb(0f, 1f, 1f))
        assertEquals(0xFF00FF00L, ColorMath.hsvToArgb(120f, 1f, 1f))
        assertEquals(0xFF0000FFL, ColorMath.hsvToArgb(240f, 1f, 1f))
        assertEquals(0xFFFFFFFFL, ColorMath.hsvToArgb(200f, 0f, 1f))
        assertEquals(0xFF000000L, ColorMath.hsvToArgb(200f, 1f, 0f))
        assertEquals(0xFF808080L, ColorMath.hsvToArgb(0f, 0f, 0.5f))
    }

    @Test fun argbHsvRoundTrip() {
        listOf(0xFFE53935L, 0xFF1BE3DAL, 0xFF3A86FFL, 0xFFFFD60AL, 0xFF123456L).forEach { argb ->
            val (h, s, v) = ColorMath.argbToHsv(argb)
            val back = ColorMath.hsvToArgb(h, s, v)
            assertEquals(ColorMath.red(argb), ColorMath.red(back))
            assertEquals(ColorMath.green(argb), ColorMath.green(back))
            assertEquals(ColorMath.blue(argb), ColorMath.blue(back))
        }
    }

    @Test fun hexAndRgbReadouts() {
        assertEquals("#E53935", ColorMath.hex(0xFFE53935L))
        assertEquals("RGB(229, 57, 53)", ColorMath.rgb(0xFFE53935L))
        assertEquals("#000000", ColorMath.hex(0xFF000000L))
        assertEquals("#FFFFFF", ColorMath.hex(0xFFFFFFFFL))
    }
}
