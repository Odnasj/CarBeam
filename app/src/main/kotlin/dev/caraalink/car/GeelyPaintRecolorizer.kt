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

    const val ENGINE_VERSION = 4

    fun recolorBitmap(
        source: Bitmap,
        basePaint: CarPaintColor,
        targetPaint: CarPaintColor,
    ): Bitmap {
        val readableSource = if (source.config == Bitmap.Config.ARGB_8888) {
            source
        } else {
            source.copy(Bitmap.Config.ARGB_8888, false) ?: source
        }
        val w = readableSource.width
        val h = readableSource.height
        val pixels = IntArray(w * h)
        readableSource.getPixels(pixels, 0, w, 0, 0, w, h)
        if (readableSource !== source) {
            readableSource.recycle()
        }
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
        CarPaintColor.BLACK -> true
        CarPaintColor.BLUE_GRAY,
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
        val baseLum = 0.2126f * baseR + 0.7152f * baseG + 0.0722f * baseB

        val rawTargetR = ((targetColorArgb ushr 16) and 0xFF) / 255f
        val rawTargetG = ((targetColorArgb ushr 8) and 0xFF) / 255f
        val rawTargetB = (targetColorArgb and 0xFF) / 255f

        // Obsidian black lifts slightly off 0 so sculpted body lines stay legible under studio lights
        val tr = if (targetIsBlack) 0.058f else rawTargetR
        val tg = if (targetIsBlack) 0.063f else rawTargetG
        val tb = if (targetIsBlack) 0.074f else rawTargetB
        val targetLum = 0.2126f * tr + 0.7152f * tg + 0.0722f * tb

        // Estimate the upper-mid painted brightness in this frame to normalize shading
        val refBrightness = estimateBodyReferenceBrightness(
            pixels = pixels,
            baseHue = baseHue,
            baseSat = baseSat,
            baseLum = baseLum,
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
            val minPaintVal = if (baseLum < 0.28f) 0.09f else 0.12f
            val lumaWeight = smoothstep(minPaintVal, minPaintVal + 0.09f, paintBrightness)
            if (lumaWeight <= 0.001f) continue

            // Protect colored non-body elements (taillights, amber indicators, vivid badges)
            // while allowing cool/warm studio skybox reflections on silver/white/gray metallic panels to tint cleanly
            val colorMask = if (baseIsNeutral) {
                val isTaillightRed = (hue < 26f || hue > 334f) && sat > 0.40f && lum < 0.65f
                val isAmberIndicator = (hue in 20f..56f) && sat > 0.42f && lum < 0.78f
                if (isTaillightRed || isAmberIndicator) {
                    0f
                } else {
                    val satLimit = if (baseSat > 0.08f) 0.44f else 0.40f
                    1f - smoothstep(0.22f, satLimit, sat)
                }
            } else {
                val hueDiff = circularHueDiff(hue, baseHue)
                val isTaillightRed = hue < 24f || hue > 338f
                val protectTaillight = if (isTaillightRed && sat > 0.60f && lum < 0.58f && baseHue in 150f..260f) {
                    0f
                } else {
                    1f
                }
                val hueMatch = 1f - smoothstep(30f, 62f, hueDiff)
                val neutralHighlightWeight = 1f - smoothstep(0.14f, 0.30f, sat)
                val highlightStrength = if (lum > 0.45f) neutralHighlightWeight else neutralHighlightWeight * 0.85f
                max(hueMatch, highlightStrength) * protectTaillight
            }

            if (colorMask <= 0.001f) continue

            // Keep only extreme mirror-clipped chrome highlights slightly desaturated on chromatic/dark coats
            val chromeGlint = if (!targetIsWhite) {
                smoothstep(0.955f, 0.995f, lum) * (1f - smoothstep(0.03f, 0.10f, sat)) * 0.22f
            } else {
                0f
            }

            val edgeAlphaWeight = smoothstep(185f, 240f, a.toFloat())
            val mask = (lumaWeight * colorMask * edgeAlphaWeight * (1f - chromeGlint)).coerceIn(0f, 1f)
            if (mask <= 0.001f) continue

            val rawShade = (paintBrightness / refBrightness).coerceIn(0.12f, 2.0f)

            var outR: Float
            var outG: Float
            var outB: Float

            if (targetIsWhite) {
                // High-key studio pearl white: bounce-lift midtones cleanly into bright white (228-255)
                // while retaining subtle cool crease definition so the car looks bright white, never muddy gray
                val norm = rawShade.coerceIn(0.12f, 1.0f)
                val lifted = norm.pow(0.42f)
                val highlightLift = if (rawShade > 1.0f) {
                    ((rawShade - 1.0f) / 0.5f).coerceIn(0f, 1f) * 0.03f
                } else {
                    0f
                }
                val whiteTone = (0.56f + 0.425f * lifted + highlightLift).coerceIn(0f, 1f)
                // Tiny cool tint in deeper recesses prevents warm/muddy gray appearance
                val recess = (1f - lifted) * 0.025f
                outR = (whiteTone * (1f - recess)).coerceIn(0f, 1f)
                outG = (whiteTone * (1f - recess * 0.4f)).coerceIn(0f, 1f)
                outB = whiteTone
            } else if (targetIsBlack) {
                val shade = 0.24f + 0.88f * rawShade.coerceIn(0.14f, 1.55f)
                outR = tr * shade
                outG = tg * shade
                outB = tb * shade
            } else {
                // Midtone-preserving curve keeps Red, Dark Blue, Silver, Light Gray, and Blue-Gray accurate
                // while soft highlight capping prevents single-channel clipping / hue shift
                val shade = if (rawShade <= 1.0f) {
                    val gamma = if (targetLum > 0.45f) 0.72f else 0.85f
                    0.22f + 0.86f * rawShade.coerceIn(0.12f, 1.0f).pow(gamma)
                } else {
                    1.08f + 0.22f * ((rawShade - 1.0f) / 0.90f).coerceIn(0f, 1f)
                }
                outR = tr * shade
                outG = tg * shade
                outB = tb * shade
            }

            // Glossy automotive clearcoat specular reflection on upper curvature ridges
            val specThreshold = if (targetIsWhite) refBrightness * 0.92f else refBrightness * 0.88f
            if (paintBrightness > specThreshold) {
                val normSpec = ((paintBrightness - specThreshold) / (1f - specThreshold).coerceAtLeast(0.08f)).coerceIn(0f, 1f)
                val specStrength = normSpec.pow(1.40f) * when {
                    targetIsBlack -> 0.68f
                    targetIsWhite -> 0.45f
                    targetLum > 0.50f -> 0.40f
                    else -> 0.48f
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
        baseLum: Float,
        baseIsNeutral: Boolean,
    ): Float {
        // Sample evenly across the image to locate the 68th percentile of body-paint brightness
        val hist = IntArray(64)
        var total = 0
        val minPb = if (baseLum < 0.35f) 0.12f else 0.18f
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
            if (pb < minPb || pb > 0.96f) continue
            val candidate = if (baseIsNeutral) {
                sat <= (if (baseSat > 0.08f) 0.28f else 0.24f)
            } else {
                circularHueDiff(rgbToHue(r, g, b), baseHue) <= 44f
            }
            if (candidate) {
                val bin = (pb * 63f).toInt().coerceIn(0, 63)
                hist[bin]++
                total++
            }
        }
        if (total < 40) return 0.65f
        val targetRank = (total * 0.68f).toInt()
        var accum = 0
        for (bin in 0..63) {
            accum += hist[bin]
            if (accum >= targetRank) {
                return ((bin + 0.5f) / 63f).coerceIn(0.24f, 0.88f)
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
