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
}
