package dev.caraalink.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.caraalink.BuildConfig
import dev.caraalink.R
import dev.caraalink.ui.theme.CarBeamThemeTokens
import dev.caraalink.ui.theme.OutfitFontFamily

private const val CREDIT_URL = "https://github.com/JObersi10/CarAALink"
private const val LICENSE_URL = "https://github.com/alimorgaan/AA-Bridge/blob/main/LICENSE"
private const val SOURCE_URL = "https://github.com/alimorgaan/AA-Bridge"

@Composable
fun AboutScreen(onBack: () -> Unit) {
    val colors = CarBeamThemeTokens.colors
    SubScreen(stringResource(R.string.settings_about), onBack) {
        Spacer(Modifier.height(12.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .bentoCard(cornerRadius = 22.dp)
                .padding(vertical = 28.dp, horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .size(92.dp)
                    .shadow(8.dp, RoundedCornerShape(22.dp), ambientColor = colors.quickActionShadow, spotColor = colors.quickActionShadow)
                    .clip(RoundedCornerShape(22.dp))
                    .border(1.5.dp, colors.cardBorder, RoundedCornerShape(22.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painter = painterResource(R.drawable.carbeam_ev_icon_1796272561845),
                    contentDescription = stringResource(R.string.app_name),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(92.dp),
                )
            }
            Spacer(Modifier.height(14.dp))
            Text(
                stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineMedium,
                color = colors.textPrimary,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.made_by),
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
            )
            Spacer(Modifier.height(10.dp))
            Text(
                "v${BuildConfig.VERSION_NAME} (${BuildConfig.GIT_SHA})",
                color = colors.accent,
                fontFamily = OutfitFontFamily,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .background(colors.accentSoft, RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 5.dp),
            )
            Spacer(Modifier.height(6.dp))
            Text(
                BuildConfig.APPLICATION_ID,
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary,
            )
        }

        Spacer(Modifier.height(14.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .bentoCard(cornerRadius = 22.dp)
                .padding(horizontal = 18.dp, vertical = 16.dp),
        ) {
            Text(
                stringResource(R.string.about_highlights_title, BuildConfig.VERSION_NAME),
                style = MaterialTheme.typography.titleSmall,
                color = colors.accent,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(10.dp))
            listOf(
                R.string.about_hl_cockpit,
                R.string.about_hl_geely,
                R.string.about_hl_obd,
                R.string.about_hl_voice,
                R.string.about_hl_diag,
            ).forEach { resId ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Text(
                        "•",
                        color = colors.accent,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(end = 8.dp),
                    )
                    Text(
                        stringResource(resId),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        DashGroup {
            AboutLinkRow(stringResource(R.string.about_credit), CREDIT_URL)
            DashDivider()
            AboutLinkRow(stringResource(R.string.about_license), LICENSE_URL)
            DashDivider()
            AboutLinkRow(stringResource(R.string.about_source), SOURCE_URL)
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun AboutLinkRow(label: String, url: String) {
    val colors = CarBeamThemeTokens.colors
    val uriHandler = LocalUriHandler.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clickable { runCatching { uriHandler.openUri(url) } }
            .padding(horizontal = 18.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyLarge,
            color = colors.textPrimary,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(12.dp))
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = colors.accent,
        )
    }
}
