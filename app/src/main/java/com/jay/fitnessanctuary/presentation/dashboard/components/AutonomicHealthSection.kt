package com.jay.fitnessanctuary.presentation.dashboard.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.Thermostat
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.jay.fitnessanctuary.domain.model.PhysiologyProfile
import com.jay.fitnessanctuary.domain.model.WorkoutSession
import com.jay.fitnessanctuary.presentation.theme.FitnessIntelligenceTheme
import com.jay.fitnessanctuary.presentation.theme.ZenClay
import java.util.Locale

private const val HRV_PROGRESS_UPPER_BOUND = 1.5f
private const val DEFAULT_PROGRESS_UNKNOWN = 0.5f

@Composable
fun AutonomicHealthSection(
    latestSession: WorkoutSession?,
    profile: PhysiologyProfile,
    isDark: Boolean,
    onMetricClick: ((MetricType) -> Unit)? = null
) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(
            "AUTONOMIC HEALTH",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Black,
            color = MaterialTheme.colorScheme.primary
        )

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            AutonomicCard(
                modifier = Modifier.weight(1f),
                label = "HRV (RMSSD)",
                value = if (latestSession?.hrvRmssd != null) "${latestSession.hrvRmssd.toInt()} ms" else "--",
                subValue = if (latestSession?.isHrvEstimated == true) "Physiological Proxy" else if (profile.hrvBaseline.value != null) "Baseline: ${profile.hrvBaseline.toInt()} ms" else "Calibrating",
                color = MaterialTheme.colorScheme.tertiary,
                icon = Icons.Default.Favorite,
                progress = latestSession?.hrvRmssd?.let { currentHrv ->
                    profile.hrvBaseline.value?.takeIf { it > 0 }?.let { baseline ->
                        (currentHrv / (baseline * HRV_PROGRESS_UPPER_BOUND)).coerceIn(0f, 1f)
                    }
                } ?: DEFAULT_PROGRESS_UNKNOWN,
                isDark = isDark,
                onClick = { onMetricClick?.invoke(MetricType.HRV_RMSSD) }
            )

            AutonomicCard(
                modifier = Modifier.weight(1f),
                label = "SLEEP",
                value = if (latestSession?.sleepHours != null) String.format(Locale.US, "%.1f hrs", latestSession.sleepHours) else "--",
                subValue = if (latestSession?.deepSleepPct != null) "Deep: ${(latestSession.deepSleepPct * 100).toInt()}%" else "Learning",
                color = ZenClay,
                icon = Icons.Default.NightsStay,
                progress = if (latestSession?.sleepHours != null) (latestSession.sleepHours / 10f).coerceIn(0f, 1f) else 0.7f,
                isDark = isDark,
                onClick = { onMetricClick?.invoke(MetricType.SLEEP_ANALYSIS) }
            )
        }

        if (latestSession?.ambientTempCelsius != null) {
            Spacer(Modifier.height(4.dp))
            EnvironmentalStressCard(
                temp = latestSession.ambientTempCelsius,
                heatIndex = latestSession.heatIndex ?: 0f,
                isDark = isDark,
                onClick = { onMetricClick?.invoke(MetricType.ENVIRONMENTAL_STRESS) }
            )
        }
    }
}

@Composable
fun AutonomicCard(
    modifier: Modifier,
    label: String,
    value: String,
    subValue: String,
    color: Color,
    icon: ImageVector,
    progress: Float,
    isDark: Boolean,
    onClick: (() -> Unit)? = null
) {
    val cardModifier = if (onClick != null) modifier.clickable { onClick() } else modifier

    GlassyCard(isDark = isDark, modifier = cardModifier, shape = RoundedCornerShape(28.dp)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            color.copy(alpha = if (isDark) 0.22f else 0.15f),
                            color.copy(alpha = 0f)
                        )
                    ),
                    shape = RoundedCornerShape(28.dp)
                )
                .padding(20.dp)
        ) {
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(label, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Black, color = color)
                    Icon(icon, null, modifier = Modifier.size(16.dp), tint = color.copy(alpha = 0.8f))
                }

                Spacer(Modifier.height(8.dp))
                Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.onSurface)
                Text(subValue, style = MaterialTheme.typography.labelSmall, color = if (isDark) Color(0xFF9E9E9E) else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f))

                Spacer(Modifier.height(16.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(CircleShape)
                        .background(color.copy(alpha = 0.2f))
                ) {
                    val animatedProgress by animateFloatAsState(targetValue = progress, animationSpec = tween(1500), label = "autonomic_progress")
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(animatedProgress)
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .background(
                                brush = Brush.horizontalGradient(
                                    colors = listOf(color.copy(alpha = 0.5f), color)
                                )
                            )
                    )
                }
            }
        }
    }
}

@Composable
fun EnvironmentalStressCard(
    temp: Float,
    heatIndex: Float,
    isDark: Boolean,
    onClick: (() -> Unit)? = null
) {
    val cardModifier = if (onClick != null) Modifier.clickable { onClick() } else Modifier

    GlassyCard(isDark = isDark, modifier = cardModifier, shape = RoundedCornerShape(22.dp)) {
        Row(
            modifier = Modifier.padding(20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.Thermostat, null, tint = ZenClay)
            Spacer(Modifier.width(16.dp))
            Column {
                Text("ENVIRONMENTAL STRESS", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = if (isDark) Color(0xFF9E9E9E) else MaterialTheme.colorScheme.onSurfaceVariant)
                Text("${temp.toInt()}°C Ambient / Heat Index: ${heatIndex.toInt()}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}

@Preview(name = "Autonomic Health Section Light")
@Composable
private fun AutonomicHealthSectionLightPreview() {
    FitnessIntelligenceTheme(darkTheme = false) {
        AutonomicHealthSection(
            latestSession = null,
            profile = PhysiologyProfile(),
            isDark = false
        )
    }
}
