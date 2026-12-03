package dev.caraalink.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.caraalink.R
import dev.caraalink.settings.DashboardConfig
import dev.caraalink.ui.theme.CarBeamThemeTokens
import dev.caraalink.video.CarMediaBridge

/**
 * Dedicated Multimedia hub screen combining live playback controls and car/phone streaming apps,
 * directly reachable hands-free via voice command or navigation.
 */
@Composable
fun MultimediaScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = CarBeamThemeTokens.colors
    val mediaState by CarMediaBridge.state.collectAsStateWithLifecycle()
    var dashboardConfig by remember(context) { mutableStateOf(DashboardConfig.load(context)) }

    SubScreen(stringResource(R.string.multimedia_title), onBack) {
        Column(
            Modifier
                .padding(horizontal = 16.dp)
                .testTag("multimedia_screen"),
        ) {
            Text(
                stringResource(R.string.multimedia_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textSecondary,
            )
            Spacer(Modifier.height(14.dp))
            CockpitNowPlayingBar(mediaState = mediaState)
            Spacer(Modifier.height(12.dp))
            StreamingHubCard(
                config = dashboardConfig,
                onUpdateConfig = { updated ->
                    dashboardConfig = updated
                    DashboardConfig.save(context, updated)
                },
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}
