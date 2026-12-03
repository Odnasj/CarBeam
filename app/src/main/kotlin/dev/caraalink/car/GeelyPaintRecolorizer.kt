package dev.caraalink.car

import android.graphics.Bitmap
import dev.caraalink.ui.car3d.CarPaintColor
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Generates photorealistic new Geely 360° exterior frames for paint colors that are not hosted
 * on Geely's official CDN by recoloring an available official gallery of the same model.
 *
 * Preserves transparent backgrounds, floor drop shadows, dark tires/trim/glass, chrome,
 * amber turn signals, and red taillights while applying clearcoat + metallic shading for the target color.
 */
object GeelyPaintRecolorizer {

    const val ENGINE_VERSION = 2

    fun recolorBitmap(
        source: Bitmap,
        basePaint: CarPaintColor,
        targetPaint: CarPaintColor,
    ): Bitmap {
        val w = source.width
        val h = source.height
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)
        recolorArgbPixels(
            pixels = pixels,
            width = w,
            height = h,
            baseColorArgb = basePaint.argb,
            targetColorArgb = targetPaint.argb,
            targetIsBlack = targetPaint == CarPaintColor.BLACK,
            targetIsWhite = targetPaint == CarPaintColor.WHITE,
            baseIsNeutral = basePaint.isNeutralPaint(),
        )
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(pixels, 0, w, 0, 0, w, h)
        return out
    }

    internal fun CarPaintColor.isNeutralPaint(): Boolean = when (this) {
        CarPaintColor.SILVER,
        CarPaintColor.LIGHT_GRAY,
        CarPaintColor.WHITE,
        CarPaintColor.DARK_GRAY,
        CarPaintColor.BLACK,
        CarPaintColor.BLUE_GRAY -> true
        CarPaintColor.DARK_BLUE,
        CarPaintColor.RED -> false
    }

    internal fun recolorArgbPixels(
        pixels: IntArray,
        width: Int,
        height: Int,
        baseColorArgb: Int,
        targetColorArgb: Int,
        targetIsBlack: Boolean,
        targetIsWhite: Boolean,
        baseIsNeutral: Boolean,
    ) {
        if (pixels.isEmpty() || width <= 0 || height <= 0) return

        val baseR = ((baseColorArgb ushr 16) and 0xFF) / 255f
        val baseG = ((baseColorArgb ushr 8) and 0xFF) / 255f
        val baseB = (baseColorArgb and 0xFF) / 255f
        val baseHue = rgbToHue(baseR, baseG, baseB)
        val baseSat = rgbToSat(baseR, baseG, baseB)

        val rawTargetR = ((targetColorArgb ushr 16) and 0xFF) / 255f
        val rawTargetG = ((targetColorArgb ushr 8) and 0xFF) / 255f
        val rawTargetB = (targetColorArgb and 0xFF) / 255f

        // Lift obsidian black slightly so body lines & creases stay sculpted under studio lighting
        val tr = if (targetIsBlack) 0.085f else rawTargetR
        val tg = if (targetIsBlack) 0.092f else rawTargetG
        val tb = if (targetIsBlack) 0.105f else rawTargetB

        // Estimate the upper-mid painted brightness in this frame to normalize shading
        val refBrightness = estimateBodyReferenceBrightness(
            pixels = pixels,
            baseHue = baseHue,
            baseSat = baseSat,
            baseIsNeutral = baseIsNeutral,
        )

        for (i in pixels.indices) {
            val c = pixels[i]
            val a = (c ushr 24) and 0xFF
            // Preserve background transparency & soft under-car studio floor shadow
            if (a < 185) continue

            val r = ((c ushr 16) and 0xFF) / 255f
            val g = ((c ushr 8) and 0xFF) / 255f
            val b = (c and 0xFF) / 255f

            val maxC = max(r, max(g, b))
            val minC = min(r, min(g, b))
            val delta = maxC - minC
            val sat = if (maxC > 1e-4f) delta / maxC else 0f
            val lum = 0.2126f * r + 0.7152f * g + 0.0722f * b
            val paintBrightness = 0.48f * maxC + 0.52f * lum
            val hue = if (delta > 1e-4f) rgbToHue(r, g, b) else 0f

            // Protect dark matte non-painted surfaces: tires, wheel wells, rubber trim, tinted glass
            val minPaintVal = if (baseIsNeutral && baseR < 0.25f) 0.12f else 0.16f
            val lumaWeight = smoothstep(minPaintVal, minPaintVal + 0.11f, paintBrightness)
            if (lumaWeight <= 0.001f) continue

            // Protect colored non-body elements (taillights, amber indicators, blue hybrid accents)
            val colorMask = if (baseIsNeutral) {
                val satLimit = if (baseSat > 0.08f) 0.28f else 0.23f
                1f - smoothstep(0.11f, satLimit, sat)
            } else {
                val hueDiff = circularHueDiff(hue, baseHue)
                val isTaillightRed = hue < 24f || hue > 338f
                val protectTaillight = if (isTaillightRed && sat > 0.68f && lum < 0.55f && baseHue in 150f..260f) {
                    0f
                } else {
                    1f
                }
                val hueMatch = 1f - smoothstep(26f, 56f, hueDiff)
                val neutralHighlightWeight = 1f - smoothstep(0.12f, 0.26f, sat)
                max(hueMatch, neutralHighlightWeight * 0.75f) * protectTaillight
            }

            if (colorMask <= 0.001f) continue

            // Keep crisp chrome badges/pure neutral mirror glints partially reflective
            val chromeGlint = if (!targetIsWhite) {
                smoothstep(0.91f, 0.99f, lum) * (1f - smoothstep(0.03f, 0.10f, sat)) * 0.45f
            } else {
                0f
            }

            val edgeAlphaWeight = smoothstep(185f, 240f, a.toFloat())
            val mask = (lumaWeight * colorMask * edgeAlphaWeight * (1f - chromeGlint)).coerceIn(0f, 1f)
            if (mask <= 0.001f) continue

            val rawShade = (paintBrightness / refBrightness).coerceIn(0.16f, 1.95f)
            val shade = if (targetIsWhite) {
                0.38f + 0.62f * rawShade.coerceIn(0.20f, 1.30f)
            } else if (targetIsBlack) {
                0.32f + 0.78f * rawShade.coerceIn(0.18f, 1.65f)
            } else {
                0.14f + 0.86f * rawShade
            }

            var outR = tr * shade
            var outG = tg * shade
            var outB = tb * shade

            // Add glossy automotive clearcoat specular reflection on bright curvature ridges
            val specThreshold = refBrightness * 0.94f
            if (paintBrightness > specThreshold) {
                val normSpec = ((paintBrightness - specThreshold) / (1f - specThreshold).coerceAtLeast(0.08f)).coerceIn(0f, 1f)
                val specStrength = normSpec.pow(1.45f) * when {
                    targetIsBlack -> 0.58f
                    targetIsWhite -> 0.28f
                    else -> 0.42f
                }
                outR += specStrength * (1f - outR)
                outG += specStrength * (1f - outG)
                outB += specStrength * (1f - outB)
            }

            val nr = (r + (outR.coerceIn(0f, 1f) - r) * mask).coerceIn(0f, 1f)
            val ng = (g + (outG.coerceIn(0f, 1f) - g) * mask).coerceIn(0f, 1f)
            val nb = (b + (outB.coerceIn(0f, 1f) - b) * mask).coerceIn(0f, 1f)

            pixels[i] = (a shl 24) or
                (((nr * 255f).toInt() and 0xFF) shl 16) or
                (((ng * 255f).toInt() and 0xFF) shl 8) or
                ((nb * 255f).toInt() and 0xFF)
        }
    }

    private fun estimateBodyReferenceBrightness(
        pixels: IntArray,
        baseHue: Float,
        baseSat: Float,
        baseIsNeutral: Boolean,
    ): Float {
        // Sample evenly across the image to locate the 72nd percentile of body-paint brightness
        val hist = IntArray(64)
        var total = 0
        val step = max(1, pixels.size / 6_000)
        var idx = 0
        while (idx < pixels.size) {
            val c = pixels[idx]
            idx += step
            val a = (c ushr 24) and 0xFF
            if (a < 220) continue
            val r = ((c ushr 16) and 0xFF) / 255f
            val g = ((c ushr 8) and 0xFF) / 255f
            val b = (c and 0xFF) / 255f
            val maxC = max(r, max(g, b))
            val minC = min(r, min(g, b))
            val sat = if (maxC > 1e-4f) (maxC - minC) / maxC else 0f
            val lum = 0.2126f * r + 0.7152f * g + 0.0722f * b
            val pb = 0.48f * maxC + 0.52f * lum
            if (pb < 0.20f || pb > 0.96f) continue
            val candidate = if (baseIsNeutral) {
                sat <= (if (baseSat > 0.08f) 0.22f else 0.16f)
            } else {
                circularHueDiff(rgbToHue(r, g, b), baseHue) <= 40f
            }
            if (candidate) {
                val bin = (pb * 63f).toInt().coerceIn(0, 63)
                hist[bin]++
                total++
            }
        }
        if (total < 40) return 0.65f
        val targetRank = (total * 0.72f).toInt()
        var accum = 0
        for (bin in 0..63) {
            accum += hist[bin]
            if (accum >= targetRank) {
                return ((bin + 0.5f) / 63f).coerceIn(0.28f, 0.88f)
            }
        }
        return 0.65f
    }

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        if (edge1 <= edge0) return if (x >= edge1) 1f else 0f
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun rgbToSat(r: Float, g: Float, b: Float): Float {
        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        return if (maxC > 1e-4f) (maxC - minC) / maxC else 0f
    }

    private fun rgbToHue(r: Float, g: Float, b: Float): Float {
        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val d = maxC - minC
        if (d <= 1e-5f) return 0f
        val h = when (maxC) {
            r -> ((g - b) / d) % 6f
            g -> (b - r) / d + 2f
            else -> (r - g) / d + 4f
        } * 60f
        return if (h < 0f) h + 360f else h
    }

    private fun circularHueDiff(a: Float, b: Float): Float {
        val diff = abs(a - b) % 360f
        return if (diff > 180f) 360f - diff else diff
    }
}
