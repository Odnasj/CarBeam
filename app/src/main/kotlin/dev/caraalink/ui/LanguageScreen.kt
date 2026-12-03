package dev.caraalink.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.caraalink.R
import dev.caraalink.settings.AppLanguage
import dev.caraalink.settings.AppSettings
import dev.caraalink.ui.theme.Dash

@Composable
fun LanguageScreen(
    isOnboarding: Boolean,
    onBack: (() -> Unit)? = null,
    onContinue: () -> Unit,
) {
    val context = LocalContext.current
    var selected by remember { mutableStateOf(AppLanguage.activeLanguage(context)) }

    Surface(
        modifier = Modifier.fillMaxSize().dashGlow(Dash.GlowIdle),
        color = Color.Transparent,
        contentColor = Dash.Text,
    ) {
        Column(
            modifier = Modifier.fillMaxSize().systemBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().widthIn(max = 600.dp).weight(1f),
            ) {
                if (onBack != null) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Dash.Tile)
                                .border(1.dp, Dash.TileBorder, RoundedCornerShape(14.dp))
                                .testTag("language_back_button"),
                        ) {
                            Icon(
                                Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = stringResource(R.string.settings),
                                tint = Dash.Teal,
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Text(
                            stringResource(R.string.settings_language).uppercase(),
                            color = Dash.Teal,
                            fontFamily = dev.caraalink.ui.theme.DisplayFontFamily,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 1.6.sp,
                        )
                    }
                } else {
                    BrandBar()
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 24.dp),
                ) {
                    Spacer(Modifier.height(if (onBack != null) 8.dp else 4.dp))
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .background(Dash.GlowTeal, RoundedCornerShape(16.dp))
                            .border(1.dp, Dash.Teal.copy(alpha = 0.35f), RoundedCornerShape(16.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_language),
                            contentDescription = null,
                            tint = Dash.Teal,
                            modifier = Modifier.size(26.dp),
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                    Text(
                        stringResource(R.string.language_title),
                        style = MaterialTheme.typography.headlineMedium,
                        color = Dash.Text,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        stringResource(R.string.language_subtitle),
                        style = MaterialTheme.typography.bodyLarge,
                        color = Dash.Muted,
                    )
                    Spacer(Modifier.height(20.dp))

                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        AppLanguage.entries.forEach { language ->
                            LanguageOptionCard(
                                language = language,
                                isSelected = language == selected,
                                onClick = {
                                    selected = language
                                    AppLanguage.apply(context, language)
                                },
                            )
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 24.dp, vertical = 16.dp),
                ) {
                    GlowButton(
                        text = stringResource(if (isOnboarding) R.string.language_continue else R.string.language_done),
                        onClick = {
                            AppSettings.setLanguageSelected(context, true)
                            AppLanguage.apply(context, selected)
                            onContinue()
                        },
                        modifier = Modifier.testTag("language_continue_button"),
                    )
                }
            }
        }
    }
}

@Composable
private fun LanguageOptionCard(
    language: AppLanguage,
    isSelected: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    val localizedSubtitle = stringResource(language.localizedNameRes)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clip(shape)
            .background(if (isSelected) Dash.GlowTeal else Dash.Tile)
            .border(
                BorderStroke(
                    width = if (isSelected) 1.5.dp else 1.dp,
                    color = if (isSelected) Dash.Teal else Dash.TileBorder,
                ),
                shape,
            )
            .clickable(onClick = onClick)
            .testTag("language_option_${language.tag}")
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .background(
                    if (isSelected) Dash.Teal.copy(alpha = 0.18f) else Dash.Track,
                    RoundedCornerShape(12.dp),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = language.badge,
                color = if (isSelected) Dash.Teal else Dash.Muted,
                fontSize = 13.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.8.sp,
            )
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = language.nativeName,
                style = MaterialTheme.typography.titleMedium,
                color = Dash.Text,
                fontWeight = FontWeight.Bold,
            )
            if (localizedSubtitle != language.nativeName) {
                Text(
                    text = localizedSubtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = Dash.Muted,
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Box(
            modifier = Modifier
                .size(24.dp)
                .background(
                    color = if (isSelected) Dash.Teal else Color.Transparent,
                    shape = CircleShape,
                )
                .border(
                    width = 1.5.dp,
                    color = if (isSelected) Dash.Teal else Dash.TileBorder,
                    shape = CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (isSelected) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = Color(0xFF032724),
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}
