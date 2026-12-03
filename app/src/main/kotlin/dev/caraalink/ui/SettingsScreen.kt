package dev.caraalink.ui

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.caraalink.R
import dev.caraalink.settings.AppLanguage
import dev.caraalink.settings.AppSettings
import dev.caraalink.ui.theme.Dash
import dev.caraalink.ui.theme.DisplayFontFamily
import dev.caraalink.update.UpdateChecker

/** Page with a framed back button and a title; Settings, Help, About and Nearby share it. */
@Composable
fun SubScreen(title: String, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxSize().dashGlow(Dash.GlowIdle), color = Color.Transparent, contentColor = Dash.Text) {
        Column(
            Modifier.fillMaxSize().systemBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.fillMaxSize().widthIn(max = 600.dp)) {
                Row(
                    Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Dash.Tile)
                            .border(1.dp, Dash.TileBorder, RoundedCornerShape(14.dp)),
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = title,
                            tint = Dash.Teal,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(
                        title.uppercase(),
                        color = Dash.Teal,
                        fontFamily = DisplayFontFamily,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.6.sp,
                    )
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), content = content)
            }
        }
    }
}

@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onLanguage: () -> Unit,
    onHelp: () -> Unit,
    onAbout: () -> Unit,
    onSupport: () -> Unit,
    onConfigurePaypal: () -> Unit = onSupport,
    onOpenTutorial: () -> Unit = {},
    onOpenDiagnostics: () -> Unit = {},
    onOpenBugReport: () -> Unit = {},
    onOpenAdvanced: () -> Unit = {},
) {
    val context = LocalContext.current
    val currentLanguage = remember { AppLanguage.activeLanguage(context) }
    val configuredPaypal = dev.caraalink.support.SupportAsk.effectivePaypalUrl(context)
    SubScreen(stringResource(R.string.settings), onBack) {
        WirelessCarRow()
        DashGroup {
            SettingsRow(
                icon = painterResource(R.drawable.ic_language),
                label = stringResource(R.string.settings_language),
                supporting = currentLanguage.nativeName,
                trailing = {
                    Text(
                        currentLanguage.badge,
                        color = Dash.Teal,
                        fontFamily = DisplayFontFamily,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier
                            .background(Dash.GlowTeal, RoundedCornerShape(8.dp))
                            .border(1.dp, Dash.Teal.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                },
                modifier = Modifier.testTag("settings_language_row"),
                onClick = onLanguage,
            )
            DashDivider()
            SettingsRow(
                icon = painterResource(R.drawable.ic_school),
                label = stringResource(R.string.tutorial_open),
                supporting = stringResource(R.string.tutorial_card_subtitle),
                modifier = Modifier.testTag("settings_tutorial_row"),
                onClick = onOpenTutorial,
            )
            DashDivider()
            SettingsRow(
                icon = painterResource(R.drawable.ic_diagnostics),
                label = stringResource(R.string.diagnostics_title),
                supporting = stringResource(R.string.diagnostics_subtitle),
                modifier = Modifier.testTag("settings_diagnostics_row"),
                onClick = onOpenDiagnostics,
            )
            DashDivider()
            SettingsRow(
                icon = painterResource(R.drawable.ic_bug_report),
                label = stringResource(R.string.bug_report_title),
                supporting = stringResource(R.string.bug_report_subtitle),
                modifier = Modifier.testTag("settings_bug_report_row"),
                onClick = onOpenBugReport,
            )
            DashDivider()
            SettingsRow(rememberVectorPainter(Icons.Rounded.Refresh), stringResource(R.string.settings_updates)) {
                UpdateChecker.checkNow(context, manual = true)
            }
            DashDivider()
            SettingsRow(painterResource(R.drawable.ic_help), stringResource(R.string.help), onClick = onHelp)
            DashDivider()
            SettingsRow(
                icon = painterResource(R.drawable.ic_coffee),
                label = stringResource(R.string.settings_paypal),
                supporting = configuredPaypal?.let { dev.caraalink.support.SupportAsk.paypalDisplayLabel(it) }
                    ?: stringResource(R.string.paypal_not_configured),
                modifier = Modifier.testTag("settings_paypal_row"),
                onClick = onConfigurePaypal,
            )
            DashDivider()
            SettingsRow(rememberVectorPainter(Icons.Rounded.Info), stringResource(R.string.settings_about), onClick = onAbout)
            DashDivider()
            SettingsRow(painterResource(R.drawable.ic_tune), stringResource(R.string.settings_advanced), onClick = onOpenAdvanced)
        }
        Byline(Modifier.padding(horizontal = 24.dp, vertical = 16.dp))
    }
}

/** The remembered car, with Forget; hidden when there is none. */
@Composable
private fun WirelessCarRow() {
    val context = LocalContext.current
    var car by remember { mutableStateOf(AppSettings.wirelessCar(context)) }
    val name = car?.name ?: return
    DashGroup {
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            headlineContent = { Text(stringResource(R.string.settings_wireless_car), style = MaterialTheme.typography.bodyLarge, color = Dash.Text) },
            supportingContent = { Text(name, color = Dash.Muted) },
            leadingContent = {
                Box(
                    Modifier.size(38.dp).background(Dash.GlowTeal, RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(painterResource(R.drawable.ic_car), contentDescription = null, tint = Dash.Teal, modifier = Modifier.size(20.dp))
                }
            },
            trailingContent = {
                TextButton(onClick = {
                    AppSettings.setWirelessCar(context, null)
                    car = null
                }) { Text(stringResource(R.string.settings_forget), fontWeight = FontWeight.Bold, color = Dash.Amber) }
            },
        )
    }
}

/** A dashboard tile holding a few rows. */
@Composable
fun DashGroup(content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).clip(shape).background(Dash.Tile).border(1.dp, Dash.TileBorder, shape),
        content = content,
    )
}

@Composable
fun DashDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 16.dp),
        thickness = 1.dp,
        color = Dash.TileBorder.copy(alpha = 0.65f),
    )
}

@Composable
private fun SettingsRow(
    icon: Painter,
    label: String,
    supporting: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    // Each label reads in its own script's direction (the support row is Arabic on every phone) but stays on the list's side.
    val side = if (LocalLayoutDirection.current == LayoutDirection.Ltr) TextAlign.Left else TextAlign.Right
    val own = TextStyle(textDirection = TextDirection.Content, textAlign = side)
    ListItem(
        headlineContent = { Text(label, style = MaterialTheme.typography.bodyLarge.merge(own), color = Dash.Text, fontWeight = FontWeight.Medium) },
        supportingContent = supporting?.let { { Text(it, color = Dash.Muted, style = LocalTextStyle.current.merge(own)) } },
        leadingContent = {
            Box(
                Modifier.size(38.dp).background(Dash.Track, RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = Dash.Teal, modifier = Modifier.size(20.dp))
            }
        },
        trailingContent = trailing,
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = modifier.clickable(onClick = onClick),
    )
}
