package dev.caraalink.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.caraalink.R
import dev.caraalink.settings.AppSettings
import dev.caraalink.ui.theme.CarBeamThemeTokens

@Composable
fun HelpScreen(onBack: () -> Unit, onRunSetup: () -> Unit, onOpenTutorial: () -> Unit = {}) {
    val context = LocalContext.current
    SubScreen(stringResource(R.string.help), onBack) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            HelpCard(R.string.help_blank_q, R.string.help_blank_a, showMenu = true)
            HelpCard(R.string.help_tap_q, R.string.help_tap_a, showMenu = true)
            HelpCard(R.string.help_ask_q, R.string.help_ask_a, showMenu = false)
            HelpCard(R.string.help_obd_q, R.string.help_obd_a, showMenu = false)
            HelpCard(R.string.help_xiaomi_q, R.string.help_xiaomi_a, showMenu = false)
            Spacer(Modifier.height(10.dp))
            GlowButton(
                text = stringResource(R.string.tutorial_open),
                onClick = onOpenTutorial,
                modifier = Modifier.testTag("help_tutorial_button"),
            )
            Spacer(Modifier.height(10.dp))
            GlowButton(
                text = stringResource(R.string.help_setup_again),
                onClick = {
                    AppSettings.setSetupComplete(context, false)
                    AppSettings.setDevModeConfirmed(context, false)
                    onRunSetup()
                },
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun HelpCard(question: Int, answer: Int, showMenu: Boolean) {
    val colors = CarBeamThemeTokens.colors
    Column(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 12.dp)
            .bentoCard(cornerRadius = 22.dp)
            .padding(18.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Spacer(
                Modifier
                    .size(8.dp)
                    .background(colors.accent, CircleShape),
            )
            Spacer(Modifier.width(10.dp))
            Text(
                stringResource(question),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary,
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(stringResource(answer), style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary)
        if (showMenu) {
            Spacer(Modifier.height(12.dp))
            MenuHint(stringResource(R.string.menu_start_server))
        }
    }
}
