package dev.caraalink.ui.car3d

import dev.caraalink.car.CarBodyStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

class Car3DMeshTest {

    @Test
    fun allBodyStylesBuildValidMeshesWithUnitNormals() {
        for (style in CarBodyStyle.entries) {
            val mesh = Car3DMeshFactory.getMesh(style)
            assertTrue("Expected vertices for $style", mesh.vertexCount > 100)
            assertTrue("Expected triangles for $style", mesh.triangleCount > 200)
            assertTrue("Bounding radius positive for $style", mesh.boundingRadius > 1.5f)
            assertEquals(mesh.vertexCount * 3, mesh.positions.size)
            assertEquals(mesh.vertexCount * 3, mesh.normals.size)
            assertEquals(mesh.triangleCount * 3, mesh.triIndices.size)

            for (i in 0 until mesh.vertexCount) {
                val o = i * 3
                val nx = mesh.normals[o]
                val ny = mesh.normals[o + 1]
                val nz = mesh.normals[o + 2]
                val len = sqrt(nx * nx + ny * ny + nz * nz)
                assertTrue("Normal at $i for $style should be unit length (got $len)", abs(len - 1f) < 0.01f)
            }
        }
    }

    @Test
    fun projectionProducesFiniteScreenCoordinatesAcrossFull360Orbit() {
        for (style in CarBodyStyle.entries) {
            val mesh = Car3DMeshFactory.getMesh(style)
            val buffers = Car3DRenderBuffers(mesh)
            for (yaw in 0 until 360 step 30) {
                for (pitch in listOf(-4f, 14f, 36f)) {
                    val visibleCount = Car3DProjector.projectAndShade(
                        mesh = mesh,
                        buffers = buffers,
                        width = 1080f,
                        height = 600f,
                        yawDeg = yaw.toFloat(),
                        pitchDeg = pitch,
                        zoom = 1.0f,
                        paintArgb = CarPaintColor.DARK_BLUE.argb,
                        lightsOn = true,
                    )
                    assertTrue("Visible triangles expected at yaw=$yaw pitch=$pitch for $style", visibleCount > 50)
                    for (i in 0 until visibleCount * 6) {
                        assertTrue("Projected vertex coordinate must be finite", buffers.outVerts[i].isFinite())
                    }
                    // Verify back-to-front ordering
                    for (k in 0 until visibleCount - 1) {
                        assertTrue(
                            "Triangles must be sorted back-to-front",
                            buffers.visibleDepths[k] >= buffers.visibleDepths[k + 1],
                        )
                    }
                }
            }
        }
    }

    @Test
    fun geelyEightColorPaletteShadesCleanlyAndResolvesLegacyKeys() {
        assertEquals(8, CarPaintColor.entries.size)
        val mesh = Car3DMeshFactory.getMesh(CarBodyStyle.SEDAN)
        val buffers = Car3DRenderBuffers(mesh)
        for (paint in CarPaintColor.entries) {
            val count = Car3DProjector.projectAndShade(
                mesh = mesh,
                buffers = buffers,
                width = 800f,
                height = 480f,
                yawDeg = 38f,
                pitchDeg = 13f,
                zoom = 1.0f,
                paintArgb = paint.argb,
                lightsOn = true,
            )
            assertTrue("Expected shaded triangles for $paint", count > 100)
        }
        assertEquals(CarPaintColor.RED, CarPaintColor.fromKey("red"))
        assertEquals(CarPaintColor.DARK_BLUE, CarPaintColor.fromKey("blue"))
        assertEquals(CarPaintColor.DARK_GRAY, CarPaintColor.fromKey("slate"))
        assertEquals(CarPaintColor.DARK_BLUE, CarPaintColor.fromKey(null))
    }

    @Test
    fun threeDShadingKeepsWhiteLuminousAndChromaticPaintsTrueToHue() {
        val mesh = Car3DMeshFactory.getMesh(CarBodyStyle.SUV)
        val buffers = Car3DRenderBuffers(mesh)

        fun collectBodyChannelAverages(paint: CarPaintColor): Triple<Double, Double, Double> {
            val count = Car3DProjector.projectAndShade(
                mesh = mesh,
                buffers = buffers,
                width = 900f,
                height = 520f,
                yawDeg = 38f,
                pitchDeg = 13f,
                zoom = 1.0f,
                paintArgb = paint.argb,
                lightsOn = true,
            )
            var sumR = 0L; var sumG = 0L; var sumB = 0L; var n = 0
            for (k in 0 until count) {
                val t = buffers.visibleTris[k]
                if (mesh.triMaterials[t] != Car3DMaterial.BODY) continue
                val co = k * 3
                for (v in 0..2) {
                    val argb = buffers.outColors[co + v]
                    sumR += (argb ushr 16) and 0xFF
                    sumG += (argb ushr 8) and 0xFF
                    sumB += argb and 0xFF
                    n++
                }
            }
            assertTrue("Expected visible BODY vertices", n > 30)
            return Triple(sumR.toDouble() / n, sumG.toDouble() / n, sumB.toDouble() / n)
        }

        val (wr, wg, wb) = collectBodyChannelAverages(CarPaintColor.WHITE)
        assertTrue("3D White body average must be crisp bright white, not gray ($wr,$wg,$wb)", wr >= 218.0 && wg >= 220.0 && wb >= 224.0)

        val (br, bg, bb) = collectBodyChannelAverages(CarPaintColor.DARK_BLUE)
        assertTrue("3D Dark Blue must stay distinctly blue ($br,$bg,$bb)", bb > br * 1.7 && bb > bg * 1.25)

        val (rr, rg, rb) = collectBodyChannelAverages(CarPaintColor.RED)
        assertTrue("3D Red must stay distinctly red ($rr,$rg,$rb)", rr > rg * 2.2 && rr > rb * 2.0)

        fun luma(p: CarPaintColor): Int {
            val r = (p.argb ushr 16) and 0xFF
            val g = (p.argb ushr 8) and 0xFF
            val b = p.argb and 0xFF
            return (0.2126 * r + 0.7152 * g + 0.0722 * b).toInt()
        }
        assertTrue(luma(CarPaintColor.WHITE) > luma(CarPaintColor.SILVER))
        assertTrue(luma(CarPaintColor.SILVER) > luma(CarPaintColor.LIGHT_GRAY))
        assertTrue(luma(CarPaintColor.LIGHT_GRAY) > luma(CarPaintColor.DARK_GRAY))
        assertTrue(luma(CarPaintColor.DARK_GRAY) > luma(CarPaintColor.BLACK))
    }

    @Test
    fun vertexPaintColorIsOpaqueWhiteAndHeroOrRearChasePaintsStayVibrant() {
        // Canvas.drawVertices multiplies vertex outColors by Paint.color when no Shader is set.
        // Paint() defaults to BLACK (0xFF000000), which collapses the entire 3D mesh to black.
        assertEquals(0xFFFFFFFF.toInt(), Car3DProjector.VERTEX_PAINT_COLOR)

        for (style in listOf(CarBodyStyle.SEDAN, CarBodyStyle.SUV)) {
            val mesh = Car3DMeshFactory.getMesh(style)
            val buffers = Car3DRenderBuffers(mesh)
            for ((yaw, pitch) in listOf(38f to 13f, 180f to 18f)) {
                val count = Car3DProjector.projectAndShade(
                    mesh = mesh,
                    buffers = buffers,
                    width = 960f,
                    height = 540f,
                    yawDeg = yaw,
                    pitchDeg = pitch,
                    zoom = 1.0f,
                    paintArgb = CarPaintColor.BLUE_GRAY.argb,
                    lightsOn = true,
                )
                var bodyVerts = 0
                var sumLuma = 0.0
                for (k in 0 until count) {
                    val t = buffers.visibleTris[k]
                    if (mesh.triMaterials[t] != Car3DMaterial.BODY) continue
                    val co = k * 3
                    for (v in 0..2) {
                        val argb = buffers.outColors[co + v]
                        assertEquals("Body vertex alpha must be opaque", 0xFF, (argb ushr 24) and 0xFF)
                        val r = (argb ushr 16) and 0xFF
                        val g = (argb ushr 8) and 0xFF
                        val b = argb and 0xFF
                        sumLuma += 0.2126 * r + 0.7152 * g + 0.0722 * b
                        bodyVerts++
                    }
                }
                assertTrue("Expected BODY vertices for $style at yaw=$yaw", bodyVerts > 20)
                val avgLuma = sumLuma / bodyVerts
                assertTrue("Expected bright non-black body shading for $style yaw=$yaw (got $avgLuma)", avgLuma > 75.0)
            }
        }
    }
}
