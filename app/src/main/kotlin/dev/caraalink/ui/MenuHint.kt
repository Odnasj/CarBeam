package dev.caraalink.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.caraalink.ui.theme.CarBeamThemeTokens

/** Picture of what to tap in Android Auto: the ⋮ button, then [highlight] in its menu. */
@Composable
fun MenuHint(highlight: String, modifier: Modifier = Modifier) {
    val colors = CarBeamThemeTokens.colors
    Row(
        modifier = modifier
            .bentoCard(cornerRadius = 18.dp, elevation = 1.dp)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier.size(34.dp).background(colors.canvas, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.MoreVert, contentDescription = null, tint = colors.textSecondary)
        }
        Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null, tint = colors.textSecondary, modifier = Modifier.size(18.dp))
        Text(
            highlight,
            modifier = Modifier
                .background(colors.accentSoft, RoundedCornerShape(11.dp))
                .border(1.dp, colors.accent.copy(alpha = 0.3f), RoundedCornerShape(11.dp))
                .padding(horizontal = 12.dp, vertical = 8.dp),
            color = colors.accent,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
        )
    }
}
