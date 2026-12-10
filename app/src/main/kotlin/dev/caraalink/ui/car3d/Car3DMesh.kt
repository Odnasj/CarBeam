package dev.caraalink.ui.car3d

import dev.caraalink.car.CarBodyStyle
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Lightweight 3D vector for automotive mesh generation and camera transforms.
 */
data class Vec3(val x: Float, val y: Float, val z: Float) {
    operator fun plus(o: Vec3) = Vec3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: Vec3) = Vec3(x - o.x, y - o.y, z - o.z)
    operator fun times(s: Float) = Vec3(x * s, y * s, z * s)

    fun dot(o: Vec3): Float = x * o.x + y * o.y + z * o.z

    fun cross(o: Vec3): Vec3 = Vec3(
        y * o.z - z * o.y,
        z * o.x - x * o.z,
        x * o.y - y * o.x,
    )

    fun length(): Float = sqrt(x * x + y * y + z * z)

    fun normalized(): Vec3 {
        val len = length()
        return if (len > 1e-6f) Vec3(x / len, y / len, z / len) else Vec3(0f, 1f, 0f)
    }
}

enum class Car3DMaterial {
    BODY,
    ROOF_GLASS,
    SIDE_GLASS,
    TRIM_DARK,
    TIRE,
    RIM,
    CALIPER,
    HEADLIGHT_LED,
    TAILLIGHT_LED,
    BED_LINER,
}

enum class CarPaintColor(
    val key: String,
    val labelRes: Int,
    val cdnSlug: String,
    val argb: Int,
    val isLightSwatch: Boolean = false,
) {
    SILVER("silver", dev.caraalink.R.string.car_paint_silver, "plata", 0xFFD4DBE2.toInt(), isLightSwatch = true),
    LIGHT_GRAY("light_gray", dev.caraalink.R.string.car_paint_light_gray, "gris-claro", 0xFFA9B2BC.toInt(), isLightSwatch = true),
    DARK_BLUE("dark_blue", dev.caraalink.R.string.car_paint_dark_blue, "azul-oscuro", 0xFF1A3A6E.toInt()),
    WHITE("white", dev.caraalink.R.string.car_paint_white, "blanco", 0xFFFFFFFF.toInt(), isLightSwatch = true),
    DARK_GRAY("dark_gray", dev.caraalink.R.string.car_paint_dark_gray, "gris-oscuro", 0xFF4B525A.toInt()),
    BLACK("black", dev.caraalink.R.string.car_paint_black, "negro", 0xFF0E1013.toInt()),
    RED("red", dev.caraalink.R.string.car_paint_red, "rojo", 0xFFD11924.toInt()),
    BLUE_GRAY("blue_gray", dev.caraalink.R.string.car_paint_blue_gray, "gris-azulado", 0xFF56748F.toInt()),
    ;

    companion object {
        fun fromKey(raw: String?): CarPaintColor {
            val clean = raw?.trim()?.lowercase() ?: return DARK_BLUE
            entries.firstOrNull { it.key == clean }?.let { return it }
            return when (clean) {
                "blue" -> DARK_BLUE
                "slate" -> DARK_GRAY
                "teal" -> BLUE_GRAY
                else -> DARK_BLUE
            }
        }
    }
}

/**
 * Indexed triangle storing smoothed per-corner vertex normals for Gouraud shading.
 */
class Car3DMesh(
    val style: CarBodyStyle,
    val positions: FloatArray, // x, y, z per vertex (stride 3)
    val normals: FloatArray,   // nx, ny, nz per vertex (stride 3)
    val triIndices: IntArray,  // i0, i1, i2 per triangle (stride 3)
    val triMaterials: Array<Car3DMaterial>,
    val boundingRadius: Float,
    val halfLength: Float,
    val halfWidth: Float,
) {
    val vertexCount: Int get() = positions.size / 3
    val triangleCount: Int get() = triMaterials.size
}

private data class RawVertex(
    val pos: Vec3,
    val smoothGroup: Int,
)

private data class RawTri(
    val v0: Int,
    val v1: Int,
    val v2: Int,
    val material: Car3DMaterial,
    val faceNormal: Vec3,
    val area: Float,
)

private class MeshBuilder {
    private val vertices = ArrayList<RawVertex>(2048)
    private val tris = ArrayList<RawTri>(2048)
    private val dedup = HashMap<Long, Int>(2048)

    private fun quantKey(p: Vec3, group: Int): Long {
        val qx = (p.x * 1000f).toInt().toLong() and 0xFFFFFL
        val qy = (p.y * 1000f).toInt().toLong() and 0xFFFFFL
        val qz = (p.z * 1000f).toInt().toLong() and 0xFFFFFL
        val g = (group.toLong() and 0xFL)
        return (g shl 60) or (qx shl 40) or (qy shl 20) or qz
    }

    private fun vertexIndex(p: Vec3, smoothGroup: Int): Int {
        if (smoothGroup <= 0) {
            val idx = vertices.size
            vertices.add(RawVertex(p, smoothGroup))
            return idx
        }
        val key = quantKey(p, smoothGroup)
        val existing = dedup[key]
        if (existing != null) return existing
        val idx = vertices.size
        vertices.add(RawVertex(p, smoothGroup))
        dedup[key] = idx
        return idx
    }

    fun addTri(
        a: Vec3,
        b: Vec3,
        c: Vec3,
        material: Car3DMaterial,
        expectedOutward: Vec3,
        smoothGroup: Int = 1,
    ) {
        val cross = (b - a).cross(c - a)
        val len = cross.length()
        if (len < 1e-6f) return
        val flip = cross.dot(expectedOutward) < 0f
        val p0 = a
        val p1 = if (flip) c else b
        val p2 = if (flip) b else c
        val n = (p1 - p0).cross(p2 - p0).normalized()
        val i0 = vertexIndex(p0, smoothGroup)
        val i1 = vertexIndex(p1, smoothGroup)
        val i2 = vertexIndex(p2, smoothGroup)
        tris.add(RawTri(i0, i1, i2, material, n, len * 0.5f))
    }

    fun addQuad(
        a: Vec3,
        b: Vec3,
        c: Vec3,
        d: Vec3,
        material: Car3DMaterial,
        expectedOutward: Vec3,
        smoothGroup: Int = 1,
    ) {
        addTri(a, b, c, material, expectedOutward, smoothGroup)
        addTri(a, c, d, material, expectedOutward, smoothGroup)
    }

    fun build(style: CarBodyStyle, halfLength: Float, halfWidth: Float): Car3DMesh {
        val nCount = vertices.size
        val accumX = FloatArray(nCount)
        val accumY = FloatArray(nCount)
        val accumZ = FloatArray(nCount)

        for (t in tris) {
            val w = max(t.area, 1e-4f)
            val nx = t.faceNormal.x * w
            val ny = t.faceNormal.y * w
            val nz = t.faceNormal.z * w
            accumX[t.v0] += nx; accumY[t.v0] += ny; accumZ[t.v0] += nz
            accumX[t.v1] += nx; accumY[t.v1] += ny; accumZ[t.v1] += nz
            accumX[t.v2] += nx; accumY[t.v2] += ny; accumZ[t.v2] += nz
        }

        val posOut = FloatArray(nCount * 3)
        val normOut = FloatArray(nCount * 3)
        var maxR2 = 0f

        for (i in 0 until nCount) {
            val p = vertices[i].pos
            val o = i * 3
            posOut[o] = p.x
            posOut[o + 1] = p.y
            posOut[o + 2] = p.z
            val r2 = p.x * p.x + p.y * p.y + p.z * p.z
            if (r2 > maxR2) maxR2 = r2

            val nx = accumX[i]
            val ny = accumY[i]
            val nz = accumZ[i]
            val len = sqrt(nx * nx + ny * ny + nz * nz)
            if (len > 1e-6f) {
                normOut[o] = nx / len
                normOut[o + 1] = ny / len
                normOut[o + 2] = nz / len
            } else {
                normOut[o] = 0f
                normOut[o + 1] = 1f
                normOut[o + 2] = 0f
            }
        }

        val idxOut = IntArray(tris.size * 3)
        val matOut = Array(tris.size) { Car3DMaterial.BODY }
        for (i in tris.indices) {
            val t = tris[i]
            val o = i * 3
            idxOut[o] = t.v0
            idxOut[o + 1] = t.v1
            idxOut[o + 2] = t.v2
            matOut[i] = t.material
        }

        return Car3DMesh(
            style = style,
            positions = posOut,
            normals = normOut,
            triIndices = idxOut,
            triMaterials = matOut,
            boundingRadius = sqrt(maxR2),
            halfLength = halfLength,
            halfWidth = halfWidth,
        )
    }
}

private enum class ZoneKind {
    HOOD,
    WINDSHIELD,
    ROOF_CABIN,
    REAR_GLASS,
    TRUNK,
    PICKUP_BED,
}

private data class Station(
    val z: Float,
    val yFloor: Float,
    val yLower: Float,
    val yBelt: Float,
    val yShoulder: Float,
    val yCrown: Float,
    val wLower: Float,
    val wFender: Float,
    val wBelt: Float,
    val wRoof: Float,
    val zone: ZoneKind,
    val inWheelWell: Boolean = false,
)

private data class StyleSpec(
    val halfLength: Float,
    val halfWidth: Float,
    val roofHeight: Float,
    val groundClearance: Float,
    val wheelRadius: Float,
    val wheelWidth: Float,
    val frontAxleZ: Float,
    val rearAxleZ: Float,
    val hoodEndZ: Float,
    val windshieldEndZ: Float,
    val cabinEndZ: Float,
    val rearGlassEndZ: Float,
    val beltHeight: Float,
    val hoodHeight: Float,
    val tailHeight: Float,
    val cabinWidthRatio: Float,
    val isPickup: Boolean = false,
    val hasRearWing: Boolean = false,
)

object Car3DMeshFactory {

    private val cache = HashMap<CarBodyStyle, Car3DMesh>()

    fun getMesh(style: CarBodyStyle): Car3DMesh = synchronized(cache) {
        cache.getOrPut(style) { buildCar3DMesh(style) }
    }

    private fun specFor(style: CarBodyStyle): StyleSpec = when (style) {
        CarBodyStyle.SEDAN -> StyleSpec(
            halfLength = 2.38f,
            halfWidth = 0.94f,
            roofHeight = 1.42f,
            groundClearance = 0.16f,
            wheelRadius = 0.34f,
            wheelWidth = 0.25f,
            frontAxleZ = -1.46f,
            rearAxleZ = 1.42f,
            hoodEndZ = -0.82f,
            windshieldEndZ = -0.18f,
            cabinEndZ = 0.72f,
            rearGlassEndZ = 1.66f,
            beltHeight = 0.94f,
            hoodHeight = 0.78f,
            tailHeight = 0.98f,
            cabinWidthRatio = 0.75f,
        )
        CarBodyStyle.SUV -> StyleSpec(
            halfLength = 2.38f,
            halfWidth = 0.98f,
            roofHeight = 1.68f,
            groundClearance = 0.22f,
            wheelRadius = 0.38f,
            wheelWidth = 0.27f,
            frontAxleZ = -1.45f,
            rearAxleZ = 1.40f,
            hoodEndZ = -0.86f,
            windshieldEndZ = -0.28f,
            cabinEndZ = 1.46f,
            rearGlassEndZ = 2.12f,
            beltHeight = 1.08f,
            hoodHeight = 0.94f,
            tailHeight = 1.12f,
            cabinWidthRatio = 0.79f,
        )
        CarBodyStyle.HATCHBACK -> StyleSpec(
            halfLength = 2.12f,
            halfWidth = 0.91f,
            roofHeight = 1.48f,
            groundClearance = 0.16f,
            wheelRadius = 0.33f,
            wheelWidth = 0.24f,
            frontAxleZ = -1.30f,
            rearAxleZ = 1.24f,
            hoodEndZ = -0.78f,
            windshieldEndZ = -0.22f,
            cabinEndZ = 1.12f,
            rearGlassEndZ = 1.88f,
            beltHeight = 0.95f,
            hoodHeight = 0.80f,
            tailHeight = 1.00f,
            cabinWidthRatio = 0.77f,
        )
        CarBodyStyle.PICKUP -> StyleSpec(
            halfLength = 2.58f,
            halfWidth = 1.01f,
            roofHeight = 1.76f,
            groundClearance = 0.25f,
            wheelRadius = 0.41f,
            wheelWidth = 0.29f,
            frontAxleZ = -1.56f,
            rearAxleZ = 1.42f,
            hoodEndZ = -0.94f,
            windshieldEndZ = -0.42f,
            cabinEndZ = 0.56f,
            rearGlassEndZ = 0.64f,
            beltHeight = 1.15f,
            hoodHeight = 1.03f,
            tailHeight = 1.16f,
            cabinWidthRatio = 0.80f,
            isPickup = true,
        )
        CarBodyStyle.SPORT -> StyleSpec(
            halfLength = 2.34f,
            halfWidth = 0.99f,
            roofHeight = 1.26f,
            groundClearance = 0.13f,
            wheelRadius = 0.34f,
            wheelWidth = 0.28f,
            frontAxleZ = -1.42f,
            rearAxleZ = 1.38f,
            hoodEndZ = -0.72f,
            windshieldEndZ = -0.05f,
            cabinEndZ = 0.68f,
            rearGlassEndZ = 1.62f,
            beltHeight = 0.84f,
            hoodHeight = 0.67f,
            tailHeight = 0.91f,
            cabinWidthRatio = 0.71f,
            hasRearWing = true,
        )
    }

    private fun buildStations(spec: StyleSpec): List<Station> {
        val zFront = -spec.halfLength
        val zRear = spec.halfLength
        val wr = spec.wheelRadius * 1.14f

        val rawZ = listOf(
            zFront,
            zFront + 0.14f,
            spec.frontAxleZ - wr,
            spec.frontAxleZ - wr * 0.45f,
            spec.frontAxleZ + wr * 0.45f,
            spec.frontAxleZ + wr,
            spec.hoodEndZ,
            (spec.hoodEndZ + spec.windshieldEndZ) * 0.5f,
            spec.windshieldEndZ,
            (spec.windshieldEndZ + spec.cabinEndZ) * 0.35f,
            (spec.windshieldEndZ + spec.cabinEndZ) * 0.72f,
            spec.cabinEndZ,
            spec.rearGlassEndZ,
            spec.rearAxleZ - wr,
            spec.rearAxleZ - wr * 0.45f,
            spec.rearAxleZ + wr * 0.45f,
            spec.rearAxleZ + wr,
            zRear - 0.16f,
            zRear,
        ).distinct().sorted()

        return rawZ.map { z ->
            val tFront = ((z - zFront) / (spec.hoodEndZ - zFront)).coerceIn(0f, 1f)
            val tRear = ((zRear - z) / 0.38f).coerceIn(0f, 1f)

            // Plan-view width taper at nose and tail, muscular fender swells over axles
            val noseTaper = 0.74f + 0.26f * sin(tFront * (PI.toFloat() * 0.5f))
            val tailTaper = 0.82f + 0.18f * sin(tRear * (PI.toFloat() * 0.5f))
            val fDist = abs(z - spec.frontAxleZ)
            val rDist = abs(z - spec.rearAxleZ)
            val frontFlare = if (fDist < wr * 1.1f) 0.045f * cos((fDist / (wr * 1.1f)) * (PI.toFloat() * 0.5f)) else 0f
            val rearFlare = if (rDist < wr * 1.1f) 0.055f * cos((rDist / (wr * 1.1f)) * (PI.toFloat() * 0.5f)) else 0f

            val inFrontWell = fDist <= wr * 0.88f
            val inRearWell = rDist <= wr * 0.88f
            val inWell = inFrontWell || inRearWell

            val wBelt = spec.halfWidth * min(noseTaper, tailTaper) + max(frontFlare, rearFlare)
            val wFender = wBelt * 0.985f
            val wLower = if (inWell) {
                (spec.halfWidth - spec.wheelWidth - 0.07f).coerceAtLeast(0.50f)
            } else {
                wBelt * 0.90f
            }
            val wRoof = wBelt * spec.cabinWidthRatio

            val zone = when {
                z <= spec.hoodEndZ -> ZoneKind.HOOD
                z <= spec.windshieldEndZ -> ZoneKind.WINDSHIELD
                z <= spec.cabinEndZ -> ZoneKind.ROOF_CABIN
                spec.isPickup && z > spec.rearGlassEndZ -> ZoneKind.PICKUP_BED
                z <= spec.rearGlassEndZ -> ZoneKind.REAR_GLASS
                else -> ZoneKind.TRUNK
            }

            // Ground clearance rises smoothly at front splitter and rear diffuser and over wheel arches
            val frontLift = if (z < spec.frontAxleZ - wr) (spec.frontAxleZ - wr - z) * 0.10f else 0f
            val rearLift = if (z > spec.rearAxleZ + wr) (z - (spec.rearAxleZ + wr)) * 0.14f else 0f
            val archCutout = when {
                inFrontWell -> {
                    val u = (fDist / (wr * 0.92f)).coerceIn(0f, 1f)
                    spec.wheelRadius * 1.14f * sqrt(max(0f, 1f - u * u))
                }
                inRearWell -> {
                    val u = (rDist / (wr * 0.92f)).coerceIn(0f, 1f)
                    spec.wheelRadius * 1.14f * sqrt(max(0f, 1f - u * u))
                }
                else -> 0f
            }

            val yFloor = spec.groundClearance + frontLift + rearLift
            val yLower = max(yFloor + 0.11f, archCutout + 0.04f)
            val beltSlope = ((z - zFront) / (2f * spec.halfLength)).coerceIn(0f, 1f)
            val yBelt = spec.beltHeight - 0.06f * (1f - beltSlope)

            val (yShoulder, yCrown) = when (zone) {
                ZoneKind.HOOD -> {
                    val h = (spec.hoodHeight - 0.15f * (1f - tFront)) + 0.05f * tFront
                    val yS = max(yBelt * 0.96f, h)
                    yS to (yS + 0.04f)
                }
                ZoneKind.WINDSHIELD -> {
                    val u = ((z - spec.hoodEndZ) / (spec.windshieldEndZ - spec.hoodEndZ)).coerceIn(0f, 1f)
                    val hoodStart = spec.hoodHeight + 0.05f
                    val yS = hoodStart + (spec.roofHeight - 0.03f - hoodStart) * u
                    yS to (yS + 0.035f)
                }
                ZoneKind.ROOF_CABIN -> {
                    val u = ((z - spec.windshieldEndZ) / max(0.1f, spec.cabinEndZ - spec.windshieldEndZ)).coerceIn(0f, 1f)
                    val arch = sin(u * PI.toFloat()) * 0.025f
                    (spec.roofHeight - 0.02f + arch) to (spec.roofHeight + 0.03f + arch)
                }
                ZoneKind.REAR_GLASS -> {
                    val u = ((z - spec.cabinEndZ) / max(0.05f, spec.rearGlassEndZ - spec.cabinEndZ)).coerceIn(0f, 1f)
                    val yS = (spec.roofHeight - 0.02f) * (1f - u) + spec.tailHeight * u
                    yS to (yS + 0.025f)
                }
                ZoneKind.PICKUP_BED -> {
                    // Bed wall rim stays at beltline; bed floor is carved inside separately
                    yBelt to yBelt
                }
                ZoneKind.TRUNK -> {
                    val u = ((z - spec.rearGlassEndZ) / max(0.08f, zRear - spec.rearGlassEndZ)).coerceIn(0f, 1f)
                    val yS = spec.tailHeight - 0.04f * u
                    yS to (yS + 0.02f * (1f - u))
                }
            }

            Station(
                z = z,
                yFloor = yFloor,
                yLower = min(yLower, yBelt - 0.08f),
                yBelt = yBelt,
                yShoulder = max(yShoulder, yBelt + 0.01f),
                yCrown = max(yCrown, yShoulder + 0.01f),
                wLower = wLower,
                wFender = wFender,
                wBelt = wBelt,
                wRoof = if (zone == ZoneKind.HOOD || zone == ZoneKind.TRUNK || zone == ZoneKind.PICKUP_BED) {
                    wBelt * 0.78f
                } else {
                    wRoof
                },
                zone = zone,
                inWheelWell = inWell,
            )
        }
    }

    private fun buildCar3DMesh(style: CarBodyStyle): Car3DMesh {
        val spec = specFor(style)
        val stations = buildStations(spec)
        val mb = MeshBuilder()

        // 1. Loft body shell across stations
        for (i in 0 until stations.size - 1) {
            val a = stations[i]
            val b = stations[i + 1]
            val midZ = (a.z + b.z) * 0.5f

            val segmentZone = when {
                a.zone == ZoneKind.HOOD && b.zone == ZoneKind.HOOD -> ZoneKind.HOOD
                b.zone == ZoneKind.WINDSHIELD || a.zone == ZoneKind.WINDSHIELD && b.zone == ZoneKind.ROOF_CABIN -> ZoneKind.WINDSHIELD
                a.zone == ZoneKind.ROOF_CABIN && b.zone == ZoneKind.ROOF_CABIN -> ZoneKind.ROOF_CABIN
                a.zone == ZoneKind.PICKUP_BED || b.zone == ZoneKind.PICKUP_BED -> ZoneKind.PICKUP_BED
                a.zone == ZoneKind.REAR_GLASS || b.zone == ZoneKind.REAR_GLASS -> ZoneKind.REAR_GLASS
                else -> ZoneKind.TRUNK
            }

            val topCenterMat = when (segmentZone) {
                ZoneKind.WINDSHIELD, ZoneKind.ROOF_CABIN -> Car3DMaterial.ROOF_GLASS
                ZoneKind.REAR_GLASS -> if (spec.isPickup) Car3DMaterial.BODY else Car3DMaterial.ROOF_GLASS
                ZoneKind.PICKUP_BED -> Car3DMaterial.BED_LINER
                else -> Car3DMaterial.BODY
            }
            val sideUpperMat = when (segmentZone) {
                ZoneKind.WINDSHIELD, ZoneKind.ROOF_CABIN -> Car3DMaterial.SIDE_GLASS
                ZoneKind.REAR_GLASS -> if (spec.isPickup) Car3DMaterial.BODY else Car3DMaterial.SIDE_GLASS
                else -> Car3DMaterial.BODY
            }

            // Build right (+1) and left (-1) sides symmetrically
            for (side in intArrayOf(1, -1)) {
                val sx = side.toFloat()

                // Lower floor / rocker
                val a0 = Vec3(0f, a.yFloor, a.z)
                val b0 = Vec3(0f, b.yFloor, b.z)
                val a1 = Vec3(sx * a.wLower, a.yFloor + 0.02f, a.z)
                val b1 = Vec3(sx * b.wLower, b.yFloor + 0.02f, b.z)

                val a2 = Vec3(sx * a.wFender, a.yLower, a.z)
                val b2 = Vec3(sx * b.wFender, b.yLower, b.z)

                val a3 = Vec3(sx * a.wBelt, a.yBelt, a.z)
                val b3 = Vec3(sx * b.wBelt, b.yBelt, b.z)

                val a4 = Vec3(sx * a.wRoof, a.yShoulder, a.z)
                val b4 = Vec3(sx * b.wRoof, b.yShoulder, b.z)

                val a5 = Vec3(0f, a.yCrown, a.z)
                val b5 = Vec3(0f, b.yCrown, b.z)

                // Underbody
                mb.addQuad(a0, b0, b1, a1, Car3DMaterial.TRIM_DARK, Vec3(0f, -1f, 0f), smoothGroup = 0)

                // Lower skirt / inner wheel arch
                val lowerMat = if (a.inWheelWell || b.inWheelWell) Car3DMaterial.TRIM_DARK else Car3DMaterial.TRIM_DARK
                mb.addQuad(a1, b1, b2, a2, lowerMat, Vec3(sx * 0.85f, -0.5f, 0f), smoothGroup = 2)

                // Main sculpted door / fender body side
                mb.addQuad(a2, b2, b3, a3, Car3DMaterial.BODY, Vec3(sx, 0.18f, 0f), smoothGroup = 1)

                if (segmentZone == ZoneKind.PICKUP_BED) {
                    // Pickup cargo bed walls + recessed bed floor
                    val bedWallThick = 0.11f
                    val bedFloorY = a.yBelt - 0.36f
                    val aBedRimInner = Vec3(sx * (a.wBelt - bedWallThick), a.yBelt, a.z)
                    val bBedRimInner = Vec3(sx * (b.wBelt - bedWallThick), b.yBelt, b.z)
                    val aBedFloorEdge = Vec3(sx * (a.wBelt - bedWallThick), bedFloorY, a.z)
                    val bBedFloorEdge = Vec3(sx * (b.wBelt - bedWallThick), bedFloorY, b.z)
                    val aBedCenter = Vec3(0f, bedFloorY, a.z)
                    val bBedCenter = Vec3(0f, bedFloorY, b.z)

                    // Top rim of bed wall
                    mb.addQuad(a3, b3, bBedRimInner, aBedRimInner, Car3DMaterial.BODY, Vec3(0f, 1f, 0f), smoothGroup = 0)
                    // Inner vertical wall of bed
                    mb.addQuad(aBedRimInner, bBedRimInner, bBedFloorEdge, aBedFloorEdge, Car3DMaterial.BED_LINER, Vec3(-sx, 0.2f, 0f), smoothGroup = 0)
                    // Bed floor
                    mb.addQuad(aBedFloorEdge, bBedFloorEdge, bBedCenter, aBedCenter, Car3DMaterial.BED_LINER, Vec3(0f, 1f, 0f), smoothGroup = 0)
                } else {
                    // Greenhouse / side glass / hood / trunk shoulder
                    val upperGroup = if (sideUpperMat == Car3DMaterial.SIDE_GLASS) 3 else 1
                    mb.addQuad(a3, b3, b4, a4, sideUpperMat, Vec3(sx * 0.72f, 0.68f, 0f), smoothGroup = upperGroup)

                    // Roof / Hood / Trunk crown (with subtle side rail for cabin glass roof)
                    if (segmentZone == ZoneKind.ROOF_CABIN) {
                        val aRail = Vec3(sx * (a.wRoof * 0.84f), a.yShoulder + 0.018f, a.z)
                        val bRail = Vec3(sx * (b.wRoof * 0.84f), b.yShoulder + 0.018f, b.z)
                        mb.addQuad(a4, b4, bRail, aRail, Car3DMaterial.BODY, Vec3(sx * 0.25f, 0.96f, 0f), smoothGroup = 1)
                        mb.addQuad(aRail, bRail, b5, a5, topCenterMat, Vec3(0f, 1f, 0f), smoothGroup = 4)
                    } else {
                        val topGroup = if (topCenterMat == Car3DMaterial.ROOF_GLASS) 4 else 1
                        val zHint = when (segmentZone) {
                            ZoneKind.WINDSHIELD -> -0.55f
                            ZoneKind.REAR_GLASS -> 0.45f
                            else -> if (midZ < 0f) -0.15f else 0.1f
                        }
                        mb.addQuad(a4, b4, b5, a5, topCenterMat, Vec3(sx * 0.12f, 0.92f, zHint), smoothGroup = topGroup)
                    }
                }
            }
        }

        // 2. Pickup rear cab bulkhead wall if pickup
        if (spec.isPickup) {
            val cabEnd = stations.firstOrNull { it.zone == ZoneKind.ROOF_CABIN && abs(it.z - spec.cabinEndZ) < 0.2f }
                ?: stations.first { it.z >= spec.cabinEndZ }
            val bedFloorY = cabEnd.yBelt - 0.36f
            for (side in intArrayOf(1, -1)) {
                val sx = side.toFloat()
                val p0 = Vec3(0f, cabEnd.yCrown, cabEnd.z)
                val p1 = Vec3(sx * cabEnd.wRoof, cabEnd.yShoulder, cabEnd.z)
                val p2 = Vec3(sx * cabEnd.wBelt, cabEnd.yBelt, cabEnd.z)
                val p3 = Vec3(0f, cabEnd.yBelt, cabEnd.z)
                mb.addQuad(p0, p1, p2, p3, Car3DMaterial.SIDE_GLASS, Vec3(0f, 0.1f, 1f), smoothGroup = 0)

                val b0 = Vec3(0f, cabEnd.yBelt, cabEnd.z)
                val b1 = Vec3(sx * (cabEnd.wBelt - 0.11f), cabEnd.yBelt, cabEnd.z)
                val b2 = Vec3(sx * (cabEnd.wBelt - 0.11f), bedFloorY, cabEnd.z)
                val b3 = Vec3(0f, bedFloorY, cabEnd.z)
                mb.addQuad(b0, b1, b2, b3, Car3DMaterial.BED_LINER, Vec3(0f, 0f, 1f), smoothGroup = 0)
            }
        }

        // 3. Front fascia + lower aero splitter + full-width cyan EV LED lightbar
        val front = stations.first()
        for (side in intArrayOf(1, -1)) {
            val sx = side.toFloat()
            val f0 = Vec3(0f, front.yFloor, front.z)
            val f1 = Vec3(sx * front.wLower, front.yFloor + 0.02f, front.z)
            val f2 = Vec3(sx * front.wFender, front.yLower, front.z)
            val f2b = Vec3(0f, front.yLower, front.z - 0.04f)
            mb.addQuad(f0, f1, f2, f2b, Car3DMaterial.TRIM_DARK, Vec3(0f, -0.1f, -1f), smoothGroup = 0)

            val f3 = Vec3(sx * front.wBelt, front.yBelt, front.z)
            val f3b = Vec3(0f, front.yBelt, front.z - 0.05f)
            mb.addQuad(f2b, f2, f3, f3b, Car3DMaterial.BODY, Vec3(sx * 0.15f, 0.05f, -1f), smoothGroup = 1)

            val f4 = Vec3(sx * front.wRoof, front.yShoulder, front.z)
            val f5 = Vec3(0f, front.yCrown, front.z - 0.02f)
            mb.addQuad(f3b, f3, f4, f5, Car3DMaterial.BODY, Vec3(sx * 0.12f, 0.35f, -1f), smoothGroup = 1)

            // Front EV LED lightbar strip hovering cleanly 1cm proud of fascia
            val ledYLow = front.yBelt - 0.03f
            val ledYHigh = front.yBelt + 0.025f
            val ledZ = front.z - 0.052f
            val l0 = Vec3(0f, ledYLow, ledZ)
            val l1 = Vec3(sx * (front.wBelt * 0.92f), ledYLow + 0.01f, front.z - 0.012f)
            val l2 = Vec3(sx * (front.wBelt * 0.90f), ledYHigh + 0.01f, front.z - 0.012f)
            val l3 = Vec3(0f, ledYHigh, ledZ)
            mb.addQuad(l0, l1, l2, l3, Car3DMaterial.HEADLIGHT_LED, Vec3(sx * 0.1f, 0f, -1f), smoothGroup = 5)
        }

        // 4. Rear fascia + diffuser + full-width crimson LED tail lightbar
        val rear = stations.last()
        for (side in intArrayOf(1, -1)) {
            val sx = side.toFloat()
            val r0 = Vec3(0f, rear.yFloor, rear.z)
            val r1 = Vec3(sx * rear.wLower, rear.yFloor + 0.02f, rear.z)
            val r2 = Vec3(sx * rear.wFender, rear.yLower, rear.z)
            val r2b = Vec3(0f, rear.yLower, rear.z + 0.03f)
            mb.addQuad(r0, r1, r2, r2b, Car3DMaterial.TRIM_DARK, Vec3(0f, -0.1f, 1f), smoothGroup = 0)

            val r3 = Vec3(sx * rear.wBelt, rear.yBelt, rear.z)
            val r3b = Vec3(0f, rear.yBelt, rear.z + 0.04f)
            mb.addQuad(r2b, r2, r3, r3b, Car3DMaterial.BODY, Vec3(sx * 0.12f, 0.05f, 1f), smoothGroup = 1)

            if (!spec.isPickup) {
                val r4 = Vec3(sx * rear.wRoof, rear.yShoulder, rear.z)
                val r5 = Vec3(0f, rear.yCrown, rear.z + 0.02f)
                mb.addQuad(r3b, r3, r4, r5, Car3DMaterial.BODY, Vec3(sx * 0.1f, 0.25f, 1f), smoothGroup = 1)
            }

            val tailLow = rear.yBelt - 0.025f
            val tailHigh = rear.yBelt + 0.025f
            val t0 = Vec3(0f, tailLow, rear.z + 0.045f)
            val t1 = Vec3(sx * (rear.wBelt * 0.92f), tailLow + 0.008f, rear.z + 0.014f)
            val t2 = Vec3(sx * (rear.wBelt * 0.91f), tailHigh + 0.008f, rear.z + 0.014f)
            val t3 = Vec3(0f, tailHigh, rear.z + 0.045f)
            mb.addQuad(t0, t1, t2, t3, Car3DMaterial.TAILLIGHT_LED, Vec3(sx * 0.1f, 0f, 1f), smoothGroup = 6)
        }

        // 5. Optional Sport Coupe rear aero wing
        if (spec.hasRearWing) {
            val wingZ = spec.halfLength - 0.16f
            val wingY = spec.tailHeight + 0.14f
            val wingHalfW = spec.halfWidth * 0.78f
            for (side in intArrayOf(1, -1)) {
                val sx = side.toFloat()
                // Wing blade
                val w0 = Vec3(0f, wingY, wingZ - 0.10f)
                val w1 = Vec3(sx * wingHalfW, wingY + 0.02f, wingZ - 0.07f)
                val w2 = Vec3(sx * wingHalfW, wingY + 0.04f, wingZ + 0.09f)
                val w3 = Vec3(0f, wingY + 0.02f, wingZ + 0.07f)
                mb.addQuad(w0, w1, w2, w3, Car3DMaterial.TRIM_DARK, Vec3(0f, 1f, 0f), smoothGroup = 0)
                // Support pylon
                val px = sx * (wingHalfW * 0.45f)
                val p0 = Vec3(px - 0.03f, spec.tailHeight - 0.02f, wingZ - 0.04f)
                val p1 = Vec3(px + 0.03f, spec.tailHeight - 0.02f, wingZ - 0.04f)
                val p2 = Vec3(px + 0.03f, wingY + 0.01f, wingZ + 0.02f)
                val p3 = Vec3(px - 0.03f, wingY + 0.01f, wingZ + 0.02f)
                mb.addQuad(p0, p1, p2, p3, Car3DMaterial.TRIM_DARK, Vec3(sx, 0f, 0f), smoothGroup = 0)
            }
        }

        // 6. Sculpted aerodynamic 3D Side Mirrors
        val mirrorZ = spec.hoodEndZ + 0.24f
        val mirrorY = spec.beltHeight + 0.07f
        for (side in intArrayOf(1, -1)) {
            val sx = side.toFloat()
            val baseX = spec.halfWidth * 0.90f
            val tipX = spec.halfWidth + 0.15f
            val m0 = Vec3(sx * baseX, mirrorY - 0.03f, mirrorZ - 0.04f)
            val m1 = Vec3(sx * tipX, mirrorY - 0.01f, mirrorZ + 0.03f)
            val m2 = Vec3(sx * tipX, mirrorY + 0.06f, mirrorZ + 0.06f)
            val m3 = Vec3(sx * baseX, mirrorY + 0.04f, mirrorZ - 0.01f)
            mb.addQuad(m0, m1, m2, m3, Car3DMaterial.BODY, Vec3(0f, 0.3f, -1f), smoothGroup = 0)
            mb.addQuad(m0, m1, m2, m3, Car3DMaterial.TRIM_DARK, Vec3(0f, -0.3f, 1f), smoothGroup = 0)
        }

        // 7. 4 True 3D Wheels (Tire barrel, sidewall bevel, alloy rim dish, 5-spoke star, caliper)
        val wheelXOffset = spec.halfWidth - spec.wheelWidth * 0.45f
        addWheel(mb, side = 1, centerX = wheelXOffset, centerY = spec.wheelRadius, centerZ = spec.frontAxleZ, radius = spec.wheelRadius, width = spec.wheelWidth)
        addWheel(mb, side = -1, centerX = -wheelXOffset, centerY = spec.wheelRadius, centerZ = spec.frontAxleZ, radius = spec.wheelRadius, width = spec.wheelWidth)
        addWheel(mb, side = 1, centerX = wheelXOffset, centerY = spec.wheelRadius, centerZ = spec.rearAxleZ, radius = spec.wheelRadius, width = spec.wheelWidth)
        addWheel(mb, side = -1, centerX = -wheelXOffset, centerY = spec.wheelRadius, centerZ = spec.rearAxleZ, radius = spec.wheelRadius, width = spec.wheelWidth)

        return mb.build(style, spec.halfLength, spec.halfWidth)
    }

    private fun addWheel(
        mb: MeshBuilder,
        side: Int,
        centerX: Float,
        centerY: Float,
        centerZ: Float,
        radius: Float,
        width: Float,
    ) {
        val sx = side.toFloat()
        val halfW = width * 0.5f
        val xOuter = centerX + sx * halfW
        val xInner = centerX - sx * halfW
        val xRim = centerX + sx * (halfW * 0.88f)
        val xHub = centerX + sx * (halfW * 0.96f)
        val rRim = radius * 0.67f
        val rHub = radius * 0.20f

        val segments = 20
        val step = (2.0 * PI / segments).toFloat()

        for (i in 0 until segments) {
            val a0 = i * step
            val a1 = (i + 1) * step
            val c0 = cos(a0); val s0 = sin(a0)
            val c1 = cos(a1); val s1 = sin(a1)
            val midA = (a0 + a1) * 0.5f
            val radOut = Vec3(0f, sin(midA), cos(midA))

            val tOut0 = Vec3(xOuter, centerY + radius * s0, centerZ + radius * c0)
            val tOut1 = Vec3(xOuter, centerY + radius * s1, centerZ + radius * c1)
            val tIn0 = Vec3(xInner, centerY + radius * s0, centerZ + radius * c0)
            val tIn1 = Vec3(xInner, centerY + radius * s1, centerZ + radius * c1)

            // Tire tread cylinder
            mb.addQuad(tOut0, tOut1, tIn1, tIn0, Car3DMaterial.TIRE, radOut, smoothGroup = 7)

            // Outer tire sidewall
            val rOut0 = Vec3(xOuter, centerY + rRim * s0, centerZ + rRim * c0)
            val rOut1 = Vec3(xOuter, centerY + rRim * s1, centerZ + rRim * c1)
            mb.addQuad(tOut0, tOut1, rOut1, rOut0, Car3DMaterial.TIRE, Vec3(sx, 0f, 0f), smoothGroup = 0)

            // Inner tire closure
            val centerIn = Vec3(xInner, centerY, centerZ)
            mb.addTri(centerIn, tIn0, tIn1, Car3DMaterial.TRIM_DARK, Vec3(-sx, 0f, 0f), smoothGroup = 0)

            // Recessed dark brake rotor disc behind spokes
            val disc0 = Vec3(xRim, centerY + rRim * 0.94f * s0, centerZ + rRim * 0.94f * c0)
            val disc1 = Vec3(xRim, centerY + rRim * 0.94f * s1, centerZ + rRim * 0.94f * c1)
            val rimCenter = Vec3(xRim, centerY, centerZ)
            val isCaliperSector = (i == 2 || i == 3)
            mb.addTri(
                rimCenter,
                disc0,
                disc1,
                if (isCaliperSector) Car3DMaterial.CALIPER else Car3DMaterial.TRIM_DARK,
                Vec3(sx, 0f, 0f),
                smoothGroup = 0,
            )

            // Outer metallic rim barrel lip
            val rLip0 = Vec3(xRim, centerY + rRim * s0, centerZ + rRim * c0)
            val rLip1 = Vec3(xRim, centerY + rRim * s1, centerZ + rRim * c1)
            mb.addQuad(rOut0, rOut1, rLip1, rLip0, Car3DMaterial.RIM, Vec3(0f, -sin(midA), -cos(midA)), smoothGroup = 0)

            // Center alloy hub cap
            val h0 = Vec3(xHub, centerY + rHub * s0, centerZ + rHub * c0)
            val h1 = Vec3(xHub, centerY + rHub * s1, centerZ + rHub * c1)
            mb.addTri(Vec3(xHub, centerY, centerZ), h0, h1, Car3DMaterial.RIM, Vec3(sx, 0f, 0f), smoothGroup = 0)
        }

        // 5 sharp alloy spokes radiating from hub to rim lip
        val spokeHalfAngle = 0.11f
        for (k in 0 until 5) {
            val baseAngle = (k * 2.0 * PI / 5.0).toFloat()
            val ca0 = cos(baseAngle - spokeHalfAngle)
            val sa0 = sin(baseAngle - spokeHalfAngle)
            val ca1 = cos(baseAngle + spokeHalfAngle)
            val sa1 = sin(baseAngle + spokeHalfAngle)

            val inner0 = Vec3(xHub, centerY + rHub * 0.8f * sa0, centerZ + rHub * 0.8f * ca0)
            val inner1 = Vec3(xHub, centerY + rHub * 0.8f * sa1, centerZ + rHub * 0.8f * ca1)
            val outer0 = Vec3(xOuter - sx * 0.005f, centerY + rRim * sa0, centerZ + rRim * ca0)
            val outer1 = Vec3(xOuter - sx * 0.005f, centerY + rRim * sa1, centerZ + rRim * ca1)

            mb.addQuad(inner0, inner1, outer1, outer0, Car3DMaterial.RIM, Vec3(sx, 0f, 0f), smoothGroup = 0)
        }
    }
}
