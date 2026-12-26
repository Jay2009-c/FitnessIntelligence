package com.jay.fitnessanctuary.presentation.dashboard.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jay.fitnessanctuary.presentation.theme.FitnessIntelligenceTheme
import java.util.Locale

@Composable
fun DailyOverviewCard(
    focus: String,
    sleepHours: Double?,
    isDark: Boolean,
    onClick: (() -> Unit)? = null
) {
    val cardModifier = if (onClick != null) Modifier.clickable { onClick() } else Modifier

    GlassyCard(isDark = isDark, modifier = cardModifier) {
        Column(modifier = Modifier.padding(20.dp)) {
            Text(
                "DAILY OVERVIEW",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Black,
                letterSpacing = 1.sp,
                color = if (isDark) Color(0xFFD6C5A5) else Color(0xFF5B6E5C)
            )
            Spacer(Modifier.height(12.dp))
            Text(
                "Today's Focus:",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = if (isDark) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f) else Color(0xFF3E4E3F)
            )
            Text(
                focus,
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Black,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(20.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                StatCircle(
                    value = sleepHours?.let { String.format(Locale.US, "%.1f", it) } ?: "--",
                    unit = "hrs",
                    label = "Sleep",
                    isDark = isDark
                )
            }
        }
    }
}

@Composable
fun StatCircle(value: String, unit: String, label: String, isDark: Boolean) {
    val outerColor = if (isDark) Color(0xFF2E332D) else Color(0xFFEAF4E6)
    val textColor = MaterialTheme.colorScheme.onSurface
    val subTextColor = if (isDark) Color(0xFF9E9E9E) else Color(0xFF6E826B)

    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(
            shape = CircleShape,
            color = outerColor,
            modifier = Modifier.size(70.dp)
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.fillMaxSize()
            ) {
                Text(
                    value,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Black,
                    color = textColor
                )
                Text(
                    unit,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    color = subTextColor
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = if (isDark) Color(0xFF9E9E9E) else Color(0xFF5B6E5C)
        )
    }
}

@Preview(name = "Daily Overview Card Light")
@Composable
private fun DailyOverviewCardLightPreview() {
    FitnessIntelligenceTheme(darkTheme = false) {
        DailyOverviewCard(focus = "BALANCE", sleepHours = 7.5, isDark = false)
    }
}

@Preview(name = "Daily Overview Card Dark")
@Composable
private fun DailyOverviewCardDarkPreview() {
    FitnessIntelligenceTheme(darkTheme = true) {
        DailyOverviewCard(focus = "PEAK", sleepHours = 8.1, isDark = true)
    }
}
