package com.jay.fitnessanalyzer.presentation.dashboard.components

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.sp
import com.jay.fitnessanalyzer.presentation.theme.FitnessIntelligenceTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KorTopBar(
    onSync: () -> Unit,
    onProfile: () -> Unit,
    onThemeToggle: () -> Unit,
    isDarkMode: Boolean,
    isSyncing: Boolean = false
) {
    val iconTint = MaterialTheme.colorScheme.onSurface
    val infiniteTransition = rememberInfiniteTransition(label = "sync_rotation")
    val syncRotation by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(1000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "sync_angle"
    )

    TopAppBar(
        title = {
            Text(
                "Fitness Sanctuary",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Black,
                letterSpacing = 0.5.sp,
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        actions = {
            IconButton(onClick = onThemeToggle) {
                Crossfade(targetState = isDarkMode, label = "theme") { dark ->
                    Icon(
                        imageVector = if (dark) Icons.Default.LightMode else Icons.Default.DarkMode,
                        contentDescription = "Toggle Theme",
                        tint = iconTint
                    )
                }
            }
            IconButton(onClick = onProfile) {
                Icon(Icons.Default.Person, contentDescription = "Profile", tint = iconTint)
            }
            IconButton(onClick = onSync) {
                Icon(
                    Icons.Default.Refresh,
                    contentDescription = "Sync Data",
                    tint = iconTint,
                    modifier = if (isSyncing) Modifier.rotate(syncRotation) else Modifier
                )
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = androidx.compose.ui.graphics.Color.Transparent,
            titleContentColor = MaterialTheme.colorScheme.onSurface
        )
    )
}

@Preview(name = "Top Bar Light")
@Composable
private fun KorTopBarLightPreview() {
    FitnessIntelligenceTheme(darkTheme = false) {
        KorTopBar(onSync = {}, onProfile = {}, onThemeToggle = {}, isDarkMode = false)
    }
}

@Preview(name = "Top Bar Dark")
@Composable
private fun KorTopBarDarkPreview() {
    FitnessIntelligenceTheme(darkTheme = true) {
        KorTopBar(onSync = {}, onProfile = {}, onThemeToggle = {}, isDarkMode = true)
    }
}
