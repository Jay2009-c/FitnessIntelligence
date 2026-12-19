package com.jay.fitnessanalyzer.presentation.dashboard.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.jay.fitnessanalyzer.presentation.theme.FitnessIntelligenceTheme

val DarkGlassPanel = Color(0xD0181F1A)
val DarkGlassBorder = Color(0x35FFFFFF)
val LightGlassPanel = Color(0x40FFFFFF)
val LightGlassBorder = Color(0x60FFFFFF)

fun Modifier.nativeGlassmorphism(isDark: Boolean, shape: Shape = RoundedCornerShape(28.dp)): Modifier = this.then(
    Modifier
        .graphicsLayer {
            this.shape = shape
            clip = true
            shadowElevation = 6.dp.toPx()
            val shadowTint = if (isDark) Color(0x80000000) else Color(0x206B6B6B)
            spotShadowColor = shadowTint
            ambientShadowColor = shadowTint
        }
        .background(
            color = if (isDark) DarkGlassPanel else LightGlassPanel,
            shape = shape
        )
        .border(
            width = 1.5.dp,
            color = if (isDark) DarkGlassBorder else LightGlassBorder,
            shape = shape
        )
        .clip(shape)
)

@Composable
fun GlassyCard(
    isDark: Boolean,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(28.dp),
    content: @Composable () -> Unit
) {
    Box(
        modifier = modifier
            .graphicsLayer {
                this.shape = shape
                clip = true
                shadowElevation = 6.dp.toPx()
                val shadowTint = if (isDark) Color(0x80000000) else Color(0x206B6B6B)
                spotShadowColor = shadowTint
                ambientShadowColor = shadowTint
            }
            .background(
                color = if (isDark) DarkGlassPanel else LightGlassPanel,
                shape = shape
            )
            .border(
                width = 1.5.dp,
                color = if (isDark) DarkGlassBorder else LightGlassBorder,
                shape = shape
            )
            .clip(shape)
    ) {
        content()
    }
}

@Preview(name = "Glassy Card Light")
@Composable
private fun GlassyCardLightPreview() {
    FitnessIntelligenceTheme(darkTheme = false) {
        GlassyCard(isDark = false, modifier = Modifier.padding(16.dp)) {
            Text("Glassy Card Preview Content", modifier = Modifier.padding(24.dp), style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Preview(name = "Glassy Card Dark")
@Composable
private fun GlassyCardDarkPreview() {
    FitnessIntelligenceTheme(darkTheme = true) {
        GlassyCard(isDark = true, modifier = Modifier.padding(16.dp)) {
            Text("Glassy Card Preview Content", modifier = Modifier.padding(24.dp), style = MaterialTheme.typography.titleMedium)
        }
    }
}
