package dev.caraalink.ui

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.caraalink.R
import dev.caraalink.car.CarBodyStyle
import dev.caraalink.car.CarImageStore
import dev.caraalink.car.ResolvedCarVisual
import dev.caraalink.ui.theme.CarBeamThemeTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class LoadedCarBitmap(
    val bitmap: ImageBitmap,
    val hasTransparentBackground: Boolean,
)

@Composable
fun rememberLoadedCarBitmap(path: String?): LoadedCarBitmap? {
    val loaded by produceState<LoadedCarBitmap?>(initialValue = null, key1 = path) {
        value = if (path.isNullOrBlank()) {
            null
        } else {
            withContext(Dispatchers.IO) {
                runCatching {
                    val bmp = BitmapFactory.decodeFile(path) ?: return@runCatching null
                    val hasAlpha = bmp.hasAlpha() && (
                        android.graphics.Color.alpha(bmp.getPixel(0, 0)) < 245 ||
                            android.graphics.Color.alpha(bmp.getPixel((bmp.width - 1).coerceAtLeast(0), 0)) < 245 ||
                            android.graphics.Color.alpha(bmp.getPixel(0, (bmp.height - 1).coerceAtLeast(0))) < 245 ||
                            android.graphics.Color.alpha(bmp.getPixel((bmp.width - 1).coerceAtLeast(0), (bmp.height - 1).coerceAtLeast(0))) < 245
                        )
                    LoadedCarBitmap(bmp.asImageBitmap(), hasAlpha)
                }.getOrNull()
            }
        }
    }
    return loaded
}

@Composable
fun rememberCarBitmap(path: String?): ImageBitmap? = rememberLoadedCarBitmap(path)?.bitmap

/**
 * Renders the user's vehicle visual:
 * - Custom uploaded image (transparent PNG 3D cutouts use [ContentScale.Fit] cleanly without cropping;
 *   opaque photos use [ContentScale.Crop] and optional soft [featherEdges]).
 * - Default auto mode renders a clean car icon ([R.drawable.ic_car]).
 * - Explicit body-style mode renders the matching vehicle illustration.
 */
@Composable
fun CarAvatarImage(
    visual: ResolvedCarVisual,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    featherEdges: Boolean = false,
    showGroundShadow: Boolean = false,
) {
    val colors = CarBeamThemeTokens.colors
    val customLoaded = rememberLoadedCarBitmap(if (visual.hasCustomPhoto) visual.customImagePath else null)
    val isOpaquePhoto = customLoaded != null && !customLoaded.hasTransparentBackground
    val shouldFeather = featherEdges && isOpaquePhoto
    val imageModifier = if (shouldFeather) {
        Modifier
            .fillMaxSize()
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                val radius = maxOf(size.width, size.height) * 0.56f
                drawRect(
                    brush = Brush.radialGradient(
                        colorStops = arrayOf(
                            0.0f to Color.White,
                            0.62f to Color.White,
                            0.84f to Color.White.copy(alpha = 0.65f),
                            1.0f to Color.Transparent,
                        ),
                        center = Offset(size.width * 0.5f, size.height * 0.52f),
                        radius = radius,
                    ),
                    blendMode = BlendMode.DstIn,
                )
                drawRect(
                    brush = Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.0f to Color.Transparent,
                            0.14f to Color.White,
                            0.82f to Color.White,
                            1.0f to Color.Transparent,
                        ),
                    ),
                    blendMode = BlendMode.DstIn,
                )
            }
    } else {
        Modifier.fillMaxSize()
    }

    Box(modifier, contentAlignment = Alignment.Center) {
        if (showGroundShadow && customLoaded != null) {
            Canvas(
                Modifier
                    .fillMaxWidth(0.84f)
                    .height(22.dp)
                    .align(Alignment.BottomCenter),
            ) {
                scale(scaleX = 1.0f, scaleY = 0.34f, pivot = Offset(size.width / 2f, size.height * 0.58f)) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                colors.scrimBadge.copy(alpha = 0.25f),
                                colors.scrimBadge.copy(alpha = 0.09f),
                                Color.Transparent,
                            ),
                            center = Offset(size.width / 2f, size.height * 0.58f),
                            radius = size.width * 0.5f,
                        ),
                        center = Offset(size.width / 2f, size.height * 0.58f),
                        radius = size.width * 0.5f,
                    )
                }
            }
        }
        when {
            customLoaded != null -> {
                Image(
                    bitmap = customLoaded.bitmap,
                    contentDescription = contentDescription,
                    contentScale = if (customLoaded.hasTransparentBackground) ContentScale.Fit else ContentScale.Crop,
                    modifier = imageModifier,
                )
            }
            visual.isAutoMode -> {
                Icon(
                    painter = painterResource(R.drawable.ic_car),
                    contentDescription = contentDescription,
                    tint = colors.accent,
                    modifier = Modifier.fillMaxSize(0.56f),
                )
            }
            else -> {
                Image(
                    painter = painterResource(visual.style.drawableRes),
                    contentDescription = contentDescription,
                    contentScale = ContentScale.Fit,
                    modifier = imageModifier,
                )
            }
        }
    }
}

@Composable
fun CarImagePickerCard(
    visual: ResolvedCarVisual,
    activeProfileName: String,
    onImageUpdated: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val colors = CarBeamThemeTokens.colors
    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            val hint = activeProfileName.ifBlank { visual.detected.displayName ?: "default" }
            val savedPath = CarImageStore.importPhotoFromUri(context, uri, hint)
            if (savedPath != null) {
                CarImageStore.saveSelection(
                    context = context,
                    activeProfileName = activeProfileName,
                    modeKey = ResolvedCarVisual.MODE_CUSTOM,
                    customImagePath = savedPath,
                )
                dev.caraalink.video.CarMediaBridge.notifyDisplayPrefsChanged()
                onImageUpdated()
            }
        }
    }

    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.canvas)
            .border(1.dp, colors.cardBorder, shape)
            .padding(14.dp)
            .testTag("car_image_picker_card"),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val previewShape = RoundedCornerShape(14.dp)
            Box(
                Modifier
                    .width(88.dp)
                    .height(60.dp)
                    .clip(previewShape)
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                colors.heroGradientTop.copy(alpha = 0.24f),
                                colors.heroGradientMid.copy(alpha = 0.08f),
                            ),
                        ),
                    )
                    .border(1.dp, colors.accent.copy(alpha = 0.35f), previewShape)
                    .padding(if (visual.hasCustomPhoto) 0.dp else 4.dp),
            ) {
                CarAvatarImage(
                    visual = visual,
                    contentDescription = visual.detected.displayName ?: stringResource(visual.style.labelRes),
                    modifier = Modifier.fillMaxSize(),
                    showGroundShadow = false,
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.car_image_section_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.textPrimary,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(3.dp))
                val detectedName = visual.detected.displayName
                val statusText = if (!detectedName.isNullOrBlank()) {
                    stringResource(R.string.car_image_detected, detectedName)
                } else {
                    stringResource(R.string.car_image_not_detected, stringResource(visual.detected.suggestedStyle.labelRes))
                }
                Text(
                    statusText,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (!detectedName.isNullOrBlank()) colors.accent else colors.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (visual.hasCustomPhoto) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        stringResource(R.string.car_image_custom_label),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.info,
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilterChip(
                selected = visual.isAutoMode,
                onClick = {
                    CarImageStore.saveSelection(context, activeProfileName, ResolvedCarVisual.MODE_AUTO)
                    dev.caraalink.video.CarMediaBridge.notifyDisplayPrefsChanged()
                    onImageUpdated()
                },
                leadingIcon = {
                    Icon(
                        painterResource(R.drawable.ic_car),
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                },
                label = { Text(stringResource(R.string.car_style_auto)) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = colors.accentSoft,
                    selectedLabelColor = colors.accent,
                    selectedLeadingIconColor = colors.accent,
                ),
                modifier = Modifier.testTag("car_style_chip_auto"),
            )
            for (style in CarBodyStyle.entries) {
                val selected = visual.modeKey == style.key
                FilterChip(
                    selected = selected,
                    onClick = {
                        CarImageStore.saveSelection(context, activeProfileName, style.key)
                        dev.caraalink.video.CarMediaBridge.notifyDisplayPrefsChanged()
                        onImageUpdated()
                    },
                    leadingIcon = if (selected) {
                        {
                            Icon(
                                Icons.Rounded.Check,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    } else null,
                    label = { Text(stringResource(style.labelRes)) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = colors.accentSoft,
                        selectedLabelColor = colors.accent,
                        selectedLeadingIconColor = colors.accent,
                    ),
                    modifier = Modifier.testTag("car_style_chip_${style.key}"),
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedButton(
                onClick = {
                    photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                },
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, colors.accent.copy(alpha = 0.5f)),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.accent),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("car_image_pick_photo_btn"),
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.car_image_pick_photo), fontWeight = FontWeight.Bold)
            }
            if (!visual.isAutoMode) {
                TextButton(
                    onClick = {
                        CarImageStore.saveSelection(context, activeProfileName, ResolvedCarVisual.MODE_AUTO)
                        dev.caraalink.video.CarMediaBridge.notifyDisplayPrefsChanged()
                        onImageUpdated()
                    },
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("car_image_reset_btn"),
                ) {
                    Text(stringResource(R.string.car_image_clear_photo), color = colors.textSecondary)
                }
            }
        }
    }
}
