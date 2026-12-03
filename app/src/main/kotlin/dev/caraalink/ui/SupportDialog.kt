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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import dev.caraalink.R
import dev.caraalink.support.SupportAsk
import dev.caraalink.ui.theme.CarBeamThemeTokens

@Composable
private fun PaypalLogoButton(onClick: () -> Unit) = Box(
    Modifier
        .fillMaxWidth()
        .minimumInteractiveComponentSize()
        .height(54.dp)
        .clip(RoundedCornerShape(27.dp))
        .background(Color(SupportAsk.PAYPAL_GOLD))
        .clickable(onClick = onClick)
        .testTag("paypal_donate_button"),
    contentAlignment = Alignment.Center,
) {
    Image(
        painterResource(R.drawable.paypal_logo),
        contentDescription = stringResource(R.string.support_paypal),
        modifier = Modifier.height(24.dp),
    )
}

/** Support ask & static PayPal donation dialog. */
@Composable
fun SupportDialog(
    onDismiss: () -> Unit,
    onSupported: () -> Unit,
) = Dialog(onDismissRequest = onDismiss) {
    val colors = CarBeamThemeTokens.colors
    val uri = LocalUriHandler.current
    val donationUrl = SupportAsk.DEFAULT_PAYPAL_URL

    Column(
        Modifier
            .clip(RoundedCornerShape(24.dp))
            .background(colors.cardSurface)
            .border(1.dp, colors.cardBorder, RoundedCornerShape(24.dp))
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            stringResource(R.string.support_if_helped),
            color = colors.accent,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            stringResource(R.string.support_popup_body),
            color = colors.textPrimary,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(18.dp))

        PaypalLogoButton {
            runCatching { uri.openUri(donationUrl) }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            SupportAsk.paypalDisplayLabel(donationUrl),
            color = colors.accent,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.testTag("paypal_static_label"),
        )
        Spacer(Modifier.height(10.dp))
        DashLink(stringResource(R.string.support_not_now), onDismiss)
        DashLink(stringResource(R.string.support_already), onSupported)
    }
}

@Composable
fun SupportBanner(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = CarBeamThemeTokens.colors
    Row(
        modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .bentoCard(cornerRadius = 18.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .testTag("support_banner"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start,
    ) {
        Icon(painterResource(R.drawable.ic_coffee), contentDescription = null, tint = colors.accent, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(12.dp))
        Text(stringResource(R.string.support_banner), color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
    }
}
