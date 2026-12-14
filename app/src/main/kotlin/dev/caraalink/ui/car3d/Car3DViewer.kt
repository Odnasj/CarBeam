package dev.caraalink.ui.car3d

import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.caraalink.R
import dev.caraalink.car.CarBodyStyle
import dev.caraalink.ui.theme.OutfitFontFamily
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure Kotlin 3D projection & studio shading buffer reusable across frames (zero per-frame allocations).
 */
internal class Car3DRenderBuffers(mesh: Car3DMesh) {
    val vCount = mesh.vertexCount
    val tCount = mesh.triangleCount

    val viewX = FloatArray(vCount)
    val viewY = FloatArray(vCount)
    val viewZ = FloatArray(vCount)
    val screenX = FloatArray(vCount)
    val screenY = FloatArray(vCount)

    val normX = FloatArray(vCount)
    val normY = FloatArray(vCount)
    val normZ = FloatArray(vCount)

    val visibleTris = IntArray(tCount)
    val visibleDepths = FloatArray(tCount)

    val outVerts = FloatArray(tCount * 6)
    val outColors = IntArray(tCount * 3)

    val shadowRingX = FloatArray(36)
    val shadowRingY = FloatArray(36)
}

internal object Car3DProjector {
    const val VERTEX_PAINT_COLOR: Int = android.graphics.Color.WHITE
    private const val CAR_CENTER_Y = 0.62f
    private const val CAMERA_DIST = 7.6f

    fun createVertexPaint(): Paint = Paint().apply {
        isAntiAlias = true
        isDither = true
        style = Paint.Style.FILL
        color = VERTEX_PAINT_COLOR
    }

    // Key upper-front-left softbox + opposite studio fill + rear rim light
    private val KEY_L = Vec3(-0.46f, 0.76f, -0.45f).normalized()
    private val FILL_L = Vec3(0.58f, 0.36f, -0.73f).normalized()
    private val RIM_L = Vec3(0.62f, 0.44f, 0.65f).normalized()
    private val HALF_KEY = Vec3(KEY_L.x, KEY_L.y, KEY_L.z - 1f).normalized()

    fun projectAndShade(
        mesh: Car3DMesh,
        buffers: Car3DRenderBuffers,
        width: Float,
        height: Float,
        yawDeg: Float,
        pitchDeg: Float,
        zoom: Float,
        paintArgb: Int,
        lightsOn: Boolean,
    ): Int {
        if (width <= 2f || height <= 2f) return 0

        val yaw = (yawDeg * (PI / 180.0)).toFloat()
        val pitch = (pitchDeg * (PI / 180.0)).toFloat()
        val cy = cos(yaw); val sy = sin(yaw)
        val cp = cos(pitch); val sp = sin(pitch)

        val focalPx = min(width * 0.41f, height * 0.80f) * zoom * (CAMERA_DIST / 2.25f)
        val cxScreen = width * 0.5f
        val cyScreen = height * 0.56f

        val pos = mesh.positions
        val norm = mesh.normals

        // Transform all vertices and normals to view space + perspective screen space
        for (i in 0 until mesh.vertexCount) {
            val o = i * 3
            val px = pos[o]
            val py = pos[o + 1] - CAR_CENTER_Y
            val pz = pos[o + 2]

            // Yaw around Y
            val rx = px * cy + pz * sy
            val rz = -px * sy + pz * cy
            // Pitch around X
            val ry = py * cp - rz * sp
            val vz = py * sp + rz * cp

            buffers.viewX[i] = rx
            buffers.viewY[i] = ry
            buffers.viewZ[i] = vz

            val depth = max(CAMERA_DIST + vz, 0.6f)
            val invDepth = focalPx / depth
            buffers.screenX[i] = cxScreen + rx * invDepth
            buffers.screenY[i] = cyScreen - ry * invDepth

            val nx0 = norm[o]
            val ny0 = norm[o + 1]
            val nz0 = norm[o + 2]
            val rnx = nx0 * cy + nz0 * sy
            val rnz = -nx0 * sy + nz0 * cy
            val rny = ny0 * cp - rnz * sp
            val vnz = ny0 * sp + rnz * cp
            buffers.normX[i] = rnx
            buffers.normY[i] = rny
            buffers.normZ[i] = vnz
        }

        // Backface cull & collect visible triangles
        val indices = mesh.triIndices
        var visibleCount = 0
        for (t in 0 until mesh.triangleCount) {
            val o = t * 3
            val i0 = indices[o]
            val i1 = indices[o + 1]
            val i2 = indices[o + 2]

            val x0 = buffers.viewX[i0]; val y0 = buffers.viewY[i0]; val z0 = buffers.viewZ[i0]
            val x1 = buffers.viewX[i1]; val y1 = buffers.viewY[i1]; val z1 = buffers.viewZ[i1]
            val x2 = buffers.viewX[i2]; val y2 = buffers.viewY[i2]; val z2 = buffers.viewZ[i2]

            val e1x = x1 - x0; val e1y = y1 - y0; val e1z = z1 - z0
            val e2x = x2 - x0; val e2y = y2 - y0; val e2z = z2 - z0

            val fnx = e1y * e2z - e1z * e2y
            val fny = e1z * e2x - e1x * e2z
            val fnz = e1x * e2y - e1y * e2x

            val midX = (x0 + x1 + x2) / 3f
            val midY = (y0 + y1 + y2) / 3f
            val midZ = (z0 + z1 + z2) / 3f

            // Camera is at (0, 0, -CAMERA_DIST)
            val toCamX = -midX
            val toCamY = -midY
            val toCamZ = -CAMERA_DIST - midZ

            if (fnx * toCamX + fny * toCamY + fnz * toCamZ > 0f) {
                buffers.visibleTris[visibleCount] = t
                // Material slight layer bias prevents any coplanar trim/LED z-fight
                val matBias = when (mesh.triMaterials[t]) {
                    Car3DMaterial.HEADLIGHT_LED, Car3DMaterial.TAILLIGHT_LED -> -0.025f
                    Car3DMaterial.RIM, Car3DMaterial.CALIPER -> -0.01f
                    else -> 0f
                }
                buffers.visibleDepths[visibleCount] = midZ + matBias
                visibleCount++
            }
        }

        // Back-to-front depth sort (largest Z first -> furthest from camera first)
        sortVisibleTriangles(buffers.visibleTris, buffers.visibleDepths, visibleCount)

        // Emit sorted vertices & shaded Gouraud colors
        val mats = mesh.triMaterials
        for (k in 0 until visibleCount) {
            val t = buffers.visibleTris[k]
            val mat = mats[t]
            val o = t * 3
            val i0 = indices[o]
            val i1 = indices[o + 1]
            val i2 = indices[o + 2]

            val vo = k * 6
            buffers.outVerts[vo] = buffers.screenX[i0]
            buffers.outVerts[vo + 1] = buffers.screenY[i0]
            buffers.outVerts[vo + 2] = buffers.screenX[i1]
            buffers.outVerts[vo + 3] = buffers.screenY[i1]
            buffers.outVerts[vo + 4] = buffers.screenX[i2]
            buffers.outVerts[vo + 5] = buffers.screenY[i2]

            val co = k * 3
            buffers.outColors[co] = shadeVertex(
                buffers.normX[i0], buffers.normY[i0], buffers.normZ[i0],
                mat, paintArgb, lightsOn,
            )
            buffers.outColors[co + 1] = shadeVertex(
                buffers.normX[i1], buffers.normY[i1], buffers.normZ[i1],
                mat, paintArgb, lightsOn,
            )
            buffers.outColors[co + 2] = shadeVertex(
                buffers.normX[i2], buffers.normY[i2], buffers.normZ[i2],
                mat, paintArgb, lightsOn,
            )
        }

        return visibleCount
    }

    fun projectFloorPoint(
        wx: Float,
        wz: Float,
        width: Float,
        height: Float,
        yawDeg: Float,
        pitchDeg: Float,
        zoom: Float,
    ): Offset {
        val yaw = (yawDeg * (PI / 180.0)).toFloat()
        val pitch = (pitchDeg * (PI / 180.0)).toFloat()
        val cy = cos(yaw); val sy = sin(yaw)
        val cp = cos(pitch); val sp = sin(pitch)
        val focalPx = min(width * 0.41f, height * 0.80f) * zoom * (CAMERA_DIST / 2.25f)
        val py = -CAR_CENTER_Y
        val rx = wx * cy + wz * sy
        val rz = -wx * sy + wz * cy
        val ry = py * cp - rz * sp
        val vz = py * sp + rz * cp
        val depth = max(CAMERA_DIST + vz, 0.6f)
        val invDepth = focalPx / depth
        return Offset(width * 0.5f + rx * invDepth, height * 0.56f - ry * invDepth)
    }

    private fun sortVisibleTriangles(tris: IntArray, depths: FloatArray, count: Int) {
        if (count <= 1) return
        quicksortDesc(tris, depths, 0, count - 1)
    }

    private fun quicksortDesc(tris: IntArray, depths: FloatArray, low: Int, high: Int) {
        var i = low
        var j = high
        val pivot = depths[(low + high) ushr 1]
        while (i <= j) {
            while (depths[i] > pivot) i++
            while (depths[j] < pivot) j--
            if (i <= j) {
                val td = depths[i]; depths[i] = depths[j]; depths[j] = td
                val tt = tris[i]; tris[i] = tris[j]; tris[j] = tt
                i++
                j--
            }
        }
        if (low < j) quicksortDesc(tris, depths, low, j)
        if (i < high) quicksortDesc(tris, depths, i, high)
    }

    private fun shadeVertex(
        nx: Float,
        ny: Float,
        nz: Float,
        mat: Car3DMaterial,
        paintArgb: Int,
        lightsOn: Boolean,
    ): Int {
        if (mat == Car3DMaterial.HEADLIGHT_LED) {
            return if (lightsOn) 0xFFE6FAFF.toInt() else 0xFF9FB4C8.toInt()
        }
        if (mat == Car3DMaterial.TAILLIGHT_LED) {
            return if (lightsOn) 0xFFFF3355.toInt() else 0xFF7F1D2E.toInt()
        }

        val isWhiteBody = mat == Car3DMaterial.BODY &&
            ((paintArgb ushr 16) and 0xFF) >= 235 &&
            ((paintArgb ushr 8) and 0xFF) >= 235 &&
            (paintArgb and 0xFF) >= 235

        val (baseR, baseG, baseB, specStrength, specPower, envStrength) = when (mat) {
            Car3DMaterial.BODY -> {
                val r = ((paintArgb ushr 16) and 0xFF) / 255f
                val g = ((paintArgb ushr 8) and 0xFF) / 255f
                val b = (paintArgb and 0xFF) / 255f
                val lum = 0.2126f * r + 0.7152f * g + 0.0722f * b
                when {
                    isWhiteBody -> MaterialShading(r, g, b, 0.34f, 32f, 0.14f)
                    lum >= 0.55f -> MaterialShading(r, g, b, 0.60f, 38f, 0.24f)
                    lum < 0.20f -> MaterialShading(r, g, b, 0.78f, 42f, 0.32f)
                    else -> MaterialShading(r, g, b, 0.64f, 36f, 0.22f)
                }
            }
            Car3DMaterial.ROOF_GLASS -> MaterialShading(0.08f, 0.12f, 0.19f, 0.85f, 48f, 0.52f)
            Car3DMaterial.SIDE_GLASS -> MaterialShading(0.10f, 0.15f, 0.23f, 0.80f, 44f, 0.48f)
            Car3DMaterial.TRIM_DARK -> MaterialShading(0.11f, 0.14f, 0.19f, 0.18f, 16f, 0.10f)
            Car3DMaterial.TIRE -> MaterialShading(0.10f, 0.11f, 0.14f, 0.10f, 10f, 0.05f)
            Car3DMaterial.RIM -> MaterialShading(0.80f, 0.84f, 0.89f, 0.75f, 40f, 0.30f)
            Car3DMaterial.CALIPER -> MaterialShading(0.16f, 0.48f, 0.96f, 0.45f, 24f, 0.15f)
            Car3DMaterial.BED_LINER -> MaterialShading(0.13f, 0.15f, 0.19f, 0.12f, 12f, 0.08f)
            else -> MaterialShading(0.8f, 0.85f, 0.9f, 0.3f, 16f, 0.2f)
        }

        val diffKey = max(0f, nx * KEY_L.x + ny * KEY_L.y + nz * KEY_L.z)
        val diffFill = max(0f, nx * FILL_L.x + ny * FILL_L.y + nz * FILL_L.z)
        val diffRim = max(0f, nx * RIM_L.x + ny * RIM_L.y + nz * RIM_L.z)
        val hemi = 0.5f + 0.5f * ny // Sky vs ground ambient

        // View vector V = (0, 0, -1); reflection R.y = 2 * (-nz) * ny
        val ndotv = max(0f, -nz)
        val fresnel = (1f - ndotv).pow(3f)
        val refY = 2f * (-nz) * ny
        // Studio sky reflection band (classic automotive light-tunnel reflection)
        val envBand = when {
            refY > 0.18f -> 0.95f
            refY > -0.05f -> if (isWhiteBody) 0.82f else 0.58f
            else -> if (isWhiteBody) 0.66f else 0.24f
        }

        val ndoth = max(0f, nx * HALF_KEY.x + ny * HALF_KEY.y + nz * HALF_KEY.z)
        val spec = specStrength * ndoth.pow(specPower)

        val lit = if (isWhiteBody) {
            val ambient = 0.56f + 0.26f * hemi
            ambient + 0.34f * diffKey + 0.22f * diffFill + 0.14f * diffRim
        } else {
            val bodyLum = 0.2126f * baseR + 0.7152f * baseG + 0.0722f * baseB
            val ambientFloor = if (mat == Car3DMaterial.BODY && bodyLum >= 0.45f) 0.35f else 0.28f
            val ambient = ambientFloor + 0.26f * hemi
            ambient + 0.52f * diffKey + 0.24f * diffFill + 0.16f * diffRim
        }

        val envMix = envStrength * (0.30f + 0.70f * fresnel)
        val envR = 0.92f * envBand + 0.14f * (1f - envBand)
        val envG = 0.95f * envBand + 0.17f * (1f - envBand)
        val envB = 1.00f * envBand + 0.22f * (1f - envBand)

        val (diffuseR, diffuseG, diffuseB) = if (isWhiteBody) {
            // Keep shaded creases subtly cool pearl-white so body sculpts without muddy gray cast
            val coolShadow = (1f - lit.coerceIn(0f, 1f)) * 0.035f
            Triple(
                (baseR * lit * (1f - coolShadow)).coerceIn(0f, 1f),
                (baseG * lit * (1f - coolShadow * 0.45f)).coerceIn(0f, 1f),
                (baseB * lit).coerceIn(0f, 1f),
            )
        } else {
            Triple(
                (baseR * lit).coerceIn(0f, 1f),
                (baseG * lit).coerceIn(0f, 1f),
                (baseB * lit).coerceIn(0f, 1f),
            )
        }

        val r = (diffuseR * (1f - envMix) + envR * envMix + spec).coerceIn(0f, 1f)
        val g = (diffuseG * (1f - envMix) + envG * envMix + spec).coerceIn(0f, 1f)
        val b = (diffuseB * (1f - envMix) + envB * envMix + spec * 1.04f).coerceIn(0f, 1f)

        val ri = (r * 255f).toInt().coerceIn(0, 255)
        val gi = (g * 255f).toInt().coerceIn(0, 255)
        val bi = (b * 255f).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (ri shl 16) or (gi shl 8) or bi
    }

    private data class MaterialShading(
        val r: Float,
        val g: Float,
        val b: Float,
        val specStrength: Float,
        val specPower: Float,
        val envStrength: Float,
    )
}

/**
 * Interactive 360° 3D EV vehicle viewport rendered natively at 60fps via Gouraud-shaded
 * perspective triangle meshes, studio clearcoat reflections, dynamic ground contact shadow,
 * and inertial touch-drag orbit.
 */
@Composable
fun InteractiveCar3DStage(
    style: CarBodyStyle,
    modifier: Modifier = Modifier,
    paintColor: CarPaintColor = CarPaintColor.DARK_BLUE,
    lightsOn: Boolean = true,
    autoRotate: Boolean = false,
    allowFreePitch: Boolean = false,
    allowPinchZoom: Boolean = false,
    showOrbitRing: Boolean = false,
    show360Badge: Boolean = true,
    initialYawDeg: Float = 38f,
    initialPitchDeg: Float = 13f,
    yawOverride: Float? = null,
    pitchOverride: Float? = null,
    zoomOverride: Float? = null,
    onCameraChanged: ((yaw: Float, pitch: Float, zoom: Float) -> Unit)? = null,
    onUserRotated: (() -> Unit)? = null,
    onOpenShowroom: (() -> Unit)? = null,
) {
    val mesh = remember(style) { Car3DMeshFactory.getMesh(style) }
    val buffers = remember(mesh) { Car3DRenderBuffers(mesh) }
    val vertexPaint = remember { Car3DProjector.createVertexPaint() }

    var yawDeg by remember { mutableFloatStateOf(initialYawDeg) }
    var pitchDeg by remember { mutableFloatStateOf(initialPitchDeg) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var angularVelocityDegPerSec by remember { mutableFloatStateOf(0f) }
    var isDragging by remember { mutableStateOf(false) }
    val velocitySampler = remember { SwipeVelocitySampler() }

    val activeYaw = yawOverride ?: yawDeg
    val activePitch = pitchOverride ?: pitchDeg
    val activeZoom = zoomOverride ?: zoom
    val touchSlop = LocalViewConfiguration.current.touchSlop

    // Framerate-independent inertial fling & optional turntable auto-spin loop
    LaunchedEffect(
        autoRotate,
        isDragging,
        yawOverride,
        abs(angularVelocityDegPerSec) > AngularInertiaPhysics.STOP_VELOCITY_DEG_PER_SEC,
    ) {
        if (yawOverride != null) return@LaunchedEffect
        var lastNanos = 0L
        while (
            !isDragging &&
            (autoRotate || abs(angularVelocityDegPerSec) > AngularInertiaPhysics.STOP_VELOCITY_DEG_PER_SEC)
        ) {
            withFrameNanos { nanos ->
                val dt = if (lastNanos == 0L) 0.016f else ((nanos - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                lastNanos = nanos
                if (abs(angularVelocityDegPerSec) > AngularInertiaPhysics.STOP_VELOCITY_DEG_PER_SEC) {
                    val step = AngularInertiaPhysics.step(angularVelocityDegPerSec, dt)
                    yawDeg = AngularInertiaPhysics.normalizeDeg(yawDeg + step.deltaAngleDeg)
                    angularVelocityDegPerSec = step.nextVelocityDegPerSec
                    onCameraChanged?.invoke(yawDeg, pitchDeg, zoom)
                } else if (autoRotate) {
                    yawDeg = AngularInertiaPhysics.normalizeDeg(yawDeg + 22f * dt)
                    onCameraChanged?.invoke(yawDeg, pitchDeg, zoom)
                }
                Unit
            }
        }
    }

    val gestureModifier = if (allowFreePitch || allowPinchZoom) {
        // Full 3D Showroom mode: free 2-axis orbit + pinch-to-zoom + tap + inertial release
        Modifier.pointerInput(allowPinchZoom) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                isDragging = true
                angularVelocityDegPerSec = 0f
                velocitySampler.reset()
                var moved = false
                var totalDist = 0f
                var releaseTimeNs = down.uptimeMillis * 1_000_000L
                do {
                    val event = awaitPointerEvent(PointerEventPass.Main)
                    val pan = event.calculatePan()
                    val zoomDelta = if (allowPinchZoom) event.calculateZoom() else 1f
                    val maxUptime = event.changes.maxOfOrNull { it.uptimeMillis }
                    if (maxUptime != null) releaseTimeNs = maxUptime * 1_000_000L

                    if (abs(pan.x) > 0.1f || abs(pan.y) > 0.1f || abs(zoomDelta - 1f) > 0.005f) {
                        totalDist += abs(pan.x) + abs(pan.y)
                        if (totalDist > touchSlop) moved = true
                        val deltaDeg = -pan.x * 0.45f
                        yawDeg = AngularInertiaPhysics.normalizeDeg(yawDeg + deltaDeg)
                        pitchDeg = (pitchDeg + pan.y * 0.30f).coerceIn(-4f, 42f)
                        if (allowPinchZoom) {
                            zoom = (zoom * zoomDelta).coerceIn(0.75f, 1.65f)
                        }
                        if (event.changes.count { it.pressed } <= 1) {
                            velocitySampler.addSample(releaseTimeNs, deltaDeg)
                        }
                        onCameraChanged?.invoke(yawDeg, pitchDeg, zoom)
                        if (moved) onUserRotated?.invoke()
                    }
                    event.changes.forEach { if (it.id == down.id || event.changes.size > 1) it.consume() }
                } while (event.changes.any { it.pressed })
                isDragging = false
                if (moved) {
                    angularVelocityDegPerSec = velocitySampler.computeVelocityDegPerSec(releaseTimeNs)
                } else {
                    onOpenShowroom?.invoke()
                }
            }
        }
    } else {
        // Inline Hero mode: horizontal drag rotates 360° smoothly with inertia while vertical swipes pass to scroll
        Modifier.pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                angularVelocityDegPerSec = 0f
                velocitySampler.reset()
                var lockedHorizontal = false
                var totalX = 0f
                var totalY = 0f
                var hadDrag = false
                var releaseTimeNs = SystemClock.uptimeMillis() * 1_000_000L

                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Main)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    releaseTimeNs = change.uptimeMillis * 1_000_000L
                    if (!change.pressed) break

                    val delta = change.positionChange()
                    totalX += abs(delta.x)
                    totalY += abs(delta.y)

                    if (!lockedHorizontal) {
                        if (totalX > touchSlop && totalX >= totalY * 0.85f) {
                            lockedHorizontal = true
                            isDragging = true
                            hadDrag = true
                        } else if (totalY > touchSlop * 1.15f && totalY > totalX * 1.25f) {
                            // Vertical scroll intent: abort 3D capture so parent scroll handles smoothly
                            break
                        }
                    }

                    if (lockedHorizontal) {
                        val deltaDeg = -delta.x * 0.48f
                        yawDeg = AngularInertiaPhysics.normalizeDeg(yawDeg + deltaDeg)
                        pitchDeg = (pitchDeg + delta.y * 0.16f).coerceIn(2f, 34f)
                        velocitySampler.addSample(releaseTimeNs, deltaDeg)
                        change.consume()
                        onCameraChanged?.invoke(yawDeg, pitchDeg, zoom)
                        onUserRotated?.invoke()
                    }
                }
                isDragging = false
                if (hadDrag) {
                    angularVelocityDegPerSec = velocitySampler.computeVelocityDegPerSec(releaseTimeNs)
                } else if (totalX < touchSlop && totalY < touchSlop) {
                    onOpenShowroom?.invoke()
                }
            }
        }
    }

    Box(modifier.then(gestureModifier)) {
        Canvas(Modifier.fillMaxSize()) {
            // 1. Optional 3D turntable floor ring
            if (showOrbitRing) {
                drawTurntableRing(
                    mesh = mesh,
                    buffers = buffers,
                    yawDeg = activeYaw,
                    pitchDeg = activePitch,
                    zoom = activeZoom,
                )
            }

            // 2. Dynamic 3D ground contact shadow rotating with vehicle footprint
            drawGroundContactShadow(
                mesh = mesh,
                yawDeg = activeYaw,
                pitchDeg = activePitch,
                zoom = activeZoom,
            )

            // 3. Project & render Gouraud-shaded 3D vehicle triangles
            val visibleCount = Car3DProjector.projectAndShade(
                mesh = mesh,
                buffers = buffers,
                width = size.width,
                height = size.height,
                yawDeg = activeYaw,
                pitchDeg = activePitch,
                zoom = activeZoom,
                paintArgb = paintColor.argb,
                lightsOn = lightsOn,
            )

            if (visibleCount > 0) {
                drawIntoCanvas { canvas ->
                    canvas.nativeCanvas.drawVertices(
                        AndroidCanvas.VertexMode.TRIANGLES,
                        visibleCount * 6,
                        buffers.outVerts,
                        0,
                        null,
                        0,
                        buffers.outColors,
                        0,
                        null,
                        0,
                        0,
                        vertexPaint,
                    )
                }
            }

            // 4. Subtle EV LED lightbar bloom overlays when lights are on
            if (lightsOn) {
                drawLightbarGlows(
                    mesh = mesh,
                    yawDeg = activeYaw,
                    pitchDeg = activePitch,
                    zoom = activeZoom,
                )
            }
        }

        if (show360Badge && onOpenShowroom != null) {
            val badgeColors = dev.caraalink.ui.theme.CarBeamThemeTokens.colors
            Row(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 6.dp, bottom = 6.dp)
                    .clip(CircleShape)
                    .background(badgeColors.scrimBadge)
                    .border(1.dp, Color.White.copy(alpha = 0.25f), CircleShape)
                    .clickable(onClick = onOpenShowroom)
                    .padding(horizontal = 11.dp, vertical = 6.dp)
                    .testTag("car_3d_open_showroom_btn"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_3d_rotation),
                    contentDescription = stringResource(R.string.car_3d_open_showroom),
                    tint = badgeColors.info,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    text = "360°",
                    fontFamily = OutfitFontFamily,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
            }
        }
    }
}

private fun DrawScope.drawGroundContactShadow(
    mesh: Car3DMesh,
    yawDeg: Float,
    pitchDeg: Float,
    zoom: Float,
) {
    val c = Car3DProjector.projectFloorPoint(0f, 0f, size.width, size.height, yawDeg, pitchDeg, zoom)
    val f = Car3DProjector.projectFloorPoint(0f, -mesh.halfLength * 1.12f, size.width, size.height, yawDeg, pitchDeg, zoom)
    val s = Car3DProjector.projectFloorPoint(mesh.halfWidth * 1.18f, 0f, size.width, size.height, yawDeg, pitchDeg, zoom)

    val rx = max(abs(f.x - c.x), abs(s.x - c.x)).coerceAtLeast(36f)
    val ry = max(abs(f.y - c.y), abs(s.y - c.y)).coerceAtLeast(16f)
    val radius = max(rx, ry)

    drawOval(
        brush = Brush.radialGradient(
            colorStops = arrayOf(
                0.0f to Color(0x520B1120),
                0.55f to Color(0x280B1120),
                1.0f to Color.Transparent,
            ),
            center = c,
            radius = radius * 1.15f,
        ),
        topLeft = Offset(c.x - rx * 1.05f, c.y - ry * 0.82f),
        size = androidx.compose.ui.geometry.Size(rx * 2.10f, ry * 1.64f),
    )
}

private fun DrawScope.drawTurntableRing(
    mesh: Car3DMesh,
    buffers: Car3DRenderBuffers,
    yawDeg: Float,
    pitchDeg: Float,
    zoom: Float,
) {
    val r = mesh.halfLength * 1.16f
    val path = Path()
    val steps = buffers.shadowRingX.size
    for (i in 0 until steps) {
        val a = (i * 2.0 * PI / steps).toFloat()
        val p = Car3DProjector.projectFloorPoint(
            wx = cos(a) * r,
            wz = sin(a) * r,
            width = size.width,
            height = size.height,
            yawDeg = yawDeg,
            pitchDeg = pitchDeg,
            zoom = zoom,
        )
        buffers.shadowRingX[i] = p.x
        buffers.shadowRingY[i] = p.y
        if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
    }
    path.close()
    drawPath(
        path = path,
        color = Color(0xFF60A5FA).copy(alpha = 0.28f),
        style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round),
    )
}

private fun DrawScope.drawLightbarGlows(
    mesh: Car3DMesh,
    yawDeg: Float,
    pitchDeg: Float,
    zoom: Float,
) {
    val yawRad = (yawDeg * (PI / 180.0)).toFloat()
    val fwdZ = cos(yawRad) // > 0 means front faces camera; < 0 means rear faces camera

    // Front DRL glow when front is oriented toward viewer
    if (fwdZ > -0.15f) {
        val pLeft = Car3DProjector.projectFloorPoint(-mesh.halfWidth * 0.65f, -mesh.halfLength, size.width, size.height, yawDeg, pitchDeg, zoom)
        val pRight = Car3DProjector.projectFloorPoint(mesh.halfWidth * 0.65f, -mesh.halfLength, size.width, size.height, yawDeg, pitchDeg, zoom)
        val mid = Offset((pLeft.x + pRight.x) * 0.5f, (pLeft.y + pRight.y) * 0.5f - size.height * 0.14f)
        val glowRadius = max(abs(pRight.x - pLeft.x) * 0.65f, 38f)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0x457DD3FC),
                    Color(0x1838BDF8),
                    Color.Transparent,
                ),
                center = mid,
                radius = glowRadius,
            ),
            center = mid,
            radius = glowRadius,
        )
    }

    // Rear crimson LED tail glow when rear faces viewer
    if (fwdZ < 0.20f) {
        val pLeft = Car3DProjector.projectFloorPoint(-mesh.halfWidth * 0.65f, mesh.halfLength, size.width, size.height, yawDeg, pitchDeg, zoom)
        val pRight = Car3DProjector.projectFloorPoint(mesh.halfWidth * 0.65f, mesh.halfLength, size.width, size.height, yawDeg, pitchDeg, zoom)
        val mid = Offset((pLeft.x + pRight.x) * 0.5f, (pLeft.y + pRight.y) * 0.5f - size.height * 0.16f)
        val glowRadius = max(abs(pRight.x - pLeft.x) * 0.60f, 34f)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0x44FB7185),
                    Color(0x18EF4444),
                    Color.Transparent,
                ),
                center = mid,
                radius = glowRadius,
            ),
            center = mid,
            radius = glowRadius,
        )
    }
}
