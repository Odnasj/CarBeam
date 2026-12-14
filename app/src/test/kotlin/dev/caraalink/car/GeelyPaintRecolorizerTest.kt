package dev.caraalink.car

import dev.caraalink.car.GeelyPaintRecolorizer.isNeutralPaint
import dev.caraalink.ui.car3d.CarPaintColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GeelyPaintRecolorizerTest {

    @Test
    fun recolorPreservesTransparencyShadowTiresAndTaillightsWhilePaintingBody() {
        // Construct a 10x10 synthetic car patch:
        // index 0: transparent bg
        // index 1: soft ground shadow (alpha=85)
        // index 2: dark tire
        // index 3: red taillight
        // indices 4..99: silver/light-gray body paint across shading levels
        val w = 10
        val h = 10
        val pixels = IntArray(w * h) { idx ->
            when (idx) {
                0 -> 0x00000000
                1 -> 0x55101010
                2 -> 0xFF141517.toInt()
                3 -> 0xFFE61919.toInt()
                in 4..19 -> 0xFFF3F5F7.toInt() // bright highlight
                else -> 0xFFC4C8CC.toInt()     // mid-tone metallic bodywork
            }
        }

        val redPixels = pixels.clone()
        GeelyPaintRecolorizer.recolorArgbPixels(
            pixels = redPixels,
            width = w,
            height = h,
            baseColorArgb = CarPaintColor.LIGHT_GRAY.argb,
            targetColorArgb = CarPaintColor.RED.argb,
            targetIsBlack = false,
            targetIsWhite = false,
            baseIsNeutral = CarPaintColor.LIGHT_GRAY.isNeutralPaint(),
        )

        // Transparent & drop-shadow untouched
        assertEquals(0x00000000, redPixels[0])
        assertEquals(0x55101010, redPixels[1])
        // Dark tire stays dark
        val tireR = (redPixels[2] ushr 16) and 0xFF
        val tireG = (redPixels[2] ushr 8) and 0xFF
        val tireB = redPixels[2] and 0xFF
        assertTrue("Tire should stay dark ($tireR,$tireG,$tireB)", tireR < 35 && tireG < 35 && tireB < 35)

        // Mid-tone body panel painted red
        val bodyC = redPixels[50]
        val bodyR = (bodyC ushr 16) and 0xFF
        val bodyG = (bodyC ushr 8) and 0xFF
        val bodyB = bodyC and 0xFF
        assertTrue("Red channel should dominate body ($bodyR,$bodyG,$bodyB)", bodyR > bodyG * 2 && bodyR > bodyB * 2)

        // Now paint to WHITE and check taillight stays red!
        val whitePixels = pixels.clone()
        GeelyPaintRecolorizer.recolorArgbPixels(
            pixels = whitePixels,
            width = w,
            height = h,
            baseColorArgb = CarPaintColor.SILVER.argb,
            targetColorArgb = CarPaintColor.WHITE.argb,
            targetIsBlack = false,
            targetIsWhite = true,
            baseIsNeutral = true,
        )
        val tlC = whitePixels[3]
        val tlR = (tlC ushr 16) and 0xFF
        val tlG = (tlC ushr 8) and 0xFF
        assertTrue("Taillight must stay red ($tlR,$tlG)", tlR > 200 && tlG < 45)
        val whiteBodyR = (whitePixels[50] ushr 16) and 0xFF
        val whiteBodyB = whitePixels[50] and 0xFF
        assertTrue("White body should stay bright ($whiteBodyR,$whiteBodyB)", whiteBodyR > 200 && whiteBodyB > 200)
    }

    @Test
    fun recolorSupportsChromaticBaseAndBlackFinishWithSpecularContrast() {
        val w = 10
        val h = 10
        // Chromatic red car base -> recolor to Black
        val pixels = IntArray(w * h) { idx ->
            when (idx) {
                0 -> 0xFF131416.toInt() // tire
                in 1..15 -> 0xFFFFEFEF.toInt() // glossy highlight
                else -> 0xFFB81D24.toInt() // red paint
            }
        }
        GeelyPaintRecolorizer.recolorArgbPixels(
            pixels = pixels,
            width = w,
            height = h,
            baseColorArgb = CarPaintColor.RED.argb,
            targetColorArgb = CarPaintColor.BLACK.argb,
            targetIsBlack = true,
            targetIsWhite = false,
            baseIsNeutral = CarPaintColor.RED.isNeutralPaint(),
        )

        val midBody = pixels[50]
        val midR = (midBody ushr 16) and 0xFF
        val midG = (midBody ushr 8) and 0xFF
        val midB = midBody and 0xFF
        assertTrue("Black mid-body should be dark neutral ($midR,$midG,$midB)", midR < 55 && midG < 55 && midB < 55)

        val specBody = pixels[5]
        val specR = (specBody ushr 16) and 0xFF
        assertTrue("Highlight on black body must stay brighter than midtone ($specR vs $midR)", specR > midR + 60)
    }

    @Test
    fun fallbackCandidateOrderExcludesTargetAndPrefersLightNeutralsFirst() {
        val forRed = Geely360Repository.fallbackCandidatesFor(CarPaintColor.RED)
        assertFalse(CarPaintColor.RED in forRed)
        assertEquals(CarPaintColor.entries.size - 1, forRed.size)
        assertEquals(CarPaintColor.LIGHT_GRAY, forRed.first())

        val forLightGray = Geely360Repository.fallbackCandidatesFor(CarPaintColor.LIGHT_GRAY)
        assertFalse(CarPaintColor.LIGHT_GRAY in forLightGray)
        assertEquals(CarPaintColor.SILVER, forLightGray.first())
    }

    @Test
    fun recolorToWhiteProducesBrightCrispWhiteAcrossShadedDoorsAndFenders() {
        assertTrue(GeelyPaintRecolorizer.ENGINE_VERSION >= 3)
        // Realistic studio silver car gradient: upper fender, mid door, lower shaded rocker, tire
        val w = 10
        val h = 10
        val pixels = IntArray(w * h) { idx ->
            when {
                idx < 5 -> 0xFF121315.toInt() // dark tire
                idx < 30 -> 0xFFD4D8DC.toInt() // bright upper panel
                idx < 75 -> 0xFF9EA4AA.toInt() // mid vertical door
                else -> 0xFF787E84.toInt() // lower shaded curve
            }
        }

        GeelyPaintRecolorizer.recolorArgbPixels(
            pixels = pixels,
            width = w,
            height = h,
            baseColorArgb = CarPaintColor.SILVER.argb,
            targetColorArgb = CarPaintColor.WHITE.argb,
            targetIsBlack = false,
            targetIsWhite = true,
            baseIsNeutral = CarPaintColor.SILVER.isNeutralPaint(),
        )

        val midDoor = pixels[50]
        val mr = (midDoor ushr 16) and 0xFF
        val mg = (midDoor ushr 8) and 0xFF
        val mb = midDoor and 0xFF
        assertTrue("White mid-door should stay bright crisp white ($mr,$mg,$mb)", mr >= 225 && mg >= 225 && mb >= 225)

        val upperFender = pixels[15]
        val ur = (upperFender ushr 16) and 0xFF
        val ub = upperFender and 0xFF
        assertTrue("White upper fender should approach pure white ($ur,$ub)", ur >= 242 && ub >= 242)

        val tireR = (pixels[1] ushr 16) and 0xFF
        assertTrue("Tire should stay dark ($tireR)", tireR < 35)
    }

    @Test
    fun recolorToDarkBluePreservesRichBlueChroma() {
        assertTrue(GeelyPaintRecolorizer.ENGINE_VERSION >= 4)
        val w = 10
        val h = 10
        val pixels = IntArray(w * h) { 0xFFB8BEC4.toInt() }
        GeelyPaintRecolorizer.recolorArgbPixels(
            pixels = pixels,
            width = w,
            height = h,
            baseColorArgb = CarPaintColor.LIGHT_GRAY.argb,
            targetColorArgb = CarPaintColor.DARK_BLUE.argb,
            targetIsBlack = false,
            targetIsWhite = false,
            baseIsNeutral = true,
        )
        val c = pixels[50]
        val r = (c ushr 16) and 0xFF
        val g = (c ushr 8) and 0xFF
        val b = c and 0xFF
        assertTrue("Dark blue should preserve clear blue chroma ($r,$g,$b)", b > r * 2 && b > g)
    }

    @Test
    fun recolorTintsCoolStudioReflectionsAndLowerCreasesWithoutGrayOrBlackPatches() {
        val w = 10
        val h = 10
        // Simulate studio silver car with:
        // - cool skybox reflection (sat ~0.27, blue-gray tint: 0xFFA2B6DC)
        // - very bright sunlit hood panel (0xFFEDF0F4)
        // - lower shaded rocker/crease (0xFF42464C)
        // - tire (0xFF121315), red taillight (0xFFE21818), amber blinker (0xFFE88A10)
        val pixels = IntArray(w * h) { idx ->
            when (idx) {
                0 -> 0xFF121315.toInt()
                1 -> 0xFFE21818.toInt()
                2 -> 0xFFE88A10.toInt()
                in 3..25 -> 0xFFA2B6DC.toInt() // cool skybox studio reflection on hood
                in 26..50 -> 0xFFEDF0F4.toInt() // bright painted upper panel
                else -> 0xFF42464C.toInt() // lower shaded crease
            }
        }

        GeelyPaintRecolorizer.recolorArgbPixels(
            pixels = pixels,
            width = w,
            height = h,
            baseColorArgb = CarPaintColor.SILVER.argb,
            targetColorArgb = CarPaintColor.RED.argb,
            targetIsBlack = false,
            targetIsWhite = false,
            baseIsNeutral = true,
        )

        // Cool studio reflection should paint cleanly red instead of staying bluish-gray
        val coolC = pixels[10]
        val coolR = (coolC ushr 16) and 0xFF
        val coolG = (coolC ushr 8) and 0xFF
        val coolB = coolC and 0xFF
        assertTrue("Cool reflection must tint red ($coolR,$coolG,$coolB)", coolR > coolG * 1.8 && coolR > coolB * 1.8)

        // Bright upper panel should not keep a heavy white veil
        val brightC = pixels[35]
        val brightR = (brightC ushr 16) and 0xFF
        val brightG = (brightC ushr 8) and 0xFF
        assertTrue("Bright upper panel must tint red ($brightR,$brightG)", brightR > brightG * 1.6)

        // Lower shaded crease should tint red rather than staying gray/black
        val creaseC = pixels[75]
        val creaseR = (creaseC ushr 16) and 0xFF
        val creaseB = creaseC and 0xFF
        assertTrue("Lower shaded crease should show red tint ($creaseR,$creaseB)", creaseR > creaseB * 1.7)

        // Tire, taillight, and amber blinker stay preserved
        val tireR = (pixels[0] ushr 16) and 0xFF
        assertTrue("Tire stays dark ($tireR)", tireR < 35)
        val tlR = (pixels[1] ushr 16) and 0xFF
        val tlG = (pixels[1] ushr 8) and 0xFF
        assertTrue("Taillight stays red ($tlR,$tlG)", tlR > 200 && tlG < 45)
        val amberR = (pixels[2] ushr 16) and 0xFF
        val amberG = (pixels[2] ushr 8) and 0xFF
        val amberB = pixels[2] and 0xFF
        assertTrue("Amber blinker stays amber ($amberR,$amberG,$amberB)", amberR > 190 && amberG in 100..170 && amberB < 50)
    }
}
