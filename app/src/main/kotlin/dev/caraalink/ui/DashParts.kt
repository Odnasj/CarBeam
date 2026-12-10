package dev.caraalink.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.caraalink.R
import dev.caraalink.ui.theme.CarBeamThemeTokens
import dev.caraalink.ui.theme.OutfitFontFamily

enum class Lamp { ON, OFF, ALERT }

/** Clean EV light canvas background (or dark canvas when rendered in car mode). */
fun Modifier.dashGlow(): Modifier = composed {
    val colors = CarBeamThemeTokens.colors
    background(colors.canvas)
}

/** Standard EV Bento card container with 22.dp corner radius, subtle border, and soft lift. */
fun Modifier.bentoCard(
    cornerRadius: Dp = 22.dp,
    borderColor: Color? = null,
    elevation: Dp = 2.dp,
): Modifier = composed {
    val colors = CarBeamThemeTokens.colors
    val shape = RoundedCornerShape(cornerRadius)
    shadow(
        elevation = elevation,
        shape = shape,
        ambientColor = colors.quickActionShadow,
        spotColor = colors.quickActionShadow,
    )
        .clip(shape)
        .background(colors.cardSurface)
        .border(1.dp, borderColor ?: colors.cardBorder, shape)
}

/** Compact instrument indicator card for Server, Link, and Car status. */
@Composable
fun Telltale(icon: Painter, label: String, lamp: Lamp, modifier: Modifier = Modifier) {
    val colors = CarBeamThemeTokens.colors
    val accent = when (lamp) {
        Lamp.ON -> colors.success
        Lamp.ALERT -> colors.warning
        Lamp.OFF -> colors.textSecondary
    }
    val container = when (lamp) {
        Lamp.ON -> colors.successContainer.copy(alpha = 0.45f)
        Lamp.ALERT -> colors.warningContainer.copy(alpha = 0.55f)
        Lamp.OFF -> colors.cardSurface
    }
    val border = when (lamp) {
        Lamp.ON -> colors.success.copy(alpha = 0.35f)
        Lamp.ALERT -> colors.warning.copy(alpha = 0.45f)
        Lamp.OFF -> colors.cardBorder
    }
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(container)
            .border(1.dp, border, shape)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
        Spacer(Modifier.height(4.dp))
        Text(
            label.uppercase(),
            color = if (lamp == Lamp.OFF) colors.textSecondary else colors.textPrimary,
            fontFamily = OutfitFontFamily,
            fontSize = 10.sp,
            letterSpacing = 0.8.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Primary EV action button in cobalt blue with crisp white typography. */
@Composable
fun GlowButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = CarBeamThemeTokens.colors
    Button(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = colors.accent,
            contentColor = MaterialTheme.colorScheme.onPrimary,
        ),
        modifier = modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .height(54.dp),
    ) {
        Text(
            text = text,
            fontFamily = OutfitFontFamily,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** High-priority attention button when driver action is required. */
@Composable
fun AmberButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = CarBeamThemeTokens.colors
    Button(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = colors.warning,
            contentColor = colors.onWarning,
        ),
        modifier = modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .height(54.dp),
    ) {
        Text(
            text = text,
            fontFamily = OutfitFontFamily,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Secondary action link under primary controls. */
@Composable
fun DashLink(text: String, onClick: () -> Unit) {
    val colors = CarBeamThemeTokens.colors
    Text(
        text = text,
        color = colors.accent,
        fontFamily = OutfitFontFamily,
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    )
}

/** Author attribution and build stamp under the wordmark and in Settings. */
@Composable
fun Byline(modifier: Modifier = Modifier, tint: Color? = null) {
    val colors = CarBeamThemeTokens.colors
    Text(
        "${stringResource(R.string.made_by)} · v${dev.caraalink.BuildConfig.VERSION_NAME} (${dev.caraalink.BuildConfig.GIT_SHA})",
        modifier = modifier,
        color = tint ?: colors.textSecondary,
        style = MaterialTheme.typography.labelSmall,
    )
}

/** CarBeam emblem used in brand headers and about page. */
@Composable
fun CarBeamLogoMark(modifier: Modifier = Modifier, size: Dp = 38.dp) {
    val colors = CarBeamThemeTokens.colors
    val shape = RoundedCornerShape(11.dp)
    Image(
        painter = painterResource(R.drawable.carbeam_ev_icon_1796272561845),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = modifier
            .size(size)
            .clip(shape)
            .border(1.dp, colors.cardBorder, shape),
    )
}

/** "CARBEAM" wordmark with logo and settings button. */
@Composable
fun DashTopBar(onOpenSettings: () -> Unit) {
    val colors = CarBeamThemeTokens.colors
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 16.dp, top = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
            CarBeamLogoMark()
            Spacer(Modifier.width(12.dp))
            Column {
                Text(
                    stringResource(R.string.app_name).uppercase(),
                    color = colors.textPrimary,
                    fontFamily = OutfitFontFamily,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.4.sp,
                )
                Byline()
            }
        }
        IconButton(
            onClick = onOpenSettings,
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(colors.cardSurface)
                .border(1.dp, colors.cardBorder, RoundedCornerShape(14.dp))
                .testTag("dash_settings_button"),
        ) {
            Icon(
                Icons.Rounded.Settings,
                contentDescription = stringResource(R.string.settings),
                tint = colors.textPrimary,
            )
        }
    }
}

@Composable
fun ExitAppConfirmDialog(
    onDismiss: () -> Unit,
    onConfirmExit: () -> Unit,
) {
    val colors = CarBeamThemeTokens.colors
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.cardSurface,
        titleContentColor = colors.textPrimary,
        textContentColor = colors.textSecondary,
        modifier = Modifier.testTag("exit_app_confirm_dialog"),
        title = {
            Text(
                text = stringResource(R.string.exit_app_confirm_title),
                fontFamily = OutfitFontFamily,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary,
            )
        },
        text = {
            Text(
                text = stringResource(R.string.exit_app_confirm_body),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textSecondary,
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirmExit,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.warning,
                    contentColor = colors.onWarning,
                ),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("exit_app_confirm_button"),
            ) {
                Text(
                    text = stringResource(R.string.exit_app_confirm_button),
                    fontFamily = OutfitFontFamily,
                    fontWeight = FontWeight.Bold,
                )
            }
        },
        dismissButton = {
            androidx.compose.material3.TextButton(
                onClick = onDismiss,
                modifier = Modifier.minimumInteractiveComponentSize(),
            ) {
                Text(
                    text = stringResource(R.string.action_cancel),
                    color = colors.textSecondary,
                )
            }
        },
    )
}
