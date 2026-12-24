package com.digiflash.app

import com.digiflash.app.engine.FlashParams
import com.digiflash.app.engine.FlashPreset
import com.digiflash.app.engine.G7XPixelProcessor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class G7XPixelProcessorTest {

    private fun argb(r: Int, g: Int, b: Int, a: Int = 255): Int =
        ((a and 0xFF) shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)

    private fun luma(px: Int): Double {
        val r = (px ushr 16) and 0xFF
        val g = (px ushr 8) and 0xFF
        val b = px and 0xFF
        return 0.299 * r + 0.587 * g + 0.114 * b
    }

    @Test
    fun dateStampFormatting() {
        assertEquals("'26 12 24", G7XPixelProcessor.formatDateStamp(2026, 12, 24))
        assertEquals("'08 01 05", G7XPixelProcessor.formatDateStamp(2008, 1, 5))
        assertEquals("'00 12 31", G7XPixelProcessor.formatDateStamp(2000, 99, 99))
        assertEquals("'26 01 01", G7XPixelProcessor.formatDateStamp(2026, -3, 0))
    }

    @Test
    fun presetsAreValidAndClamped() {
        assertEquals(5, FlashPreset.entries.size)
        for (preset in FlashPreset.entries) {
            val p = preset.params
            assertEquals(p, p.clamped())
        }
    }

    @Test
    fun extremeAndOutOfRangeSlidersStaySafe() {
        val src = IntArray(32 * 32) { argb(140, 140, 140) }
        val wild = FlashParams(
            flashPop = 99f,
            bgFalloff = -5f,
            warmth = 5f,
            contrast = 10f,
            vignette = 3f,
            grain = 4f,
            redWash = 2f,
        )
        val out = G7XPixelProcessor.processPixels(src, 32, 32, wild)
        assertEquals(src.size, out.size)
        for (px in out) {
            val a = (px ushr 24) and 0xFF
            assertEquals(255, a)
        }
        val zeroed = G7XPixelProcessor.processPixels(
            src,
            32,
            32,
            FlashParams(0f, 0f, 0f, 0f, 0f, 0f, false, 0f),
        )
        assertEquals(src.size, zeroed.size)
    }

    @Test
    fun tinyAndEdgeDimensions() {
        assertEquals(0, G7XPixelProcessor.processPixels(IntArray(0), 0, 0, FlashPreset.G7X_FLASH.params).size)
        val one = G7XPixelProcessor.processPixels(intArrayOf(argb(128, 128, 128)), 1, 1, FlashPreset.G7X_FLASH.params)
        assertEquals(1, one.size)
        val strip = G7XPixelProcessor.processPixels(IntArray(10) { argb(128, 128, 128) }, 1, 10, FlashPreset.G7X_FLASH.params)
        assertEquals(10, strip.size)
        val twoByTwo = G7XPixelProcessor.processPixels(IntArray(4) { argb(180, 150, 130) }, 2, 2, FlashPreset.NIGHT_OUT.params)
        assertEquals(4, twoByTwo.size)
    }

    @Test
    fun warmthAndRedLightColorGrade() {
        val w = 32
        val h = 32
        val grey = IntArray(w * h) { argb(150, 150, 150) }
        val warmOut = G7XPixelProcessor.processPixels(grey, w, h, FlashPreset.G7X_FLASH.params)
        val center = warmOut[(h / 2) * w + (w / 2)]
        val r = (center ushr 16) and 0xFF
        val b = center and 0xFF
        assertTrue("Expected warm shift R > B, got R=$r B=$b", r > b + 20)

        val redOut = G7XPixelProcessor.processPixels(grey, w, h, FlashPreset.RED_LIGHT.params)
        val redCenter = redOut[(h / 2) * w + (w / 2)]
        val rr = (redCenter ushr 16) and 0xFF
        val rg = (redCenter ushr 8) and 0xFF
        assertTrue("Expected Red Light R > G strongly, got R=$rr G=$rg", rr > rg + 35)
    }

    @Test
    fun subjectMaskSeparatesForegroundFromBackground() {
        val w = 40
        val h = 40
        val uniform = IntArray(w * h) { argb(135, 135, 135) }
        val mask = FloatArray(w * h) { idx ->
            val x = idx % w
            val y = idx / w
            if (x in 12..27 && y in 10..30) 1f else 0f
        }
        assertTrue(G7XPixelProcessor.hasMeaningfulSubject(mask))
        val out = G7XPixelProcessor.processPixels(
            uniform,
            w,
            h,
            FlashPreset.G7X_FLASH.params.copy(vignette = 0f, grain = 0f),
            subjectMask = mask,
        )
        val fgPx = out[20 * w + 20]
        val bgPx = out[20 * w + 3]
        assertTrue(
            "Expected masked foreground brighter than background: fg=${luma(fgPx)}, bg=${luma(bgPx)}",
            luma(fgPx) > luma(bgPx) + 35.0,
        )
    }

    @Test
    fun emptyMaskFallsBackToRadialFlashFalloff() {
        val w = 40
        val h = 40
        val uniform = IntArray(w * h) { argb(135, 135, 135) }
        val emptyMask = FloatArray(w * h) { 0f }
        assertFalse(G7XPixelProcessor.hasMeaningfulSubject(emptyMask))

        val out = G7XPixelProcessor.processPixels(
            uniform,
            w,
            h,
            FlashPreset.G7X_FLASH.params.copy(grain = 0f),
            subjectMask = emptyMask,
        )
        val centerLuma = luma(out[(h / 2) * w + (w / 2)])
        val cornerLuma = luma(out[0])
        assertTrue(
            "Expected center brighter than corner via radial falloff + vignette: center=$centerLuma corner=$cornerLuma",
            centerLuma > cornerLuma + 45.0,
        )
    }

    @Test
    fun maskUpscaleAndFeatheringWorks() {
        val src = FloatArray(16 * 16) { idx ->
            val x = idx % 16
            val y = idx / 16
            if (x in 4..11 && y in 4..11) 1f else 0f
        }
        val up = G7XPixelProcessor.upscaleAndFeatherMask(src, 16, 16, 64, 64, featherRadius = 2)
        assertEquals(64 * 64, up.size)
        assertTrue(up[32 * 64 + 32] > 0.9f)
        assertTrue(up[0] < 0.05f)
        for (v in up) {
            assertTrue(v in 0f..1f)
        }
    }
}
