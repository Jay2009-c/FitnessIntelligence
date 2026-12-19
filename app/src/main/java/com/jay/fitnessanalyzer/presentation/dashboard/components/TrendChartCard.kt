package com.jay.fitnessanalyzer.presentation.dashboard.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jay.fitnessanalyzer.domain.model.DataConfidence
import com.jay.fitnessanalyzer.domain.model.InsightType
import com.jay.fitnessanalyzer.domain.model.TrainingInsight
import com.jay.fitnessanalyzer.domain.model.TrainingTrends
import com.jay.fitnessanalyzer.presentation.theme.*
import java.util.Locale

@Composable
fun LongitudinalTrendsSection(
    trends: TrainingTrends,
    isDark: Boolean,
    onMetricClick: ((MetricType) -> Unit)? = null
) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(
            "TRAINING INTELLIGENCE",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Black,
            color = MaterialTheme.colorScheme.primary
        )

        val efficiencySparkData = remember(trends.efficiencyTrend) {
            trends.efficiencyTrend.map { it.efficiencyFactor }.takeLast(14)
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Max),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            TrendCard(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                label = "ACWR RATIO",
                value = String.format(Locale.US, "%.2f", trends.loadMetrics.acwr),
                subValue = when {
                    trends.loadMetrics.acwr > 1.5f -> "High Risk Zone"
                    trends.loadMetrics.acwr > 1.3f -> "Overreaching Risk"
                    trends.loadMetrics.acwr >= 0.8f -> "Optimal Sweet Spot"
                    else -> "Under-training Zone"
                },
                color = when {
                    trends.loadMetrics.acwr > 1.5f -> MaterialTheme.colorScheme.error
                    trends.loadMetrics.acwr > 1.3f -> ZenSoftWarn
                    else -> ZenSoftSuccess
                },
                sparkData = emptyList(),
                isDark = isDark,
                onClick = { onMetricClick?.invoke(MetricType.ACWR_RATIO) }
            )

            TrendCard(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                label = "FITNESS BALANCE",
                value = String.format(Locale.US, "%.1f", trends.fitnessMetrics.tsb),
                subValue = "Form (TSB)",
                color = if (trends.fitnessMetrics.tsb >= 0) ZenSoftSuccess else MaterialTheme.colorScheme.error,
                sparkData = efficiencySparkData,
                isDark = isDark,
                onClick = { onMetricClick?.invoke(MetricType.FITNESS_BALANCE_TSB) }
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Max),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            SummarySmallCard(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                label = "ACUTE LOAD",
                value = "${trends.loadMetrics.acuteLoad.toInt()}",
                subValue = "7-Day Short-Term Load",
                isDark = isDark,
                onClick = { onMetricClick?.invoke(MetricType.ACUTE_LOAD) }
            )

            SummarySmallCard(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                label = "CHRONIC LOAD",
                value = "${trends.loadMetrics.chronicLoad.toInt()}",
                subValue = "42-Day Base Load",
                isDark = isDark,
                onClick = { onMetricClick?.invoke(MetricType.CHRONIC_LOAD) }
            )
        }

        if (trends.confidence != DataConfidence.LOW) {
            TrendCard(
                modifier = Modifier.fillMaxWidth(),
                label = "ML PREDICTIVE RISK",
                value = String.format(Locale.US, "%.3f", trends.intelligence.mlRiskScore),
                subValue = "Neural Sequence Probability",
                color = when {
                    trends.intelligence.mlRiskScore > 0.7f -> MaterialTheme.colorScheme.error
                    trends.intelligence.mlRiskScore > 0.4f -> ZenSoftWarn
                    else -> ZenSoftSuccess
                },
                sparkData = emptyList(),
                isDark = isDark,
                onClick = { onMetricClick?.invoke(MetricType.ML_PREDICTIVE_RISK) }
            )
        }

        val allInsights = remember(trends.insights, trends.intelligence.trendInsights) {
            (trends.insights + trends.intelligence.trendInsights).distinctBy { it.title }
        }

        if (allInsights.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(
                "COACHING INSIGHTS & INTERPRETATIONS",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Black,
                color = MaterialTheme.colorScheme.primary
            )
            allInsights.forEach { insight ->
                InsightCard(
                    insight = insight,
                    isDark = isDark,
                    onClick = { onMetricClick?.invoke(MetricType.COACHING_INSIGHT) }
                )
            }
        }
    }
}

@Composable
fun InsightCard(
    insight: TrainingInsight,
    isDark: Boolean,
    onClick: (() -> Unit)? = null
) {
    val (containerColor, contentColor, icon) = when (insight.type) {
        InsightType.WARNING -> Triple(
            ZenSoftError.copy(alpha = 0.15f),
            ZenSoftError,
            Icons.Default.Warning
        )
        InsightType.OPTIMIZATION -> Triple(
            MaterialTheme.colorScheme.primary.copy(alpha = 0.15f),
            MaterialTheme.colorScheme.primary,
            Icons.Default.AutoAwesome
        )
        InsightType.ACHIEVEMENT -> Triple(
            ZenSoftSuccess.copy(alpha = 0.15f),
            ZenSoftSuccess,
            Icons.Default.EmojiEvents
        )
        InsightType.INFO -> Triple(
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
            MaterialTheme.colorScheme.onSurfaceVariant,
            Icons.Default.Info
        )
    }

    val cardModifier = if (onClick != null) Modifier.fillMaxWidth().clickable { onClick() } else Modifier.fillMaxWidth()

    Surface(
        color = containerColor,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, contentColor.copy(alpha = 0.25f)),
        modifier = cardModifier
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(14.dp))
            Column {
                Text(
                    text = insight.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = contentColor
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = insight.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    lineHeight = 20.sp
                )
            }
        }
    }
}

@Composable
fun TrendCard(
    modifier: Modifier,
    label: String,
    value: String,
    subValue: String,
    color: Color,
    sparkData: List<Float> = emptyList(),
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
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        label,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Black,
                        color = color,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        value,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Black,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        subValue,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isDark) Color(0xFF9E9E9E) else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (sparkData.size >= 2) {
                    Spacer(Modifier.height(16.dp))
                    SparklineChart(
                        data = sparkData,
                        color = color,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(40.dp)
                    )
                } else {
                    Spacer(Modifier.height(40.dp))
                }
            }
        }
    }
}

@Composable
fun SummarySmallCard(
    modifier: Modifier,
    label: String,
    value: String,
    subValue: String? = null,
    isDark: Boolean,
    onClick: (() -> Unit)? = null
) {
    val cardModifier = if (onClick != null) modifier.clickable { onClick() } else modifier

    GlassyCard(isDark = isDark, modifier = cardModifier, shape = RoundedCornerShape(22.dp)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(18.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(4.dp))
            Text(
                value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Black,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (subValue != null) {
                Text(
                    subValue,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isDark) Color(0xFF9E9E9E) else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun SparklineChart(data: List<Float>, color: Color, modifier: Modifier = Modifier) {
    if (data.isEmpty()) return

    Canvas(modifier = modifier) {
        val width = size.width
        val height = size.height
        val minVal = data.minOrNull() ?: 0f
        val maxVal = data.maxOrNull() ?: 1f
        val range = (maxVal - minVal).coerceAtLeast(0.001f)

        val points = data.mapIndexed { index, valF ->
            val x = (index.toFloat() / (data.size - 1).coerceAtLeast(1)) * width
            val y = height - ((valF - minVal) / range) * height
            Offset(x, y)
        }

        val path = Path().apply {
            moveTo(points.first().x, points.first().y)
            for (i in 1 until points.size) {
                val p0 = points[i - 1]
                val p1 = points[i]
                val cx = (p0.x + p1.x) / 2f
                cubicTo(cx, p0.y, cx, p1.y, p1.x, p1.y)
            }
        }

        drawPath(
            path = path,
            color = color,
            style = Stroke(width = 3.dp.toPx())
        )

        val fillPath = Path().apply {
            addPath(path)
            lineTo(width, height)
            lineTo(0f, height)
            close()
        }

        drawPath(
            path = fillPath,
            brush = Brush.verticalGradient(
                colors = listOf(color.copy(alpha = 0.3f), Color.Transparent)
            )
        )
    }
}

@Preview(name = "Trend Chart Card Light")
@Composable
private fun TrendChartCardLightPreview() {
    FitnessIntelligenceTheme(darkTheme = false) {
        TrendCard(
            modifier = Modifier.padding(16.dp),
            label = "ACWR RATIO",
            value = "1.15",
            subValue = "Optimal Sweet Spot",
            color = Color(0xFFD47A53),
            sparkData = listOf(0.9f, 1.0f, 1.05f, 1.1f, 1.15f),
            isDark = false
        )
    }
}
