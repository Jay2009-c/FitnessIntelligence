package com.jay.fitnessanalyzer.presentation.dashboard.components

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
import com.jay.fitnessanalyzer.domain.model.TrainingTrends
import com.jay.fitnessanalyzer.domain.model.WorkoutSession
import com.jay.fitnessanalyzer.presentation.dashboard.WellnessBackground
import com.jay.fitnessanalyzer.presentation.theme.FitnessIntelligenceTheme
import com.jay.fitnessanalyzer.presentation.theme.ZenSoftError
import com.jay.fitnessanalyzer.presentation.theme.ZenSoftSuccess
import com.jay.fitnessanalyzer.presentation.theme.ZenSoftWarn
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
    val acwr = trends?.loadMetrics?.acwr ?: 1.0f
    val tsb = trends?.fitnessMetrics?.tsb ?: 0.0f
    val readiness = trends?.readinessScore ?: 65
    val acuteLoad = trends?.loadMetrics?.acuteLoad ?: 0f
    val chronicLoad = trends?.loadMetrics?.chronicLoad ?: 0f
    val mlRisk = trends?.intelligence?.mlRiskScore ?: 0f
    val hrv = latestSession?.hrvRmssd ?: 60f
    val vo2 = trends?.vo2Max ?: 45f

    return when (type) {
        MetricType.ACWR_RATIO -> MetricExplanationData(
            type = type,
            title = "Acute:Chronic Workload Ratio (ACWR)",
            subtitle = "Fatigue vs. Fitness Balance Index",
            category = "Training Load Dynamics",
            currentValue = String.format(Locale.US, "%.2f", acwr),
            statusText = when {
                acwr > 1.5f -> "High Risk Zone"
                acwr > 1.3f -> "Overreaching Risk"
                acwr >= 0.8f -> "Optimal Sweet Spot"
                else -> "Under-training Zone"
            },
            statusColor = when {
                acwr > 1.5f -> ZenSoftError
                acwr > 1.3f -> ZenSoftWarn
                else -> ZenSoftSuccess
            },
            overview = "ACWR evaluates short-term training load fatigue relative to your long-term fitness baseline. Maintaining an optimal ratio prevents overuse injuries while maximizing athletic progression.",
            scientificFormula = "ACWR = ATL_7day / CTL_42day using Exponentially Weighted Moving Average (EWMA) to weight recent workouts higher.",
            targetRanges = listOf(
                "0.80 - 1.30" to "Optimal Sweet Spot — High fitness gains with minimal injury risk",
                "1.30 - 1.50" to "Overreaching Risk — Moderate fatigue accumulation",
                "> 1.50" to "High Injury Risk — Exponentially increased risk of musculoskeletal breakdown",
                "< 0.80" to "Under-training Zone — Risk of detraining and loss of aerobic capacity"
            ),
            recommendations = listOf(
                "Keep weekly training volume increases below 10% to prevent sudden ACWR spikes.",
                "If ACWR exceeds 1.3, substitute high-impact intervals with active recovery sessions.",
                "Ensure sufficient sleep and nutrition on days following heavy acute load."
            )
        )

        MetricType.FITNESS_BALANCE_TSB -> MetricExplanationData(
            type = type,
            title = "Training Stress Balance (TSB Form)",
            subtitle = "Net Athletic Freshness Indicator",
            category = "Physiological Form",
            currentValue = String.format(Locale.US, "%.1f", tsb),
            statusText = if (tsb >= 0) "Fresh & Primed" else "Accumulated Fatigue",
            statusColor = if (tsb >= 0) ZenSoftSuccess else ZenSoftError,
            overview = "TSB represents your freshness or Form. It measures how fresh your neuromuscular system is by subtracting acute 7-day fatigue from chronic 42-day baseline fitness.",
            scientificFormula = "TSB(t) = CTL(t-1) - ATL(t-1)\nPositive TSB indicates freshness; negative TSB indicates training fatigue.",
            targetRanges = listOf(
                "+15 to +25" to "Race Taper Peak — Maximum freshness for competition",
                "-10 to +10" to "Productive Training Zone — Sustainable adaptation",
                "-30 to -10" to "High Fatigue Zone — Requires structured recovery",
                "< -30" to "Overtraining Warning — High systemic exhaustion"
            ),
            recommendations = listOf(
                "Schedule a taper week when TSB drops below -20 for more than 5 consecutive days.",
                "Target a TSB of +15 to +20 on race or competition day for peak power output."
            )
        )

        MetricType.HRV_RMSSD -> MetricExplanationData(
            type = type,
            title = "Heart Rate Variability (RMSSD)",
            subtitle = "Autonomic Nervous System Recovery",
            category = "Autonomic Health",
            currentValue = "${hrv.toInt()} ms",
            statusText = if (latestSession?.isHrvEstimated == true) "Physiological Proxy" else "Measured HRV Baseline",
            statusColor = ZenSoftSuccess,
            overview = "RMSSD measures the root mean square of successive difference between normal heartbeats. High HRV signifies strong parasympathetic nervous system (rest-and-digest) activation.",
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
            currentValue = "$readiness%",
            statusText = when {
                readiness >= 80 -> "Peak Readiness"
                readiness >= 50 -> "Moderate State"
                else -> "Restricted State"
            },
            statusColor = when {
                readiness >= 80 -> ZenSoftSuccess
                readiness >= 50 -> ZenSoftWarn
                else -> ZenSoftError
            },
            overview = "Readiness Score synthesizes autonomic HRV recovery, sleep quality, training load balance (TSB), and ML-predicted fatigue risk into a single 0-100% capacity rating.",
            scientificFormula = "Readiness = w1*HRV_zscore + w2*Sleep_score + w3*TSB_score - w4*ML_risk_score",
            targetRanges = listOf(
                "80 - 100%" to "Peak Performance — Green light for high-intensity intervals",
                "50 - 79%" to "Productive Zone — Moderate training load recommended",
                "< 50%" to "Restricted Recovery — Rest or gentle active mobility recommended"
            ),
            recommendations = listOf(
                "When Readiness is < 50%, limit workout duration and avoid maximal effort intervals.",
                "Ensure 8+ hours of quality sleep to accelerate score recovery."
            )
        )

        MetricType.ACUTE_LOAD -> MetricExplanationData(
            type = type,
            title = "Acute Training Load (ATL)",
            subtitle = "Short-Term 7-Day Fatigue",
            category = "Load Dynamics",
            currentValue = "${acuteLoad.toInt()} TRIMP",
            statusText = "7-Day Short-Term Load",
            statusColor = ZenSoftWarn,
            overview = "ATL measures the cumulative physical fatigue accrued over the trailing 7 days of training sessions.",
            scientificFormula = "ATL(t) = ATL(t-1) + (TRIMP(t) - ATL(t-1)) * (1 - exp(-1/7))",
            targetRanges = listOf(
                "0 - 50" to "Low Short-Term Fatigue",
                "50 - 120" to "Moderate Short-Term Fatigue",
                "> 120" to "High Short-Term Fatigue"
            ),
            recommendations = listOf(
                "Balance high acute load days with low TRIMP recovery workouts."
            )
        )

        MetricType.CHRONIC_LOAD -> MetricExplanationData(
            type = type,
            title = "Chronic Training Load (CTL)",
            subtitle = "Long-Term 42-Day Aerobic Fitness Base",
            category = "Load Dynamics",
            currentValue = "${chronicLoad.toInt()} TRIMP",
            statusText = "42-Day Base Load",
            statusColor = ZenSoftSuccess,
            overview = "CTL quantifies long-term aerobic fitness capacity built through 6 weeks of continuous training history.",
            scientificFormula = "CTL(t) = CTL(t-1) + (TRIMP(t) - CTL(t-1)) * (1 - exp(-1/42))",
            targetRanges = listOf(
                "0 - 30" to "Developing Aerobic Base",
                "30 - 80" to "Solid Aerobic Engine",
                "> 80" to "Elite Aerobic Capacity"
            ),
            recommendations = listOf(
                "Consistently build CTL by 3-5 TRIMP units per week for safe long-term fitness growth."
            )
        )

        MetricType.ML_PREDICTIVE_RISK -> MetricExplanationData(
            type = type,
            title = "Neural Sequence ML Predictive Risk",
            subtitle = "AI Overreaching & Injury Risk",
            category = "Predictive Intelligence",
            currentValue = String.format(Locale.US, "%.3f", mlRisk),
            statusText = if (mlRisk > 0.6f) "High Overreaching Risk" else "Predictive ML Active",
            statusColor = if (mlRisk > 0.6f) ZenSoftError else ZenSoftSuccess,
            overview = "An on-device TensorFlow Lite neural network analyzes non-linear patterns in your HRV drift, sleep architecture, and TRIMP spikes to forecast injury probability.",
            scientificFormula = "Multi-Layer Perceptron / LSTM sequence inference over 14-day derived feature vector.",
            targetRanges = listOf(
                "0.00 - 0.40" to "Low Predicted Risk — Safe training trajectory",
                "0.40 - 0.70" to "Moderate Risk — Monitor recovery markers",
                "> 0.70" to "High Overreaching Risk — Immediate workload reduction recommended"
            ),
            recommendations = listOf(
                "If ML Risk > 0.60, reduce workout intensity for 48 hours."
            )
        )

        MetricType.SUMMARY_STATS -> MetricExplanationData(
            type = type,
            title = "Cumulative Summary Statistics",
            subtitle = "Aerobic Capacity & Training Volume",
            category = "Overview",
            currentValue = String.format(Locale.US, "VO2: %.1f | Vol: %.1f km", vo2, (latestSession?.distanceMeters ?: 0f)/1000f),
            statusText = "Aggregated Metrics",
            statusColor = ZenSoftSuccess,
            overview = "Summary of total recorded sessions, maximum oxygen consumption (VO2Max), and total distance accumulated.",
            scientificFormula = "VO2Max estimated via Uth HR Ratio, FRIEND Efficiency, and ACSM metabolic equations.",
            targetRanges = listOf(
                "> 50.0" to "Excellent Aerobic Fitness (Top 10%)",
                "40.0 - 50.0" to "Good Aerobic Fitness",
                "< 40.0" to "Developing Aerobic Capacity"
            ),
            recommendations = listOf(
                "Perform Zone 2 aerobic workouts twice a week to systematically increase VO2Max."
            )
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
