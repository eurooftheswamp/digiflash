package com.digiflash.app.engine

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Pure-Kotlin G7X direct-flash pixel processor.
 * Zero Android dependencies so unit tests, desktop visual checks, and the Android app
 * execute the exact same math.
 */
object G7XPixelProcessor {

    /**
     * Format a classic digicam date stamp, e.g. "'26 12 24".
     */
    fun formatDateStamp(year: Int, month: Int, day: Int): String {
        val yy = ((year % 100) + 100) % 100
        val mm = month.coerceIn(1, 12)
        val dd = day.coerceIn(1, 31)
        return String.format("'%02d %02d %02d", yy, mm, dd)
    }

    /**
     * Bilinearly upscale a segmentation confidence mask (e.g. 256x256 from ML Kit)
     * to target dimensions, then apply a light separable box feather so foreground edges
     * stay crisp like direct flash without stair-stepping.
     */
    fun upscaleAndFeatherMask(
        srcMask: FloatArray,
        srcW: Int,
        srcH: Int,
        dstW: Int,
        dstH: Int,
        featherRadius: Int = 3,
    ): FloatArray {
        require(srcW > 0 && srcH > 0 && dstW > 0 && dstH > 0) {
            "Mask dimensions must be positive"
        }
        require(srcMask.size >= srcW * srcH) {
            "Source mask too small: ${srcMask.size} < ${srcW * srcH}"
        }

        val out = FloatArray(dstW * dstH)
        val xRatio = if (dstW > 1) (srcW - 1).toFloat() / (dstW - 1).toFloat() else 0f
        val yRatio = if (dstH > 1) (srcH - 1).toFloat() / (dstH - 1).toFloat() else 0f

        for (y in 0 until dstH) {
            val fy = y * yRatio
            val y0 = fy.toInt().coerceIn(0, srcH - 1)
            val y1 = (y0 + 1).coerceIn(0, srcH - 1)
            val wy = fy - y0
            val row0 = y0 * srcW
            val row1 = y1 * srcW
            val dstRow = y * dstW
            for (x in 0 until dstW) {
                val fx = x * xRatio
                val x0 = fx.toInt().coerceIn(0, srcW - 1)
                val x1 = (x0 + 1).coerceIn(0, srcW - 1)
                val wx = fx - x0
                val v00 = srcMask[row0 + x0]
                val v10 = srcMask[row0 + x1]
                val v01 = srcMask[row1 + x0]
                val v11 = srcMask[row1 + x1]
                val top = v00 + (v10 - v00) * wx
                val bot = v01 + (v11 - v01) * wx
                out[dstRow + x] = (top + (bot - top) * wy).coerceIn(0f, 1f)
            }
        }

        if (featherRadius <= 0 || dstW < 3 || dstH < 3) return out
        return separableBoxBlur(out, dstW, dstH, featherRadius.coerceAtMost(min(dstW, dstH) / 4))
    }

    /**
     * Returns true if a confidence mask contains a meaningful foreground subject.
     */
    fun hasMeaningfulSubject(mask: FloatArray?, threshold: Float = 0.35f, minFraction: Float = 0.015f): Boolean {
        if (mask == null || mask.isEmpty()) return false
        var count = 0
        for (v in mask) {
            if (v >= threshold) count++
        }
        return count.toFloat() / mask.size.toFloat() >= minFraction
    }

    /**
     * Process an ARGB_8888 pixel buffer in-place or into a new array.
     *
     * @param srcPixels ARGB pixels (length >= width * height)
     * @param width image width (> 0)
     * @param height image height (> 0)
     * @param params clamped FlashParams
     * @param subjectMask optional per-pixel foreground confidence in [0, 1] (length == width * height).
     *                    If null or empty of subjects, falls back smoothly to radial center-weighted flash falloff.
     * @param grainSeed deterministic seed for digital sensor grain
     */
    fun processPixels(
        srcPixels: IntArray,
        width: Int,
        height: Int,
        params: FlashParams,
        subjectMask: FloatArray? = null,
        grainSeed: Int = 1337,
    ): IntArray {
        if (width <= 0 || height <= 0) return IntArray(0)
        val total = width * height
        require(srcPixels.size >= total) { "srcPixels too small: ${srcPixels.size} < $total" }

        val p = params.clamped()
        val useMask = subjectMask != null && subjectMask.size >= total && hasMeaningfulSubject(subjectMask)
        val out = IntArray(total)

        val invW = if (width > 1) 1f / (width - 1).toFloat() else 0f
        val invH = if (height > 1) 1f / (height - 1).toFloat() else 0f
        val aspect = width.toFloat() / height.toFloat()

        // Precompute constants
        val blackCrush = p.contrast * 0.075f
        val invBlackSpan = 1f / (1f - blackCrush)
        val contrastSlope = 1f + p.contrast * 0.64f
        val satBoost = 1f + p.warmth * 0.16f + p.contrast * 0.08f

        val warmR = 1f + p.warmth * 0.16f
        val warmG = 1f + p.warmth * 0.01f
        val warmB = 1f - p.warmth * 0.22f

        val redR = 1f + p.redWash * 0.34f
        val redG = 1f - p.redWash * 0.24f
        val redB = 1f - p.redWash * 0.42f

        val grainAmp = p.grain * 0.105f

        for (y in 0 until height) {
            val ny = y * invH
            // Slightly above geometric center (0.46) where faces/subjects typically sit
            val dyFlash = (ny - 0.46f) * 2f
            val dyVig = (ny - 0.50f) * 2f
            val rowOff = y * width

            for (x in 0 until width) {
                val nx = x * invW
                val dxFlash = (nx - 0.50f) * 2f * (if (aspect > 1f) 1f else aspect.coerceAtLeast(0.65f))
                val dxVig = (nx - 0.50f) * 2f

                // Radial center-weighted flash throw
                val rFlash = sqrt(dxFlash * dxFlash + dyFlash * dyFlash)
                val radial = (1f - (rFlash / 1.05f).pow(1.65f)).coerceIn(0f, 1f)

                // Combine ML Kit subject mask with radial falloff, or use radial alone for non-portraits
                val fgWeight: Float
                val bgWeight: Float
                if (useMask && subjectMask != null) {
                    val m = subjectMask[rowOff + x].coerceIn(0f, 1f)
                    // Subject gets crisp direct flash pop modulated subtly by radial throw
                    fgWeight = (m * (0.78f + 0.22f * radial)).coerceIn(0f, 1f)
                    // Background drops rapidly into shadow, even steeper away from center
                    bgWeight = ((1f - m) * (0.70f + 0.30f * (1f - radial))).coerceIn(0f, 1f)
                } else {
                    fgWeight = radial
                    bgWeight = 1f - radial
                }

                val px = srcPixels[rowOff + x]
                val a = (px ushr 24) and 0xFF
                var r = ((px ushr 16) and 0xFF) * (1f / 255f)
                var g = ((px ushr 8) and 0xFF) * (1f / 255f)
                var b = (px and 0xFF) * (1f / 255f)

                // 1. Direct-flash exposure separation: frontal flash pop on subject, rapid falloff on background
                val luma0 = 0.299f * r + 0.587f * g + 0.114f * b
                val basePull = 1f - p.bgFalloff * 0.16f
                val flashGain = 1f + p.flashPop * 0.26f * fgWeight
                val bgDarken = 1f - p.bgFalloff * 0.54f * bgWeight
                val expMult = basePull * flashGain * bgDarken

                // Targeted direct-flash specular glint on true foreground highlights (avoids blowing out skin)
                val spec = max(0f, luma0 - 0.60f) * p.flashPop * 0.22f * fgWeight

                r = r * expMult + spec
                g = g * expMult + spec * 0.96f
                b = b * expMult + spec * 0.88f

                // 2. Crushed blacks + high-contrast S-curve (hard-edged digicam punch, no dreamy bloom)
                r = max(0f, (r - blackCrush) * invBlackSpan)
                g = max(0f, (g - blackCrush) * invBlackSpan)
                b = max(0f, (b - blackCrush) * invBlackSpan)

                r = sCurveContrast(r, contrastSlope)
                g = sCurveContrast(g, contrastSlope)
                b = sCurveContrast(b, contrastSlope)

                // 3. Warm, bronzed digicam color grade + rich midtone skin warmth
                val luma1 = 0.299f * r + 0.587f * g + 0.114f * b
                val midWeight = (1f - kotlin.math.abs(luma1 - 0.48f) * 2.1f).coerceIn(0f, 1f)
                val bronzePush = p.warmth * 0.055f * midWeight

                r = r * warmR + bronzePush
                g = g * warmG + bronzePush * 0.35f
                b = b * warmB - bronzePush * 0.30f

                // Optional moody red-amber wash (Red Light preset)
                if (p.redWash > 0.001f) {
                    r *= redR
                    g *= redG
                    b *= redB
                }

                // Saturation boost (keeps blacks deep, enriches bronzed skin & warm highlights)
                val luma2 = 0.299f * r + 0.587f * g + 0.114f * b
                r = luma2 + (r - luma2) * satBoost
                g = luma2 + (g - luma2) * satBoost
                b = luma2 + (b - luma2) * satBoost

                // 4. Strong short-throw dark vignette
                val dVig = sqrt(dxVig * dxVig + dyVig * dyVig) * 0.70710677f // ~1.0 at corners
                val vigDrop = smoothstep(0.30f, 1.12f, dVig)
                val vigMult = 1f - p.vignette * 0.78f * vigDrop
                r *= vigMult
                g *= vigMult
                b *= vigMult

                // 5. Fine digital sensor grit/grain (weighted slightly toward midtones/shadows)
                if (grainAmp > 0.0005f) {
                    val noise = hashNoise(x, y, grainSeed) * grainAmp * (0.65f + 0.35f * (1f - luma2.coerceIn(0f, 1f)))
                    r += noise
                    g += noise
                    b += noise
                }

                val ri = (r.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
                val gi = (g.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
                val bi = (b.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
                out[rowOff + x] = (a shl 24) or (ri shl 16) or (gi shl 8) or bi
            }
        }

        return out
    }

    /**
     * Smooth digicam contrast curve around 0.46 pivot with gentle shoulder roll-off
     * so highlights stay punchy without ugly flat white clipping.
     */
    internal fun sCurveContrast(v: Float, slope: Float): Float {
        val c = v.coerceIn(0f, 1.4f)
        // Soft shoulder above 0.85 so direct-flash highlights keep detail
        val rolled = if (c > 0.72f) 0.72f + (c - 0.72f) / (1f + (c - 0.72f) * 2.6f) else c
        val clamped = rolled.coerceIn(0f, 1f)
        val pivot = 0.46f
        return if (clamped < pivot) {
            val t = clamped / pivot
            pivot * t.pow(slope)
        } else {
            val t = (1f - clamped) / (1f - pivot)
            1f - (1f - pivot) * t.pow(slope)
        }
    }

    internal fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    /** Fast deterministic spatial hash in [-1f, 1f] for fine digital sensor grain. */
    internal fun hashNoise(x: Int, y: Int, seed: Int): Float {
        var h = x * 374761393 + y * 668265263 + seed * 1442695041
        h = (h xor (h ushr 13)) * 1274126177
        h = h xor (h ushr 16)
        return ((h and 0xFFFF) / 32767.5f) - 1f
    }

    private fun separableBoxBlur(src: FloatArray, w: Int, h: Int, radius: Int): FloatArray {
        if (radius <= 0) return src
        val tmp = FloatArray(w * h)
        val dst = FloatArray(w * h)
        val invKernel = 1f / (2 * radius + 1).toFloat()

        // Horizontal pass
        for (y in 0 until h) {
            val row = y * w
            var sum = 0f
            for (k in -radius..radius) {
                sum += src[row + k.coerceIn(0, w - 1)]
            }
            tmp[row] = (sum * invKernel).coerceIn(0f, 1f)
            for (x in 1 until w) {
                val addIdx = (x + radius).coerceIn(0, w - 1)
                val subIdx = (x - radius - 1).coerceIn(0, w - 1)
                sum += src[row + addIdx] - src[row + subIdx]
                tmp[row + x] = (sum * invKernel).coerceIn(0f, 1f)
            }
        }

        // Vertical pass
        for (x in 0 until w) {
            var sum = 0f
            for (k in -radius..radius) {
                sum += tmp[k.coerceIn(0, h - 1) * w + x]
            }
            dst[x] = (sum * invKernel).coerceIn(0f, 1f)
            for (y in 1 until h) {
                val addRow = (y + radius).coerceIn(0, h - 1)
                val subRow = (y - radius - 1).coerceIn(0, h - 1)
                sum += tmp[addRow * w + x] - tmp[subRow * w + x]
                dst[y * w + x] = (sum * invKernel).coerceIn(0f, 1f)
            }
        }
        return dst
    }
}
