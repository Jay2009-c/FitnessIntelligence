package com.jay.fitnessanalyzer.presentation.dashboard.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Adjust
import androidx.compose.material.icons.filled.ReportProblem
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jay.fitnessanalyzer.domain.model.AnomalySignal
import com.jay.fitnessanalyzer.domain.model.DataConfidence
import com.jay.fitnessanalyzer.domain.model.TrainingState
import com.jay.fitnessanalyzer.domain.model.TrainingTrends
import com.jay.fitnessanalyzer.presentation.theme.*
import java.util.Locale
import kotlin.time.DurationUnit
import kotlin.time.Duration.Companion.milliseconds

@Composable
fun PhysiologicalStatusHeader(
    trends: TrainingTrends,
    currentTime: Long,
    isDark: Boolean,
    onMetricClick: ((MetricType) -> Unit)? = null
) {
    val stateColor = stateColor(trends.intelligence.currentState)
    val animatedColor by animateColorAsState(targetValue = stateColor, animationSpec = tween(1000), label = "state_color")

    GlassyCard(isDark = isDark) {
        Column(
            modifier = Modifier
                .background(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            animatedColor.copy(alpha = 0.15f),
                            animatedColor.copy(alpha = 0f)
                        )
                    ),
                    shape = RoundedCornerShape(28.dp)
                )
                .padding(20.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp)
                        .clickable { onMetricClick?.invoke(MetricType.READINESS_SCORE) }
                ) {
                    Text(
                        "CURRENT STATE",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Text(
                        trends.intelligence.currentState.name.lowercase().replaceFirstChar { it.uppercase() },
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Black,
                        color = animatedColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        trends.intelligence.stateDescription,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                Box(modifier = Modifier.clickable { onMetricClick?.invoke(MetricType.READINESS_SCORE) }) {
                    Text("No validated readiness estimate", style = MaterialTheme.typography.labelMedium)
                }
            }

            trends.intelligence.recoveryEndTimeMillis?.let { endTime ->
                val remainingHours = (endTime - currentTime).milliseconds.toDouble(DurationUnit.HOURS)
                if (remainingHours > 0.1) {
                    Spacer(Modifier.height(16.dp))
                    RecoveryTimeline(remainingHours.toFloat(), onClick = { onMetricClick?.invoke(MetricType.PREDICTED_RECOVERY) })
                }
            }

            trends.intelligence.dailyLoadTarget?.let { target ->
                Spacer(Modifier.height(16.dp))
                DailyTargetCard(target, onClick = { onMetricClick?.invoke(MetricType.RECOMMENDED_TRIMP) })
            }

            Spacer(Modifier.height(16.dp))

            Surface(
                color = if (isDark) Color.White.copy(alpha = 0.05f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, if (isDark) Color.White.copy(alpha = 0.1f) else Color.White.copy(alpha = 0.5f)),
                modifier = Modifier.clickable { onMetricClick?.invoke(MetricType.READINESS_SCORE) }
            ) {
                Text(
                    text = trends.intelligence.readinessExplanation,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(16.dp),
                    lineHeight = 16.sp
                )
            }

            if (trends.intelligence.anomalies.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                trends.intelligence.anomalies.forEach { anomaly ->
                    AnomalyItem(anomaly)
                    Spacer(Modifier.height(8.dp))
                }
            }

            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ConfidenceBadge(
                    confidence = trends.confidence,
                    modifier = Modifier.weight(1f).clickable { onMetricClick?.invoke(MetricType.READINESS_SCORE) }
                )
            }
        }
    }
}

@Composable
fun DailyTargetCard(target: Float, onClick: (() -> Unit)? = null) {
    val cardModifier = if (onClick != null) Modifier.clickable { onClick() } else Modifier

    Surface(
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
        modifier = cardModifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Default.Adjust,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.width(16.dp))
            Column {
                Text(
                    "RECOMMENDED DAILY LOAD",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.9f)
                )
                Text(
                    "${target.toInt()} TRIMP Units",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Black,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
        }
    }
}

@Composable
fun RecoveryTimeline(hours: Float, onClick: (() -> Unit)? = null) {
    val cardModifier = if (onClick != null) Modifier.clickable { onClick() } else Modifier

    Surface(
        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.2f),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.25f)),
        modifier = cardModifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .background(MaterialTheme.colorScheme.tertiary.copy(alpha = 0.15f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Timer, null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(16.dp))
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "PREDICTED RECOVERY",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                    Spacer(Modifier.width(6.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.15f),
                        shape = RoundedCornerShape(4.dp)
                    ) {
                        Text(
                            "ML",
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 8.sp,
                            fontWeight = FontWeight.Black,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }
                }
                Text(
                    "${hours.toInt()} Hours to Baseline",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Black,
                    color = MaterialTheme.colorScheme.onTertiaryContainer
                )

                val progress = (hours / 72f).coerceIn(0f, 1f)
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { 1f - progress },
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
                    color = MaterialTheme.colorScheme.tertiary,
                    trackColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.2f)
                )
            }
        }
    }
}

@Composable
fun ConfidenceBadge(confidence: DataConfidence, modifier: Modifier = Modifier) {
    val (label, color) = when (confidence) {
        DataConfidence.HIGH -> "Longer history" to ZenSoftSuccess
        DataConfidence.MEDIUM -> "Developing history" to ZenSoftWarn
        DataConfidence.LOW -> "Short history" to ZenStone
    }

    Surface(
        color = color.copy(alpha = 0.15f),
        shape = CircleShape,
        border = BorderStroke(1.dp, color.copy(alpha = 0.25f)),
        modifier = modifier
    ) {
        Row(
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Shield,
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(14.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = color,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun AnomalyItem(anomaly: AnomalySignal) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.25f),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.2f))
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(12.dp)
        ) {
            Icon(Icons.Default.ReportProblem, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(12.dp))
            Text(
                text = "${anomaly.metric}: ${anomaly.message}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

fun stateColor(state: TrainingState): Color {
    return when (state) {
        TrainingState.PRODUCTIVE -> ZenSoftSuccess
        TrainingState.OVERREACHING -> ZenSoftWarn
        TrainingState.FATIGUED -> ZenSoftError
        TrainingState.DETRAINING -> ZenStone
        TrainingState.RECOVERING -> ZenSage
        TrainingState.FRESH -> Color(0xFF9FD2B2)
        TrainingState.MAINTAINING -> ZenMoss
    }
}
