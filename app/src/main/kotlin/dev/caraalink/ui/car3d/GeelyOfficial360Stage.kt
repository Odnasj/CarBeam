package dev.caraalink.ui.car3d

import android.os.SystemClock
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.caraalink.R
import dev.caraalink.car.CarBodyStyle
import dev.caraalink.car.Geely360Repository
import dev.caraalink.car.Geely360Status
import dev.caraalink.car.GeelyOfficialModel
import dev.caraalink.ui.theme.CarBeamThemeTokens
import dev.caraalink.ui.theme.OutfitFontFamily
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Displays the official Geely 360° exterior WebP gallery (draggable with inertia just like
 * geelymexico.com's `threesixty-gallery`), falling back seamlessly to [InteractiveCar3DStage]
 * while loading the first frame, when offline, or when 3D mode is chosen.
 */
@Composable
fun GeelyOfficial360Stage(
    model: GeelyOfficialModel,
    paintColor: CarPaintColor,
    fallbackBodyStyle: CarBodyStyle,
    preferOfficial: Boolean,
    modifier: Modifier = Modifier,
    lightsOn: Boolean = true,
    autoRotate: Boolean = false,
    allowFreePitch: Boolean = false,
    allowPinchZoom: Boolean = false,
    showOrbitRing: Boolean = false,
    show360Badge: Boolean = true,
    onAngleReadout: ((deg: Float) -> Unit)? = null,
    onUserRotated: (() -> Unit)? = null,
    onOpenShowroom: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val galleryState by Geely360Repository.state.collectAsStateWithLifecycle()

    LaunchedEffect(model, paintColor, preferOfficial) {
        if (preferOfficial) {
            Geely360Repository.requestGallery(context, model, paintColor)
        }
    }

    val expectedKey = Geely360Repository.galleryKey(model, paintColor)
    val totalFrames = galleryState.totalFrames.coerceAtLeast(1)
    var userInteracted by remember(expectedKey) { mutableStateOf(false) }
    var yawDeg by remember(expectedKey) {
        mutableFloatStateOf((galleryState.defaultHeroFrameIndex.toFloat() / totalFrames) * 360f)
    }
    LaunchedEffect(expectedKey, galleryState.key, galleryState.totalFrames, galleryState.defaultHeroFrameIndex) {
        if (!userInteracted && galleryState.key == expectedKey) {
            val resolvedTotal = galleryState.totalFrames.coerceAtLeast(1)
            yawDeg = (galleryState.defaultHeroFrameIndex.toFloat() / resolvedTotal) * 360f
        }
    }
    var angularVelocityDegPerSec by remember { mutableFloatStateOf(0f) }
    var isDragging by remember { mutableStateOf(false) }
    val velocitySampler = remember { SwipeVelocitySampler() }

    val touchSlop = LocalViewConfiguration.current.touchSlop

    LaunchedEffect(autoRotate, isDragging, angularVelocityDegPerSec > 0f || angularVelocityDegPerSec < 0f) {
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
                    onAngleReadout?.invoke(yawDeg)
                } else if (autoRotate) {
                    yawDeg = AngularInertiaPhysics.normalizeDeg(yawDeg + 24f * dt)
                    onAngleReadout?.invoke(yawDeg)
                }
                Unit
            }
        }
    }

    val frameIdx = remember(yawDeg, totalFrames) {
        val normalized = AngularInertiaPhysics.normalizeDeg(yawDeg)
        ((normalized / 360f) * totalFrames).roundToInt() % totalFrames
    }

    val frameBitmap = remember(expectedKey, galleryState.key, galleryState.frameVersion, frameIdx, preferOfficial) {
        if (preferOfficial && galleryState.key == expectedKey) {
            Geely360Repository.getNearestFrameBitmap(expectedKey, frameIdx, totalFrames)
        } else {
            null
        }
    }

    val showOfficialPhoto = preferOfficial && frameBitmap != null
    val isOfficialLoading = preferOfficial && (
        galleryState.key != expectedKey ||
            galleryState.status == Geely360Status.IDLE ||
            galleryState.status == Geely360Status.LOADING
        )

    Box(modifier = modifier) {
        if (showOfficialPhoto && frameBitmap != null) {
            val dragModifier = Modifier.pointerInput(expectedKey, onOpenShowroom) {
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
                                break
                            }
                        }

                        if (lockedHorizontal) {
                            userInteracted = true
                            val deltaDeg = -delta.x * 0.48f
                            yawDeg = AngularInertiaPhysics.normalizeDeg(yawDeg + deltaDeg)
                            velocitySampler.addSample(releaseTimeNs, deltaDeg)
                            change.consume()
                            onAngleReadout?.invoke(yawDeg)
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

            Image(
                bitmap = frameBitmap.asImageBitmap(),
                contentDescription = "${model.displayName} ${stringResource(paintColor.labelRes)}",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .then(dragModifier)
                    .testTag("geely_official_360_image"),
            )

            if (galleryState.status == Geely360Status.LOADING &&
                galleryState.loadedFramesCount < galleryState.totalFrames
            ) {
                val badgeColors = CarBeamThemeTokens.colors
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 6.dp, end = 6.dp)
                        .clip(CircleShape)
                        .background(badgeColors.scrimBadge.copy(alpha = 0.78f))
                        .border(1.dp, Color.White.copy(alpha = 0.22f), CircleShape)
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    CircularProgressIndicator(
                        color = badgeColors.info,
                        strokeWidth = 1.8.dp,
                        modifier = Modifier.size(12.dp),
                    )
                    Text(
                        text = stringResource(
                            if (galleryState.isGeneratedColor) {
                                R.string.car_360_generating_color
                            } else {
                                R.string.car_360_loading_progress
                            },
                            galleryState.loadedFramesCount,
                            galleryState.totalFrames,
                        ),
                        fontFamily = OutfitFontFamily,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                    )
                }
            } else if (galleryState.isGeneratedColor && galleryState.status == Geely360Status.READY) {
                val badgeColors = CarBeamThemeTokens.colors
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 6.dp, end = 6.dp)
                        .clip(CircleShape)
                        .background(badgeColors.scrimBadge.copy(alpha = 0.72f))
                        .border(1.dp, Color.White.copy(alpha = 0.18f), CircleShape)
                        .padding(horizontal = 9.dp, vertical = 4.dp)
                        .testTag("geely_generated_color_badge"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_palette),
                        contentDescription = null,
                        tint = badgeColors.info,
                        modifier = Modifier.size(12.dp),
                    )
                    Text(
                        text = stringResource(R.string.car_360_generated_color_badge),
                        fontFamily = OutfitFontFamily,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                    )
                }
            }

            if (show360Badge && onOpenShowroom != null) {
                val badgeColors = CarBeamThemeTokens.colors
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
        } else if (isOfficialLoading) {
            val badgeColors = CarBeamThemeTokens.colors
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(
                        if (onOpenShowroom != null) Modifier.clickable(onClick = onOpenShowroom) else Modifier,
                    )
                    .testTag("geely_official_360_loading"),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    CircularProgressIndicator(
                        color = badgeColors.info,
                        strokeWidth = 3.dp,
                        modifier = Modifier.size(38.dp),
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = stringResource(R.string.car_360_official_btn),
                        fontFamily = OutfitFontFamily,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = badgeColors.textSecondary,
                    )
                }
            }
        } else {
            InteractiveCar3DStage(
                style = fallbackBodyStyle,
                modifier = Modifier.fillMaxSize(),
                paintColor = paintColor,
                lightsOn = lightsOn,
                autoRotate = autoRotate,
                allowFreePitch = allowFreePitch,
                allowPinchZoom = allowPinchZoom,
                showOrbitRing = showOrbitRing,
                show360Badge = show360Badge,
                onCameraChanged = { yaw, _, _ -> onAngleReadout?.invoke(yaw) },
                onUserRotated = onUserRotated,
                onOpenShowroom = onOpenShowroom,
            )
        }
    }
}
