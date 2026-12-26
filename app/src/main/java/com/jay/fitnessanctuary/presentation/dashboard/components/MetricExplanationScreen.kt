package com.jay.fitnessanctuary.presentation.dashboard.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Functions
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jay.fitnessanctuary.domain.model.TrainingTrends
import com.jay.fitnessanctuary.domain.model.WorkoutSession
import com.jay.fitnessanctuary.presentation.dashboard.WellnessBackground
import com.jay.fitnessanctuary.presentation.theme.FitnessIntelligenceTheme
import com.jay.fitnessanctuary.presentation.theme.ZenSoftError
import com.jay.fitnessanctuary.presentation.theme.ZenSoftSuccess
import com.jay.fitnessanctuary.presentation.theme.ZenSoftWarn
import java.util.Locale

enum class MetricType {
    DAILY_FOCUS,
    HOLISTIC_SCORE,
    READINESS_SCORE,
    RECOMMENDED_TRIMP,
    PREDICTED_RECOVERY,
    SUMMARY_STATS,
    HRV_RMSSD,
    SLEEP_ANALYSIS,
    ENVIRONMENTAL_STRESS,
    ACWR_RATIO,
    FITNESS_BALANCE_TSB,
    ACUTE_LOAD,
    CHRONIC_LOAD,
    ML_PREDICTIVE_RISK,
    COACHING_INSIGHT
}

data class MetricExplanationData(
    val type: MetricType,
    val title: String,
    val subtitle: String,
    val category: String,
    val currentValue: String,
    val statusText: String,
    val statusColor: Color,
    val overview: String,
    val scientificFormula: String,
    val targetRanges: List<Pair<String, String>>,
    val recommendations: List<String>
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MetricExplanationScreen(
    data: MetricExplanationData,
    isDark: Boolean,
    onBack: () -> Unit
) {
    FitnessIntelligenceTheme(darkTheme = isDark) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
        ) {
            WellnessBackground(isDark = isDark)

            Scaffold(
                topBar = {
                    TopAppBar(
                        title = {
                            Text(
                                text = data.category.uppercase(),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Black,
                                letterSpacing = 1.sp,
                                color = MaterialTheme.colorScheme.primary
                            )
                        },
                        navigationIcon = {
                            IconButton(onClick = onBack) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Back",
                                    tint = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = Color.Transparent,
                            titleContentColor = MaterialTheme.colorScheme.onSurface
                        )
                    )
                },
                containerColor = Color.Transparent
            ) { paddingValues ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(paddingValues)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp)
                        .padding(bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp)
                ) {
                    // Header Glassy Card
                    GlassyCard(isDark = isDark) {
                        Column(modifier = Modifier.padding(24.dp)) {
                            Text(
                                text = data.title,
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Black,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = data.subtitle,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (isDark) Color(0xFF9E9E9E) else MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            Spacer(Modifier.height(20.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(
                                        "LIVE CURRENT METRIC",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = data.currentValue,
                                        style = MaterialTheme.typography.displayMedium,
                                        fontWeight = FontWeight.Black,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }

                                Surface(
                                    color = data.statusColor.copy(alpha = 0.15f),
                                    shape = CircleShape,
                                    border = BorderStroke(1.dp, data.statusColor.copy(alpha = 0.3f))
                                ) {
                                    Text(
                                        text = data.statusText.uppercase(),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Black,
                                        color = data.statusColor,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Section 1: Overview & Meaning
                    ExplanationSectionCard(
                        isDark = isDark,
                        icon = Icons.Default.Info,
                        title = "What This Metric Represents",
                        color = MaterialTheme.colorScheme.primary
                    ) {
                        Text(
                            text = data.overview,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            lineHeight = 24.sp
                        )
                    }

                    // Section 2: Scientific Formula & Methodology
                    ExplanationSectionCard(
                        isDark = isDark,
                        icon = Icons.Default.Functions,
                        title = "Scientific Methodology & Calculation",
                        color = MaterialTheme.colorScheme.tertiary
                    ) {
                        Surface(
                            color = if (isDark) Color.White.copy(alpha = 0.05f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.2f))
                        ) {
                            Text(
                                text = data.scientificFormula,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(16.dp),
                                lineHeight = 20.sp
                            )
                        }
                    }

                    // Section 3: Target Zones & Optimal Ranges
                    if (data.targetRanges.isNotEmpty()) {
                        ExplanationSectionCard(
                            isDark = isDark,
                            icon = Icons.Default.Speed,
                            title = "Target Zones & Physiological Ranges",
                            color = ZenSoftWarn
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                data.targetRanges.forEach { (range, desc) ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Surface(
                                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f),
                                            shape = RoundedCornerShape(8.dp),
                                            modifier = Modifier.width(110.dp)
                                        ) {
                                            Text(
                                                text = range,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Black,
                                                color = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                                            )
                                        }
                                        Spacer(Modifier.width(12.dp))
                                        Text(
                                            text = desc,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Section 4: Actionable Guidance
                    if (data.recommendations.isNotEmpty()) {
                        ExplanationSectionCard(
                            isDark = isDark,
                            icon = Icons.Default.Lightbulb,
                            title = "Personalized Actionable Recommendations",
                            color = ZenSoftSuccess
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                data.recommendations.forEach { rec ->
                                    Row(
                                        verticalAlignment = Alignment.Top,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.CheckCircle,
                                            contentDescription = null,
                                            tint = ZenSoftSuccess,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(Modifier.width(10.dp))
                                        Text(
                                            text = rec,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            lineHeight = 20.sp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ExplanationSectionCard(
    isDark: Boolean,
    icon: ImageVector,
    title: String,
    color: Color,
    content: @Composable ColumnScope.() -> Unit
) {
    GlassyCard(isDark = isDark, shape = RoundedCornerShape(22.dp)) {
        Column(modifier = Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = color
                )
            }
            Spacer(Modifier.height(14.dp))
            content()
        }
    }
}

fun buildMetricExplanationData(
    type: MetricType,
    trends: TrainingTrends?,
    latestSession: WorkoutSession?
): MetricExplanationData {
    val acwr = trends?.loadMetrics?.acwr
    val tsb = trends?.fitnessMetrics?.tsb
    val readiness = trends?.readinessScore
    val acuteLoad = trends?.loadMetrics?.acuteLoad
    val chronicLoad = trends?.loadMetrics?.chronicLoad
    val hrv = latestSession?.let { session -> session.hrvRmssd?.takeIf { it.isFinite() && it > 0f && !session.isHrvEstimated } }
    val vo2 = trends?.vo2Max?.takeIf { it > 0f }

    return when (type) {
        MetricType.ACWR_RATIO -> MetricExplanationData(
            type = type,
            title = "Acute:Chronic Workload Ratio (ACWR)",
            subtitle = "Descriptive ratio of modeled load views",
            category = "Training Load Dynamics",
            currentValue = acwr?.let { String.format(Locale.US, "%.2f", it) } ?: "--",
            statusText = if (acwr == null) "Insufficient load history" else "Descriptive only",
            statusColor = ZenSoftWarn,
            overview = "This is a ratio of two modeled summaries of recorded session load. It is not a direct measure of fatigue, fitness, safety, or injury probability.",
            scientificFormula = "ACWR = ATL_7day / CTL_28day in the current reference view.",
            targetRanges = emptyList(),
            recommendations = emptyList()
        )

        MetricType.FITNESS_BALANCE_TSB -> MetricExplanationData(
            type = type,
            title = "Training Stress Balance (TSB Form)",
            subtitle = "Difference between two modeled load states",
            category = "Physiological Form",
            currentValue = tsb?.let { String.format(Locale.US, "%.1f", it) } ?: "--",
            statusText = if (tsb == null) "Insufficient load history" else "Descriptive load balance",
            statusColor = ZenSoftWarn,
            overview = "TSB is a difference between exponentially weighted load summaries. It is not a measured freshness, fatigue, or performance state.",
            scientificFormula = "TSB = CTL_42day - ATL_7day.",
            targetRanges = emptyList(),
            recommendations = emptyList()
        )

        MetricType.HRV_RMSSD -> MetricExplanationData(
            type = type,
            title = "Heart Rate Variability (RMSSD)",
            subtitle = "Autonomic Nervous System Recovery",
            category = "Autonomic Health",
            currentValue = hrv?.let { "${it.toInt()} ms" } ?: "--",
            statusText = if (hrv == null) "No direct HRV observation" else "Source observation",
            statusColor = if (hrv == null) ZenSoftWarn else ZenSoftSuccess,
            overview = "RMSSD is recorded by the connected source. Device protocol and measurement context affect comparisons; missing or source-estimated values are not treated as direct observations.",
            scientificFormula = "RMSSD = sqrt( 1/N * sum( (RR_{i+1} - RR_i)^2 ) )\nReflects beat-to-beat parasympathetic vagal tone.",
            targetRanges = listOf(
                ">= Baseline" to "Optimal Recovery — Strong vagal autonomic tone",
                "0.8 - 1.0 Baseline" to "Moderate Autonomic Stress — Normal fluctuation",
                "< 0.8 Baseline" to "Suppressed Recovery — Sympathetic fight-or-flight dominance"
            ),
            recommendations = listOf(
                "Engage in 10-15 minutes of slow diaphragmatic breathing when HRV drops below baseline.",
                "Avoid alcohol and heavy late-night meals to preserve nighttime HRV recovery."
            )
        )

        MetricType.READINESS_SCORE -> MetricExplanationData(
            type = type,
            title = "Physiological Readiness Score",
            subtitle = "Composite Physical Recovery Index",
            category = "Daily Readiness",
            currentValue = readiness?.let { "$it%" } ?: "--",
            statusText = readiness?.let { value -> when {
                value >= 80 -> "Experimental high score"
                value >= 50 -> "Experimental middle score"
                else -> "Restricted State"
            } } ?: "Insufficient validated outcome data",
            statusColor = ZenSoftWarn,
            overview = "The app does not currently produce a readiness estimate because it has no independently validated target outcome.",
            scientificFormula = "No production formula is enabled.",
            targetRanges = emptyList(),
            recommendations = emptyList()
        )

        MetricType.ACUTE_LOAD -> MetricExplanationData(
            type = type,
            title = "Acute Training Load (ATL)",
            subtitle = "7-day exponentially weighted reference",
            category = "Load Dynamics",
            currentValue = acuteLoad?.let { "${it.toInt()} AU" } ?: "--",
            statusText = "7-day EWMA reference load",
            statusColor = ZenSoftWarn,
            overview = "ATL is a modeled exponentially weighted summary of recorded session load, not a direct fatigue measurement.",
            scientificFormula = "ATL(t) = ATL(t-1) + (TRIMP(t) - ATL(t-1)) * (1 - exp(-1/7))",
            targetRanges = emptyList(),
            recommendations = emptyList()
        )

        MetricType.CHRONIC_LOAD -> MetricExplanationData(
            type = type,
            title = "Chronic Training Load (CTL)",
            subtitle = "42-day exponentially weighted reference",
            category = "Load Dynamics",
            currentValue = chronicLoad?.let { "${it.toInt()} AU" } ?: "--",
            statusText = "42-day EWMA reference load",
            statusColor = ZenSoftSuccess,
            overview = "CTL is a modeled exponentially weighted summary of recorded session load, not a direct measurement of aerobic fitness.",
            scientificFormula = "CTL(t) = CTL(t-1) + (TRIMP(t) - CTL(t-1)) * (1 - exp(-1/42))",
            targetRanges = emptyList(),
            recommendations = emptyList()
        )

        MetricType.ML_PREDICTIVE_RISK -> MetricExplanationData(
            type = type,
            title = "Predictive risk estimate",
            subtitle = "Unavailable without validated outcome labels",
            category = "Predictive Intelligence",
            currentValue = "--",
            statusText = "Not validated",
            statusColor = ZenSoftWarn,
            overview = "No injury or overreaching probability is available. The former model output did not use an independently validated outcome target.",
            scientificFormula = "No production prediction is enabled.",
            targetRanges = emptyList(),
            recommendations = emptyList()
        )

        MetricType.SUMMARY_STATS -> MetricExplanationData(
            type = type,
            title = "Cumulative Summary Statistics",
            subtitle = "Recorded volume and available estimates",
            category = "Overview",
            currentValue = "VO2: ${vo2?.let { String.format(Locale.US, "%.1f", it) } ?: "--"} | Vol: ${latestSession?.distanceMeters?.let { String.format(Locale.US, "%.1f km", it / 1000f) } ?: "--"}",
            statusText = "Source-backed summary",
            statusColor = ZenSoftSuccess,
            overview = "Summary of recorded session volume. VO₂max is shown only when an eligible, validated estimate is available.",
            scientificFormula = "No field VO₂ estimator is currently eligible for production output.",
            targetRanges = emptyList(),
            recommendations = emptyList()
        )

        else -> MetricExplanationData(
            type = type,
            title = "Physiological Metric Analysis",
            subtitle = "Scientific Performance Breakdown",
            category = "Analytics",
            currentValue = "Active",
            statusText = "Monitored",
            statusColor = ZenSoftSuccess,
            overview = "Detailed biological analysis tracking exercise adaptation, autonomic nervous system response, and recovery metrics.",
            scientificFormula = "Derived via mathematical exercise physiology algorithms.",
            targetRanges = emptyList(),
            recommendations = listOf("Maintain consistent workout logging for highest analytical accuracy.")
        )
    }
}
