package com.jay.fitnessanctuary.presentation.dashboard.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsBike
import androidx.compose.material.icons.automirrored.filled.DirectionsRun
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.jay.fitnessanctuary.domain.model.HrZoneDistribution
import com.jay.fitnessanctuary.domain.model.WorkoutSession
import com.jay.fitnessanctuary.domain.model.WorkoutType
import com.jay.fitnessanctuary.presentation.theme.*
import java.text.SimpleDateFormat
import java.util.*

@Composable
fun EnhancedWorkoutCard(session: WorkoutSession, onClick: () -> Unit, isDark: Boolean) {
    val dayFormat = remember(session.startTimeMillis) {
        SimpleDateFormat("EEEE, MMM d", Locale.US).format(Date(session.startTimeMillis))
    }
    val workoutColor = remember(session.workoutType) { workoutColor(session.workoutType) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .nativeGlassmorphism(isDark)
            .clickable { onClick() }
    ) {
        Column(
            modifier = Modifier
                .background(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            workoutColor.copy(alpha = 0.15f),
                            workoutColor.copy(alpha = 0f)
                        ),
                        center = Offset(100f, 100f),
                        radius = 450f
                    ),
                    shape = RoundedCornerShape(28.dp)
                )
                .padding(20.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    modifier = Modifier.size(56.dp),
                    color = workoutColor.copy(alpha = 0.15f),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, workoutColor.copy(alpha = 0.3f))
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(workoutIcon(session.workoutType), null, tint = workoutColor, modifier = Modifier.size(30.dp))
                    }
                }
                Spacer(modifier = Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            session.workoutType.name.lowercase().replaceFirstChar { it.uppercase() },
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Black,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (session.confidenceScore > 0.2f) {
                            Spacer(Modifier.width(8.dp))
                            Icon(Icons.Default.AutoAwesome, "ML Augmented", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(14.dp))
                        }
                    }
                    Text(
                        dayFormat,
                        color = if (isDark) Color(0xFF9E9E9E) else MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.labelMedium
                    )
                }
                TrainingEffectBadge(session.trainingEffectLabel ?: "Session")
            }

            Spacer(modifier = Modifier.height(20.dp))

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                MainStatItem("VO2 MAX", session.estimatedVo2Max?.let { String.format(Locale.US, "%.1f", it) } ?: "--", MaterialTheme.colorScheme.primary)
                MainStatItem("LOAD", session.trimpScore?.let { String.format(Locale.US, "%.0f", it) } ?: "--", MaterialTheme.colorScheme.error)
                MainStatItem("RECOVERY", session.estimatedRecoveryHours?.let { "${it}h" } ?: "--", MaterialTheme.colorScheme.tertiary)
            }

            Spacer(modifier = Modifier.height(16.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                InformaticItem(Icons.Default.Speed, String.format(Locale.US, "%.1f km/h", if (session.durationSeconds > 0) (session.distanceMeters ?: 0f) / session.durationSeconds * 3.6 else 0.0), isDark)
                InformaticItem(Icons.Default.Timer, "${session.durationSeconds / 60} min", isDark)
                InformaticItem(Icons.Default.Favorite, "${session.averageHeartRate?.toInt() ?: "--"}", isDark)
                when (session.workoutType) {
                    WorkoutType.CYCLING -> {
                        val elevation = session.elevationGainedMeters?.toInt()
                        if (elevation != null && elevation > 0) {
                            InformaticItem(Icons.Default.Terrain, "$elevation m", isDark)
                        } else {
                            val power = session.averagePowerWatts?.toInt()
                            if (power != null && power > 0) {
                                InformaticItem(Icons.Default.Bolt, "$power W", isDark)
                            } else {
                                InformaticItem(Icons.AutoMirrored.Filled.DirectionsBike, "--", isDark)
                            }
                        }
                    }
                    WorkoutType.STRENGTH -> {
                        val cal = session.caloriesKcal?.toInt()
                        if (cal != null && cal > 0) {
                            InformaticItem(Icons.Default.LocalFireDepartment, "$cal kcal", isDark)
                        } else {
                            InformaticItem(Icons.Default.FitnessCenter, "${session.trimpScore?.toInt() ?: "--"} load", isDark)
                        }
                    }
                    WorkoutType.WALKING -> {
                        InformaticItem(Icons.AutoMirrored.Filled.DirectionsWalk, "${session.totalSteps ?: "--"}", isDark)
                    }
                    else -> {
                        InformaticItem(Icons.AutoMirrored.Filled.DirectionsRun, "${session.totalSteps ?: "--"}", isDark)
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            ZoneDistributionBar(session.hrZoneDistribution)
        }
    }
}

@Composable
fun TrainingEffectBadge(label: String) {
    Surface(
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f),
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f))
    ) {
        Text(
            text = label.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Black,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
fun MainStatItem(label: String, value: String, color: Color) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.ExtraBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Black,
            color = color
        )
    }
}

@Composable
fun InformaticItem(icon: ImageVector, text: String, isDark: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f))
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = if (isDark) Color(0xFF9E9E9E) else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun ZoneDistributionBar(dist: HrZoneDistribution?) {
    val totalTime = dist?.let {
        it.zone1RecoverySec + it.zone2AerobicSec + it.zone3TempoSec + it.zone4ThresholdSec + it.zone5AnaerobicSec
    } ?: 1
    val total = if (totalTime <= 0) 1 else totalTime

    val z1 = (dist?.zone1RecoverySec ?: 0) / total.toFloat()
    val z2 = (dist?.zone2AerobicSec ?: 0) / total.toFloat()
    val z3 = (dist?.zone3TempoSec ?: 0) / total.toFloat()
    val z4 = (dist?.zone4ThresholdSec ?: 0) / total.toFloat()
    val z5 = (dist?.zone5AnaerobicSec ?: 0) / total.toFloat()

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(CircleShape)
    ) {
        val width = size.width
        var currentX = 0f

        fun drawZone(p: Float, color: Color) {
            val w = width * p
            drawRect(color = color, topLeft = Offset(currentX, 0f), size = Size(w, size.height))
            currentX += w
        }

        drawZone(z1, Color(0xFF8FB7B5))
        drawZone(z2, Color(0xFF9FB78E))
        drawZone(z3, Color(0xFFD9C17A))
        drawZone(z4, Color(0xFFD9A07A))
        drawZone(z5, Color(0xFFD98C8C))
    }
}

fun workoutIcon(type: WorkoutType): ImageVector {
    return when (type) {
        WorkoutType.RUNNING -> Icons.AutoMirrored.Filled.DirectionsRun
        WorkoutType.CYCLING -> Icons.AutoMirrored.Filled.DirectionsBike
        WorkoutType.WALKING -> Icons.AutoMirrored.Filled.DirectionsWalk
        WorkoutType.STRENGTH -> Icons.Default.FitnessCenter
        WorkoutType.HIIT -> Icons.Default.Bolt
        WorkoutType.TREADMILL -> Icons.AutoMirrored.Filled.DirectionsRun
        WorkoutType.OTHER -> Icons.AutoMirrored.Filled.DirectionsRun
    }
}

fun workoutColor(type: WorkoutType): Color {
    return when (type) {
        WorkoutType.RUNNING -> ZenClay
        WorkoutType.CYCLING -> ZenMoss
        WorkoutType.WALKING -> ZenSage
        WorkoutType.STRENGTH -> Color(0xFFC48B9F)
        WorkoutType.HIIT -> Color(0xFFC49A8B)
        WorkoutType.TREADMILL -> ZenClay
        WorkoutType.OTHER -> ZenStone
    }
}

@Preview(name = "Enhanced Workout Card Light")
@Composable
private fun EnhancedWorkoutCardLightPreview() {
    FitnessIntelligenceTheme(darkTheme = false) {
        EnhancedWorkoutCard(
            session = WorkoutSession(
                sessionId = "preview_1",
                workoutType = WorkoutType.RUNNING,
                startTimeMillis = System.currentTimeMillis(),
                endTimeMillis = System.currentTimeMillis() + 1800000,
                durationSeconds = 1800,
                estimatedVo2Max = 48.5f,
                trimpScore = 65f,
                estimatedRecoveryHours = 12
            ),
            onClick = {},
            isDark = false
        )
    }
}
