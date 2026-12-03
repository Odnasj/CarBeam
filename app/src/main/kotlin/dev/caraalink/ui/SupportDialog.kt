package dev.caraalink.ui

import android.widget.Toast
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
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
import dev.caraalink.settings.AppSettings
import dev.caraalink.support.SupportAsk
import dev.caraalink.ui.theme.Dash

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

/** Support ask & configurable PayPal donation dialog. */
@Composable
fun SupportDialog(
    onDismiss: () -> Unit,
    onSupported: () -> Unit,
    startInEditMode: Boolean = false,
) = Dialog(onDismissRequest = onDismiss) {
    val uri = LocalUriHandler.current
    val context = LocalContext.current
    var savedUrl by rememberSaveable { mutableStateOf(SupportAsk.effectivePaypalUrl(context)) }
    var editing by rememberSaveable { mutableStateOf(startInEditMode || savedUrl == null) }
    var inputUrl by rememberSaveable { mutableStateOf(savedUrl ?: "") }
    var invalidError by rememberSaveable { mutableStateOf(false) }

    Column(
        Modifier
            .clip(RoundedCornerShape(24.dp))
            .background(Dash.Tile)
            .border(1.dp, Dash.TileBorder, RoundedCornerShape(24.dp))
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            stringResource(if (editing) R.string.paypal_config_title else R.string.support_if_helped),
            color = Dash.Teal,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.ExtraBold,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            stringResource(if (editing) R.string.paypal_config_body else R.string.support_popup_body),
            color = Dash.Text,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(18.dp))

        if (editing) {
            OutlinedTextField(
                value = inputUrl,
                onValueChange = {
                    inputUrl = it
                    invalidError = false
                },
                singleLine = true,
                label = { Text(stringResource(R.string.paypal_config_hint)) },
                isError = invalidError,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Dash.Teal,
                    unfocusedBorderColor = Dash.TileBorder,
                    focusedTextColor = Dash.Text,
                    unfocusedTextColor = Dash.Text,
                    focusedLabelColor = Dash.Teal,
                    unfocusedLabelColor = Dash.Muted,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("paypal_url_input"),
            )
            if (invalidError) {
                Spacer(Modifier.height(6.dp))
                Text(
                    stringResource(R.string.paypal_config_invalid),
                    color = Dash.Amber,
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center,
                )
            }
            Spacer(Modifier.height(16.dp))
            GlowButton(
                text = stringResource(R.string.paypal_config_save),
                onClick = {
                    val normalized = SupportAsk.normalizePaypalUrl(inputUrl)
                    if (normalized == null) {
                        invalidError = true
                    } else {
                        AppSettings.setSupportPaypalUrl(context, normalized)
                        savedUrl = normalized
                        inputUrl = normalized
                        editing = false
                        Toast.makeText(context, R.string.paypal_config_saved, Toast.LENGTH_SHORT).show()
                    }
                },
                modifier = Modifier.testTag("paypal_save_button"),
            )
            if (savedUrl != null) {
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TextButton(
                        onClick = {
                            AppSettings.setSupportPaypalUrl(context, "")
                            savedUrl = null
                            inputUrl = ""
                        },
                    ) {
                        Text(stringResource(R.string.paypal_config_clear), color = Dash.Amber)
                    }
                    TextButton(onClick = { editing = false }) {
                        Text(stringResource(R.string.action_cancel), color = Dash.Muted)
                    }
                }
            } else {
                Spacer(Modifier.height(6.dp))
                DashLink(stringResource(R.string.action_close), onDismiss)
            }
        } else {
            val activeUrl = savedUrl
            if (activeUrl != null) {
                PaypalLogoButton {
                    runCatching { uri.openUri(activeUrl) }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    SupportAsk.paypalDisplayLabel(activeUrl),
                    color = Dash.Cyan,
                    style = MaterialTheme.typography.labelMedium,
                )
            } else {
                Text(
                    stringResource(R.string.paypal_not_configured),
                    color = Dash.Muted,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Spacer(Modifier.height(10.dp))
            DashLink(stringResource(R.string.paypal_edit_link)) {
                inputUrl = savedUrl ?: ""
                invalidError = false
                editing = true
            }
            DashLink(stringResource(R.string.support_not_now), onDismiss)
            DashLink(stringResource(R.string.support_already), onSupported)
        }
    }
}

@Composable
fun SupportBanner(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val ink = Color(0xFF07132B)
    Row(
        modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(16.dp))
            .background(Dash.Teal)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .testTag("support_banner"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start,
    ) {
        Icon(painterResource(R.drawable.ic_coffee), contentDescription = null, tint = ink, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(12.dp))
        Text(stringResource(R.string.support_banner), color = ink, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
    }
}
