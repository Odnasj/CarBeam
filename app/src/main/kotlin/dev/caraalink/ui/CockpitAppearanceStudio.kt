package dev.caraalink.ui

import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.caraalink.R
import dev.caraalink.aa.NightMode
import dev.caraalink.settings.AppSettings
import dev.caraalink.settings.CockpitAccentStyle
import dev.caraalink.settings.CockpitAppearancePrefs
import dev.caraalink.settings.CockpitCornerStyle
import dev.caraalink.settings.CockpitDayNightOverride
import dev.caraalink.settings.CockpitGlassLevel
import dev.caraalink.settings.CockpitShellStyle
import dev.caraalink.settings.CockpitThemeId
import dev.caraalink.settings.CockpitWallpaperStyle
import dev.caraalink.ui.car3d.CarPaintColor
import dev.caraalink.ui.theme.CarBeamThemeTokens
import dev.caraalink.ui.theme.OutfitFontFamily
import dev.caraalink.video.CarMediaBridge
import dev.caraalink.video.CockpitThemes

/**
 * Synchronized phone Compose Studio for CarBeam's customizable Automotive OS:
 * OS Interface Shell, Day/Night pair, 4 Light + 5 Dark Themes, Accent Overrides,
 * Glassmorphism, Corner Radii, Wallpapers, and Projection Brightness — synced live
 * to the projected car display with 0ms reconnects.
 */
@Composable
fun CockpitAppearanceStudioCard(
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val colors = CarBeamThemeTokens.colors
    val config = LocalConfiguration.current
    val systemDark = (config.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    val bridgeState by CarMediaBridge.state.collectAsStateWithLifecycle()

    var prefs by remember(bridgeState.displayPrefsVersion) {
        mutableStateOf(CockpitAppearancePrefs.load(context))
    }
    val carPaintArgb = remember(bridgeState.displayPrefsVersion) {
        CarPaintColor.fromKey(AppSettings.carPaintColorKey(context)).argb
    }
    val solarNight = remember(bridgeState.displayPrefsVersion) {
        NightMode.current(context)
    }
    val previewPalette = remember(prefs, systemDark, solarNight, carPaintArgb) {
        CockpitThemes.resolvePalette(
            prefs = prefs,
            systemDark = systemDark,
            solarNight = solarNight,
            carPaintArgb = carPaintArgb,
        )
    }

    fun commit(updated: CockpitAppearancePrefs) {
        prefs = updated
        CockpitAppearancePrefs.save(context, updated)
        CarMediaBridge.notifyDisplayPrefsChanged()
    }

    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(colors.canvas)
            .border(1.dp, colors.cardBorder, RoundedCornerShape(18.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Header + Reset
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Icon(
                    painter = painterResource(R.drawable.ic_palette),
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(R.string.cockpit_studio_title),
                    fontFamily = OutfitFontFamily,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary,
                )
            }
            TextButton(
                onClick = { commit(CockpitAppearancePrefs.default()) },
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("studio_reset_btn"),
            ) {
                Text(
                    stringResource(R.string.cockpit_edit_reset),
                    color = colors.warning,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }

        // Live Automotive Head Unit Preview Card
        val previewCardShape = RoundedCornerShape(prefs.cornerStyle.cardRadiusDp.coerceAtMost(20).dp)
        val previewPillShape = RoundedCornerShape(prefs.cornerStyle.pillRadiusDp.coerceAtMost(14).dp)
        val dimAlpha = ((100 - prefs.brightnessPercent.coerceIn(25, 100)) / 100f) * 0.72f
        Box(
            Modifier
                .fillMaxWidth()
                .height(106.dp)
                .clip(previewCardShape)
                .background(
                    Brush.verticalGradient(
                        listOf(Color(previewPalette.bgTop), Color(previewPalette.bgBottom)),
                    ),
                )
                .border(1.dp, Color(previewPalette.cardBorder), previewCardShape),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .fillMaxHeight()
                    .padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (prefs.shellStyle == CockpitShellStyle.AUTO_DOCK) {
                    Column(
                        Modifier
                            .width(26.dp)
                            .fillMaxHeight()
                            .clip(previewPillShape)
                            .background(Color(previewPalette.headerSurface))
                            .border(1.dp, Color(previewPalette.cardBorder), previewPillShape)
                            .padding(vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Box(Modifier.size(10.dp).clip(CircleShape).background(Color(previewPalette.accent)))
                        Box(Modifier.size(8.dp).clip(CircleShape).background(Color(previewPalette.textSecondary).copy(alpha = 0.5f)))
                        Box(Modifier.size(8.dp).clip(CircleShape).background(Color(previewPalette.textSecondary).copy(alpha = 0.5f)))
                    }
                }
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    // Header / Cluster strip preview
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(22.dp)
                            .clip(previewPillShape)
                            .background(Color(previewPalette.headerSurface))
                            .border(1.dp, Color(previewPalette.cardBorder), previewPillShape)
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            stringResource(prefs.shellStyle.labelRes),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(previewPalette.textPrimary),
                            maxLines = 1,
                        )
                        Text(
                            stringResource(previewPalette.theme.labelRes),
                            fontSize = 9.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(previewPalette.accent),
                            maxLines = 1,
                        )
                    }
                    // Cards row preview
                    Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(
                            Modifier
                                .weight(1.25f)
                                .fillMaxHeight()
                                .clip(previewPillShape)
                                .background(Color(previewPalette.cardSurface))
                                .border(1.dp, Color(previewPalette.cardBorder), previewPillShape)
                                .padding(8.dp),
                        ) {
                            Text(
                                "68 km/h",
                                fontFamily = OutfitFontFamily,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(previewPalette.textPrimary),
                                modifier = Modifier.align(Alignment.TopStart),
                            )
                            Box(
                                Modifier
                                    .width(44.dp)
                                    .height(6.dp)
                                    .clip(CircleShape)
                                    .background(Color(previewPalette.accent))
                                    .align(Alignment.BottomStart),
                            )
                        }
                        Box(
                            Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(previewPillShape)
                                .background(Color(previewPalette.cardElevated))
                                .border(1.dp, Color(previewPalette.cardBorder), previewPillShape)
                                .padding(8.dp),
                        ) {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .height(14.dp)
                                    .clip(previewPillShape)
                                    .background(Color(previewPalette.ctaBg))
                                    .align(Alignment.BottomCenter),
                            )
                        }
                    }
                }
            }
            if (dimAlpha > 0f) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .fillMaxHeight()
                        .background(Color.Black.copy(alpha = dimAlpha)),
                )
            }
        }

        // 1. OS Shell Style (2x2)
        StudioSectionLabel(stringResource(R.string.cockpit_studio_shell_section))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            CockpitShellStyle.entries.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (shell in pair) {
                        val selected = prefs.shellStyle == shell
                        Column(
                            Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (selected) colors.accentSoft else colors.cardSurface)
                                .border(
                                    width = if (selected) 1.5.dp else 1.dp,
                                    color = if (selected) colors.accent else colors.cardBorder,
                                    shape = RoundedCornerShape(14.dp),
                                )
                                .clickable { commit(prefs.copy(shellStyle = shell)) }
                                .padding(horizontal = 10.dp, vertical = 10.dp)
                                .testTag("studio_shell_${shell.key}"),
                        ) {
                            Text(
                                stringResource(shell.labelRes),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (selected) colors.accent else colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                stringResource(shell.descRes),
                                fontSize = 10.sp,
                                color = colors.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }

        // 2. Day / Night Override
        StudioSectionLabel(stringResource(R.string.settings_day_night_title))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (mode in CockpitDayNightOverride.entries) {
                StudioChoiceChip(
                    label = stringResource(mode.labelRes),
                    selected = prefs.dayNightOverride == mode,
                    onClick = { commit(prefs.copy(dayNightOverride = mode)) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("studio_dn_${mode.key}"),
                )
            }
        }

        // 3. Day (Light) Themes
        StudioSectionLabel(stringResource(R.string.cockpit_studio_day_themes))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(CockpitThemeId.lightThemes) { themeId ->
                ThemeSwatchTile(
                    themeId = themeId,
                    selected = prefs.dayTheme == themeId,
                    onClick = { commit(prefs.copy(dayTheme = themeId)) },
                    modifier = Modifier.testTag("studio_day_theme_${themeId.key}"),
                )
            }
        }

        // 4. Night (Dark) Themes
        StudioSectionLabel(stringResource(R.string.cockpit_studio_night_themes))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(CockpitThemeId.darkThemes) { themeId ->
                ThemeSwatchTile(
                    themeId = themeId,
                    selected = prefs.nightTheme == themeId,
                    onClick = { commit(prefs.copy(nightTheme = themeId)) },
                    modifier = Modifier.testTag("studio_night_theme_${themeId.key}"),
                )
            }
        }

        // 5. Accent Override
        StudioSectionLabel(stringResource(R.string.cockpit_studio_accent_section))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(CockpitAccentStyle.entries) { acc ->
                val selected = prefs.accentOverride == acc
                val dotColor = when (acc) {
                    CockpitAccentStyle.CAR_PAINT -> Color(carPaintArgb)
                    CockpitAccentStyle.THEME_DEFAULT -> Color(previewPalette.accent)
                    else -> Color(acc.swatchArgb)
                }
                Row(
                    Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (selected) colors.accentSoft else colors.cardSurface)
                        .border(1.dp, if (selected) colors.accent else colors.cardBorder, RoundedCornerShape(12.dp))
                        .clickable { commit(prefs.copy(accentOverride = acc)) }
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                        .testTag("studio_accent_${acc.key}"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        Modifier
                            .size(14.dp)
                            .clip(CircleShape)
                            .background(dotColor)
                            .border(1.dp, colors.cardBorder, CircleShape),
                    )
                    Text(
                        stringResource(acc.labelRes),
                        fontSize = 11.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) colors.accent else colors.textPrimary,
                    )
                }
            }
        }

        // 6. Ambient Wallpaper
        StudioSectionLabel(stringResource(R.string.cockpit_studio_wallpaper_section))
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            CockpitWallpaperStyle.entries.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (wp in pair) {
                        StudioChoiceChip(
                            label = stringResource(wp.labelRes),
                            selected = prefs.wallpaperStyle == wp,
                            onClick = { commit(prefs.copy(wallpaperStyle = wp)) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }

        // 7. Glass & Corner Style
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                StudioSectionLabel(stringResource(R.string.cockpit_studio_glass_section))
                for (gl in CockpitGlassLevel.entries) {
                    StudioChoiceChip(
                        label = stringResource(gl.labelRes),
                        selected = prefs.glassLevel == gl,
                        onClick = { commit(prefs.copy(glassLevel = gl)) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                StudioSectionLabel(stringResource(R.string.cockpit_studio_corners_section))
                for (cr in CockpitCornerStyle.entries) {
                    StudioChoiceChip(
                        label = stringResource(cr.labelRes),
                        selected = prefs.cornerStyle == cr,
                        onClick = { commit(prefs.copy(cornerStyle = cr)) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        // 8. Projection Brightness Slider (25%..100%)
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StudioSectionLabel(stringResource(R.string.cockpit_brightness_label))
            Text(
                "${prefs.brightnessPercent}%",
                fontFamily = OutfitFontFamily,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = colors.accent,
            )
        }
        Slider(
            value = prefs.brightnessPercent.toFloat(),
            onValueChange = { raw ->
                commit(prefs.copy(brightnessPercent = raw.toInt().coerceIn(25, 100)))
            },
            valueRange = 25f..100f,
            colors = SliderDefaults.colors(
                thumbColor = colors.accent,
                activeTrackColor = colors.accent,
                inactiveTrackColor = colors.cardBorder,
            ),
            modifier = Modifier.testTag("studio_brightness_slider"),
        )
    }
}

@Composable
fun CockpitAppearanceStudioDialog(
    onDismiss: () -> Unit,
) {
    val colors = CarBeamThemeTokens.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.cardSurface,
        titleContentColor = colors.textPrimary,
        textContentColor = colors.textPrimary,
        title = {
            Text(
                stringResource(R.string.cockpit_studio_title),
                fontFamily = OutfitFontFamily,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                CockpitAppearanceStudioCard()
            }
        },
        confirmButton = {
            OutlinedButton(
                onClick = onDismiss,
                border = BorderStroke(1.dp, colors.accent),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.accent),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
            ) {
                Text(stringResource(R.string.cockpit_edit_done), fontWeight = FontWeight.Bold)
            }
        },
    )
}

@Composable
private fun ThemeSwatchTile(
    themeId: CockpitThemeId,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sample = remember(themeId) { CockpitThemes.paletteForId(themeId) }
    val colors = CarBeamThemeTokens.colors
    Column(
        modifier
            .width(116.dp)
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(14.dp))
            .background(Color(sample.cardSurface))
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) colors.accent else Color(sample.cardBorder),
                shape = RoundedCornerShape(14.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(13.dp)
                    .clip(CircleShape)
                    .background(Color(sample.bgTop))
                    .border(1.dp, Color(sample.cardBorder), CircleShape),
            )
            Box(
                Modifier
                    .size(13.dp)
                    .clip(CircleShape)
                    .background(Color(sample.accent)),
            )
        }
        Text(
            stringResource(themeId.labelRes),
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = Color(sample.textPrimary),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun StudioChoiceChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = CarBeamThemeTokens.colors
    Box(
        modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) colors.accent else colors.cardSurface)
            .border(1.dp, if (selected) colors.accent else colors.cardBorder, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = if (selected) MaterialTheme.colorScheme.onPrimary else colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun StudioSectionLabel(text: String) {
    val colors = CarBeamThemeTokens.colors
    Text(
        text.uppercase(),
        fontFamily = OutfitFontFamily,
        fontSize = 10.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.sp,
        color = colors.accent,
    )
}
