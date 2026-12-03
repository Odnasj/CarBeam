package dev.caraalink.ui

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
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
import dev.caraalink.ui.theme.Dash
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun rememberCarBitmap(path: String?): ImageBitmap? {
    val bitmap by produceState<ImageBitmap?>(initialValue = null, key1 = path) {
        value = if (path.isNullOrBlank()) {
            null
        } else {
            withContext(Dispatchers.IO) {
                runCatching { BitmapFactory.decodeFile(path)?.asImageBitmap() }.getOrNull()
            }
        }
    }
    return bitmap
}

@Composable
fun CarAvatarImage(
    visual: ResolvedCarVisual,
    contentDescription: String?,
    modifier: Modifier = Modifier,
) {
    val customBitmap = rememberCarBitmap(if (visual.hasCustomPhoto) visual.customImagePath else null)
    if (customBitmap != null) {
        Image(
            bitmap = customBitmap,
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            modifier = modifier,
        )
    } else {
        Image(
            painter = painterResource(visual.style.drawableRes),
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            modifier = modifier,
        )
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
                onImageUpdated()
            }
        }
    }

    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Dash.Track)
            .border(1.dp, Dash.TileBorder, shape)
            .padding(14.dp)
            .testTag("car_image_picker_card"),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Dash.Background)
                    .border(1.dp, Dash.Teal.copy(alpha = 0.45f), RoundedCornerShape(14.dp)),
            ) {
                CarAvatarImage(
                    visual = visual,
                    contentDescription = visual.detected.displayName ?: stringResource(visual.style.labelRes),
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.car_image_section_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = Dash.Text,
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
                    color = if (!detectedName.isNullOrBlank()) Dash.Teal else Dash.Muted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (visual.hasCustomPhoto) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        stringResource(R.string.car_image_custom_label),
                        style = MaterialTheme.typography.labelSmall,
                        color = Dash.Cyan,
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
                    selectedContainerColor = Dash.GlowTeal,
                    selectedLabelColor = Dash.Teal,
                    selectedLeadingIconColor = Dash.Teal,
                ),
                modifier = Modifier.testTag("car_style_chip_auto"),
            )
            for (style in CarBodyStyle.entries) {
                val selected = visual.modeKey == style.key
                FilterChip(
                    selected = selected,
                    onClick = {
                        CarImageStore.saveSelection(context, activeProfileName, style.key)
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
                        selectedContainerColor = Dash.GlowTeal,
                        selectedLabelColor = Dash.Teal,
                        selectedLeadingIconColor = Dash.Teal,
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
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, Dash.Teal.copy(alpha = 0.5f)),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Dash.Teal),
                modifier = Modifier
                    .weight(1f)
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
                        onImageUpdated()
                    },
                    modifier = Modifier.testTag("car_image_reset_btn"),
                ) {
                    Text(stringResource(R.string.car_image_clear_photo), color = Dash.Muted)
                }
            }
        }
    }
}
