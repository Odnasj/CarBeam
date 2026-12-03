package dev.caraalink.ui

import android.app.Activity
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.caraalink.R
import dev.caraalink.ui.theme.CarBeamDarkColors

/**
 * Low-distraction night driving screen dim overlay with brightness dampening and single-tap exit.
 */
@Composable
fun DrivingDimOverlay(
    carName: String,
    carConnected: Boolean,
    onExit: () -> Unit,
) {
    val context = LocalContext.current
    val nightColors = CarBeamDarkColors
    DisposableEffect(Unit) {
        val window = (context as? Activity)?.window
        val prev = window?.attributes?.screenBrightness ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        if (window != null) {
            window.attributes = window.attributes.apply { screenBrightness = 0.06f }
        }
        onDispose {
            if (window != null) {
                window.attributes = window.attributes.apply { screenBrightness = prev }
            }
        }
    }
    BackHandler { onExit() }
    Box(
        Modifier
            .fillMaxSize()
            .background(nightColors.scrimOverlay)
            .clickable(onClick = onExit)
            .systemBarsPadding()
            .padding(32.dp)
            .testTag("driving_dim_overlay"),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                painterResource(R.drawable.ic_dim_mode),
                contentDescription = null,
                tint = nightColors.textSecondary,
                modifier = Modifier.size(42.dp),
            )
            Spacer(Modifier.height(16.dp))
            Text(
                carName,
                style = MaterialTheme.typography.headlineSmall,
                color = nightColors.textPrimary.copy(alpha = 0.85f),
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                stringResource(if (carConnected) R.string.home_connected_body else R.string.driving_dim_standby),
                style = MaterialTheme.typography.bodyMedium,
                color = nightColors.textSecondary,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(24.dp))
            Text(
                stringResource(R.string.driving_dim_tap_exit),
                style = MaterialTheme.typography.labelLarge,
                color = nightColors.info,
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .border(1.dp, nightColors.cardBorder, RoundedCornerShape(14.dp))
                    .padding(horizontal = 18.dp, vertical = 12.dp),
            )
        }
    }
}
