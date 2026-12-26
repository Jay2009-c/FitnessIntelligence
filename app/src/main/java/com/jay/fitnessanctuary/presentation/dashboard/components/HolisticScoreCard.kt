package com.jay.fitnessanctuary.presentation.dashboard.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jay.fitnessanctuary.presentation.theme.FitnessIntelligenceTheme

val HolisticGlowStart = Color(0xFFFF6B4A)
val HolisticGlowEnd = Color(0xFFFF9E70)

@Composable
fun HolisticScoreCard(
    holisticScore: Int,
    moveScore: Int,
    mindScore: Int,
    nourishScore: Int,
    isDark: Boolean,
    onClick: (() -> Unit)? = null
) {
    val cardModifier = if (onClick != null) Modifier.clickable { onClick() } else Modifier

    GlassyCard(isDark = isDark, modifier = cardModifier) {
        Column(
            modifier = Modifier.padding(vertical = 24.dp, horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                "HOLISTIC SCORE",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Black,
                letterSpacing = 1.sp,
                color = if (isDark) Color(0xFF9E9E9E) else Color(0xFF5B6E5C)
            )
            Spacer(Modifier.height(12.dp))
            Text(
                "$holisticScore%",
                style = MaterialTheme.typography.displayLarge,
                fontWeight = FontWeight.Black,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(24.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                RingScore(
                    value = moveScore,
                    label = "MOVE",
                    color = if (isDark) HolisticGlowStart else Color(0xFF7DAF6A),
                    isDark = isDark
                )
                RingScore(
                    value = mindScore,
                    label = "MIND",
                    color = if (isDark) HolisticGlowEnd else Color(0xFFE5A36F),
                    isDark = isDark
                )
                RingScore(
                    value = nourishScore,
                    label = "NOURISH",
                    color = Color(0xFF5B9A8B),
                    isDark = isDark
                )
            }
        }
    }
}

@Composable
fun RingScore(value: Int, label: String, color: Color, isDark: Boolean) {
    val animatedProgress by animateFloatAsState(
        targetValue = value / 100f,
        animationSpec = tween(1000),
        label = "ring_$label"
    )
    val textColor = MaterialTheme.colorScheme.onSurface
    val labelColor = if (isDark) Color(0xFF9E9E9E) else Color(0xFF5B6E5C)

    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(80.dp)) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawArc(
                    color = color.copy(alpha = 0.2f),
                    startAngle = -90f,
                    sweepAngle = 360f,
                    useCenter = false,
                    style = Stroke(width = 8.dp.toPx(), cap = StrokeCap.Round)
                )
                drawArc(
                    color = color,
                    startAngle = -90f,
                    sweepAngle = 360f * animatedProgress,
                    useCenter = false,
                    style = Stroke(width = 8.dp.toPx(), cap = StrokeCap.Round)
                )
            }
            Text(
                "$value",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Black,
                color = textColor
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = labelColor
        )
    }
}

@Preview(name = "Holistic Score Card Light")
@Composable
private fun HolisticScoreCardLightPreview() {
    FitnessIntelligenceTheme(darkTheme = false) {
        HolisticScoreCard(
            holisticScore = 84,
            moveScore = 90,
            mindScore = 78,
            nourishScore = 85,
            isDark = false
        )
    }
}

@Preview(name = "Holistic Score Card Dark")
@Composable
private fun HolisticScoreCardDarkPreview() {
    FitnessIntelligenceTheme(darkTheme = true) {
        HolisticScoreCard(
            holisticScore = 84,
            moveScore = 90,
            mindScore = 78,
            nourishScore = 85,
            isDark = true
        )
    }
}
