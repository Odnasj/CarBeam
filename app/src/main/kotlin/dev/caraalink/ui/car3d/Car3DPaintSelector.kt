package dev.caraalink.ui.car3d

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.caraalink.ui.theme.OutfitFontFamily

/**
 * Geely-inspired horizontal circular paint swatch selector with double active ring
 * and the localized active finish name centered underneath.
 */
@Composable
fun GeelyColorSelectorBar(
    selected: CarPaintColor,
    labelColor: Color,
    ringAccentColor: Color,
    onSelect: (CarPaintColor) -> Unit,
    modifier: Modifier = Modifier,
    tagPrefix: String = "home_paint",
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (paint in CarPaintColor.entries) {
                val isSelected = paint == selected
                val colorName = stringResource(paint.labelRes)
                val ringColor by animateColorAsState(
                    targetValue = if (isSelected) {
                        if (paint == CarPaintColor.BLACK || paint == CarPaintColor.DARK_BLUE) {
                            ringAccentColor
                        } else {
                            Color(paint.argb)
                        }
                    } else {
                        Color.Transparent
                    },
                    label = "swatchRing",
                )
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .size(44.dp)
                        .clip(CircleShape)
                        .clickable(
                            role = Role.RadioButton,
                            onClick = { onSelect(paint) },
                        )
                        .semantics { contentDescription = colorName }
                        .testTag("${tagPrefix}_${paint.key}"),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(if (isSelected) 34.dp else 30.dp)
                            .clip(CircleShape)
                            .border(
                                width = if (isSelected) 2.dp else 0.dp,
                                color = ringColor,
                                shape = CircleShape,
                            )
                            .padding(if (isSelected) 3.dp else 1.dp)
                            .clip(CircleShape)
                            .background(Color(paint.argb))
                            .border(
                                width = 1.dp,
                                color = if (paint.isLightSwatch) {
                                    Color(0xFF0F172A).copy(alpha = 0.25f)
                                } else {
                                    Color.White.copy(alpha = 0.34f)
                                },
                                shape = CircleShape,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = if (paint.isLightSwatch) Color(0xFF0F172A) else Color.White,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = stringResource(selected.labelRes),
            fontFamily = OutfitFontFamily,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = labelColor,
            modifier = Modifier.testTag("${tagPrefix}_active_name"),
        )
    }
}
