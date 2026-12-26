package com.jay.fitnessanctuary.presentation.dashboard

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jay.fitnessanctuary.R
import com.jay.fitnessanctuary.domain.model.*
import com.jay.fitnessanctuary.presentation.dashboard.components.*
import com.jay.fitnessanctuary.presentation.theme.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.WeekFields
import java.util.*
import kotlin.time.Duration.Companion.milliseconds

enum class DashboardTab(val title: String, val icon: androidx.compose.ui.graphics.vector.ImageVector) {
    TODAY("Today", Icons.Default.Today),
    ANALYTICS("Analytics", Icons.Default.Analytics),
    WORKOUTS("Workouts", Icons.Default.FitnessCenter)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(viewModel: DashboardViewModel) {
    val state: DashboardState by viewModel.viewState.collectAsStateWithLifecycle()
    val haptic = LocalHapticFeedback.current

    var selectedTab by remember { mutableStateOf(DashboardTab.TODAY) }
    var showProfileDialog by remember { mutableStateOf(false) }
    var showHeartRateReferenceDialog by remember { mutableStateOf(false) }
    var restingReferenceText by remember { mutableStateOf("") }
    var maximumReferenceText by remember { mutableStateOf("") }
    val isDarkMode by viewModel.isDarkMode.collectAsStateWithLifecycle()
    val isSyncing by viewModel.isSyncing.collectAsStateWithLifecycle()
    var selectedWorkout by remember { mutableStateOf<WorkoutSession?>(null) }
    var selectedExplanationMetric by remember { mutableStateOf<MetricType?>(null) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val currentTime by produceState(initialValue = System.currentTimeMillis()) {
        while (true) {
            kotlinx.coroutines.delay(30_000.milliseconds)
            value = System.currentTimeMillis()
        }
    }

    FitnessIntelligenceTheme(darkTheme = isDarkMode) {
        if (selectedExplanationMetric != null) {
            MetricExplanationScreen(
                data = buildMetricExplanationData(
                    type = selectedExplanationMetric!!,
                    trends = (state as? DashboardState.Success)?.trends,
                    latestSession = (state as? DashboardState.Success)?.sessions?.lastOrNull()
                ),
                isDark = isDarkMode,
                onBack = { selectedExplanationMetric = null }
            )
        } else {
            Box(modifier = Modifier.fillMaxSize()) {
                WellnessBackground(isDark = isDarkMode)

                Scaffold(
                    topBar = {
                        KorTopBar(
                            onSync = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                viewModel.triggerLocalSyncPipeline()
                            },
                            onProfile = { showProfileDialog = true },
                            onThemeToggle = { viewModel.toggleDarkMode() },
                            isDarkMode = isDarkMode,
                            isSyncing = isSyncing
                        )
                    },
                    bottomBar = {
                        NavigationBar(
                            containerColor = if (isDarkMode) Color(0xD0181F1A) else Color(0xF0FFFFFF),
                            contentColor = MaterialTheme.colorScheme.onSurface
                        ) {
                            DashboardTab.entries.forEach { tab ->
                                NavigationBarItem(
                                    selected = selectedTab == tab,
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        selectedTab = tab
                                    },
                                    icon = { Icon(tab.icon, contentDescription = tab.title) },
                                    label = { Text(tab.title, fontWeight = FontWeight.Bold) }
                                )
                            }
                        }
                    },
                    containerColor = Color.Transparent
                ) { paddingValues ->
                    if (showProfileDialog) {
                        UserProfileDialog(
                            currentProfile = viewModel.getUserProfile(),
                            onDismiss = { showProfileDialog = false },
                            onSave = {
                                viewModel.saveUserProfile(it)
                                showProfileDialog = false
                            }
                        )
                    }
                    if (showHeartRateReferenceDialog) {
                        AlertDialog(onDismissRequest = { showHeartRateReferenceDialog = false },
                            title = { Text("Verified heart rate references") },
                            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Enter directly measured resting and maximum heart rate. Available for adult profiles with sex specified.")
                                OutlinedTextField(restingReferenceText, { restingReferenceText = it }, label = { Text("Resting HR (bpm)") }, singleLine = true)
                                OutlinedTextField(maximumReferenceText, { maximumReferenceText = it }, label = { Text("Measured max HR (bpm)") }, singleLine = true)
                            } },
                            confirmButton = { TextButton(onClick = {
                                val rest = restingReferenceText.toDoubleOrNull(); val max = maximumReferenceText.toDoubleOrNull()
                                if (rest != null && max != null && max > rest) viewModel.saveVerifiedHeartRateReference(rest, max)
                                showHeartRateReferenceDialog = false
                            }) { Text("Save") } },
                            dismissButton = { TextButton(onClick = { showHeartRateReferenceDialog = false }) { Text("Cancel") } })
                    }

                    if (selectedWorkout != null) {
                        WorkoutDetailSheet(
                            session = selectedWorkout!!,
                            sheetState = sheetState,
                            isDark = isDarkMode,
                            onDismiss = { selectedWorkout = null },
                            onSaveRpe = { value -> viewModel.saveSessionRpe(selectedWorkout!!.sessionId, value) }
                        )
                    }

                    var showSensorInfoDialog by remember { mutableStateOf(false) }

                    if (showSensorInfoDialog) {
                        SensorDataSourcesDialog(
                            sessions = (state as? DashboardState.Success)?.sessions ?: emptyList(),
                            onDismiss = { showSensorInfoDialog = false }
                        )
                    }

                    PullToRefreshBox(
                        isRefreshing = isSyncing,
                        onRefresh = {
                            viewModel.triggerLocalSyncPipeline()
                        },
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(paddingValues)
                    ) {
                        when (val current = state) {
                            is DashboardState.Loading -> {
                                Box(Modifier.fillMaxSize()) {
                                    CircularProgressIndicator(Modifier.align(Alignment.Center))
                                }
                            }
                            is DashboardState.Error -> {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Text(
                                        current.reason,
                                        color = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.padding(16.dp)
                                    )
                                }
                            }
                            is DashboardState.Success -> {
                                if (current.sessions.isEmpty()) {
                                    EmptyState(
                                        onSync = { viewModel.triggerLocalSyncPipeline() },
                                        modifier = Modifier.align(Alignment.Center)
                                    )
                                } else {
                                    val trends = current.trends
                                    val uniqueSessions = remember(current.sessions) { current.sessions.distinctBy { it.sessionId } }
                                    val latestSession = remember(current.sessions) { current.sessions.lastOrNull() }
                                    val weekGroups = remember(uniqueSessions) { groupWorkoutsByWeek(uniqueSessions) }
                                    var selectedWeekIndex by remember(weekGroups) { mutableIntStateOf(0) }

                                    val todayFocus = remember(trends) {
                                        when (trends?.intelligence?.currentState) {
                                            TrainingState.PRODUCTIVE -> "BALANCE"
                                            TrainingState.OVERREACHING -> "RECOVERY"
                                            TrainingState.FATIGUED -> "REST"
                                            TrainingState.FRESH -> "PEAK"
                                            TrainingState.RECOVERING -> "RECHARGE"
                                            else -> "BALANCE"
                                        }
                                    }

                                    Crossfade(targetState = selectedTab, label = "tab_crossfade") { tab ->
                                        when (tab) {
                                            DashboardTab.TODAY -> {
                                                LazyColumn(
                                                    contentPadding = PaddingValues(16.dp),
                                                    verticalArrangement = Arrangement.spacedBy(16.dp),
                                                    modifier = Modifier.fillMaxSize()
                                                ) {
                                                    item(contentType = "DailyOverview") {
                                                        DailyOverviewCard(
                                                            focus = todayFocus,
                                                            sleepHours = latestSession?.sleepHours?.toDouble(),
                                                            isDark = isDarkMode,
                                                            onClick = { selectedExplanationMetric = MetricType.DAILY_FOCUS }
                                                        )
                                                    }
                                                    item(contentType = "TodayFlow") {
                                                        TodayFlowSection(
                                                            insights = trends?.insights ?: emptyList(),
                                                            isDark = isDarkMode,
                                                            onClick = { selectedExplanationMetric = MetricType.COACHING_INSIGHT }
                                                        )
                                                    }
                                                    item(contentType = "Spacer") { Spacer(Modifier.height(16.dp)) }
                                                }
                                            }

                                            DashboardTab.ANALYTICS -> {
                                                LazyColumn(
                                                    contentPadding = PaddingValues(16.dp),
                                                    verticalArrangement = Arrangement.spacedBy(16.dp),
                                                    modifier = Modifier.fillMaxSize()
                                                ) {
                                                    if (trends != null) {
                                                        item(contentType = "HeartRateReference") {
                                                            OutlinedButton(onClick = { showHeartRateReferenceDialog = true }) { Text("Set measured HR references") }
                                                        }
                                                        item(contentType = "PhysiologicalStatus") {
                                                            PhysiologicalStatusHeader(
                                                                trends = trends,
                                                                currentTime = currentTime,
                                                                isDark = isDarkMode,
                                                                onMetricClick = { metric -> selectedExplanationMetric = metric }
                                                            )
                                                        }
                                                        item(contentType = "SummaryHeader") {
                                                            SummaryHeader(
                                                                sessions = current.sessions,
                                                                calculatedVo2Max = trends.vo2Max,
                                                                isDark = isDarkMode,
                                                                onClick = { selectedExplanationMetric = MetricType.SUMMARY_STATS }
                                                            )
                                                        }
                                                        item(contentType = "AutonomicHealth") {
                                                            AutonomicHealthSection(
                                                                latestSession = latestSession,
                                                                profile = trends.physiologyProfile,
                                                                isDark = isDarkMode,
                                                                onMetricClick = { metric -> selectedExplanationMetric = metric }
                                                            )
                                                        }
                                                        item(contentType = "LongitudinalTrends") {
                                                            LongitudinalTrendsSection(
                                                                trends = trends,
                                                                isDark = isDarkMode,
                                                                onMetricClick = { metric -> selectedExplanationMetric = metric }
                                                            )
                                                        }
                                                        item(contentType = "WorkloadChannels") {
                                                            WorkloadChannelsCard(trends.workloadChannels, isDarkMode)
                                                        }
                                                    } else {
                                                        item {
                                                            Text("No physiological trend data available yet.", modifier = Modifier.padding(16.dp))
                                                        }
                                                    }
                                                    item(contentType = "Spacer") { Spacer(Modifier.height(16.dp)) }
                                                }
                                            }

                                            DashboardTab.WORKOUTS -> {
                                                LazyColumn(
                                                    contentPadding = PaddingValues(16.dp),
                                                    verticalArrangement = Arrangement.spacedBy(16.dp),
                                                    modifier = Modifier.fillMaxSize()
                                                ) {
                                                    if (weekGroups.isNotEmpty()) {
                                                        item(contentType = "WeekSelector") {
                                                            WeekSelectorHeader(
                                                                weekGroups = weekGroups,
                                                                selectedIndex = selectedWeekIndex,
                                                                onWeekSelected = { index -> selectedWeekIndex = index },
                                                                onInfoClick = { showSensorInfoDialog = true },
                                                                isDark = isDarkMode
                                                            )
                                                        }

                                                        val activeWeekSessions = weekGroups.getOrNull(selectedWeekIndex.coerceIn(0, weekGroups.lastIndex))?.sessions ?: emptyList()

                                                        items(
                                                            items = activeWeekSessions,
                                                            key = { it.sessionId },
                                                            contentType = { "WorkoutCard" }
                                                        ) { session ->
                                                            EnhancedWorkoutCard(
                                                                session = session,
                                                                onClick = { selectedWorkout = session },
                                                                isDark = isDarkMode
                                                            )
                                                        }
                                                    } else {
                                                        item {
                                                            Text("No workouts recorded yet.", modifier = Modifier.padding(16.dp))
                                                        }
                                                    }
                                                    item(contentType = "Spacer") { Spacer(Modifier.height(16.dp)) }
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
        }
    }
}

@Composable
private fun WorkloadChannelsCard(channels: Map<String, ChannelLoadSummary>, isDark: Boolean) {
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Workload channels", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            if (channels.isEmpty()) Text("No persisted channel states are available.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            channels.toSortedMap().forEach { (name, item) ->
                val value = item.atl7?.let { String.format(Locale.US, "%.1f", it) } ?: "Unavailable"
                Column {
                    Text(name.replace('_', ' '), fontWeight = FontWeight.SemiBold)
                    Text("Daily load: ${item.dailyLoad?.let { String.format(Locale.US, "%.1f %s", it, item.unit) } ?: "Unavailable"} · ATL: $value ${item.unit}")
                    Text("CTL 28: ${item.ctl28?.let { String.format(Locale.US, "%.1f", it) } ?: "Unavailable"} · CTL 42: ${item.ctl42?.let { String.format(Locale.US, "%.1f", it) } ?: "Unavailable"} · ACWR: ${item.acwr?.let { String.format(Locale.US, "%.2f", it) } ?: "Unavailable"}", style = MaterialTheme.typography.bodySmall)
                    Text("${item.status.lowercase().replace('_', ' ')}${if (item.initializing) " · initializing" else ""}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

// ----------------------------------------------------------------------
// HELPER COMPOSABLES
// ----------------------------------------------------------------------

@Composable
fun WellnessBackground(isDark: Boolean = false) {
    Box(modifier = Modifier.fillMaxSize()) {
        androidx.compose.foundation.Image(
            painter = painterResource(id = R.drawable.tree_blur),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    color = if (isDark) Color(0xDD121813) else Color.White.copy(alpha = 0.2f)
                )
        )
    }
}

@Composable
fun TodayFlowSection(
    insights: List<TrainingInsight>,
    isDark: Boolean,
    onClick: (() -> Unit)? = null
) {
    val cardModifier = if (onClick != null) Modifier.clickable { onClick() } else Modifier

    GlassyCard(isDark = isDark, modifier = cardModifier) {
        Column(modifier = Modifier.padding(20.dp)) {
            Text(
                "TODAY'S FLOW",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Black,
                letterSpacing = 1.sp,
                color = if (isDark) Color(0xFF9E9E9E) else Color(0xFF5B6E5C)
            )
            Spacer(Modifier.height(16.dp))
            val flowItems = if (insights.isNotEmpty()) {
                insights.take(2).map { insight ->
                    val duration = insight.message
                        .split(" ")
                        .lastOrNull { it.contains("min") || it.contains("hr") }
                        ?: "10 min"
                    FlowItemData(insight.title, duration)
                }
            } else {
                listOf(
                    FlowItemData("Sunrise Meditation", "10 min"),
                    FlowItemData("Gentle Yoga Flow", "20 min")
                )
            }
            flowItems.forEach { item ->
                FlowItem(title = item.title, duration = item.duration, isDark = isDark)
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

private data class FlowItemData(val title: String, val duration: String)

@Composable
fun FlowItem(title: String, duration: String, isDark: Boolean) {
    val textColor = MaterialTheme.colorScheme.onSurface
    val subTextColor = if (isDark) Color(0xFF7A8A74) else Color(0xFF8A9A88)
    val outerColor = if (isDark) Color(0xFF2E332D) else Color(0xFFEAF4E6)
    val iconColor = if (isDark) Color(0xFF7A8A74) else Color(0xFF7DAF6A)

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = textColor
            )
            Text(
                duration,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = subTextColor
            )
        }
        Surface(
            shape = CircleShape,
            color = outerColor,
            modifier = Modifier.size(40.dp),
            onClick = { }
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    Icons.Default.PlayArrow,
                    contentDescription = "Play",
                    tint = iconColor,
                    modifier = Modifier.size(24.dp)
                )
            }
        }
    }
}

@Composable
fun SummaryHeader(
    sessions: List<WorkoutSession>,
    calculatedVo2Max: Float?,
    isDark: Boolean,
    onClick: (() -> Unit)? = null
) {
    val totalVolumeKm = remember(sessions) {
        sessions.sumOf { (it.distanceMeters ?: 0f).toDouble() } / 1000.0
    }
    val cardModifier = if (onClick != null) Modifier.clickable { onClick() } else Modifier

    GlassyCard(isDark = isDark, modifier = cardModifier) {
        Column(modifier = Modifier.padding(20.dp)) {
            Text(
                "SUMMARY STATS",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Black,
                letterSpacing = 1.sp,
                color = if (isDark) Color(0xFF9E9E9E) else Color(0xFF5B6E5C)
            )
            Spacer(Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                SummaryStatItem("VO2 MAX", calculatedVo2Max?.let { String.format(Locale.US, "%.1f", it) } ?: "--", isDark)
                SummaryStatItem("SESSIONS", "${sessions.size}", isDark)
                SummaryStatItem("TOTAL DISTANCE", String.format(Locale.US, "%.1f km", totalVolumeKm), isDark)
            }
        }
    }
}

@Composable
fun SummaryStatItem(label: String, value: String, isDark: Boolean) {
    Column {
        Text(
            label,
            color = if (isDark) Color(0xFF9E9E9E) else MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.ExtraBold
        )
        Text(
            value,
            color = MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkoutDetailSheet(
    session: WorkoutSession,
    sheetState: SheetState,
    isDark: Boolean,
    onDismiss: () -> Unit,
    onSaveRpe: (Float) -> Unit = {}
) {
    var showRpeDialog by remember { mutableStateOf(false) }
    var rpeInput by remember { mutableStateOf(session.sessionRpeCr10?.toString().orEmpty()) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color.Transparent,
        dragHandle = null,
        tonalElevation = 0.dp,
        shape = RectangleShape
    ) {
        if (showRpeDialog) AlertDialog(onDismissRequest = { showRpeDialog = false },
            title = { Text("Session effort (CR10)") },
            text = { OutlinedTextField(rpeInput, { rpeInput = it }, label = { Text("0 to 10") }, singleLine = true) },
            confirmButton = { TextButton(onClick = { rpeInput.toFloatOrNull()?.takeIf { it in 0f..10f }?.let(onSaveRpe); showRpeDialog = false }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { showRpeDialog = false }) { Text("Cancel") } })
        GlassyCard(
            isDark = isDark,
            shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 40.dp)
            ) {
                OutlinedButton(onClick = { showRpeDialog = true }) { Text("Record session RPE (CR10)") }
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    BottomSheetDefaults.DragHandle()
                }

                Text(
                    "${session.workoutType.name.lowercase().replaceFirstChar { it.uppercase() }} Scientific Review",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Black,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(12.dp))

                Surface(
                    color = if (isDark) Color.White.copy(alpha = 0.05f) else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.5f))
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.AutoAwesome, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(12.dp))
                        Text(
                            "Analysis from available workout observations",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))

                if (session.heartRateSamples.isNotEmpty()) {
                    Text(
                        "Heart Rate Intensity Trend",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(12.dp))
                    SparklineChart(
                        data = session.heartRateSamples.map { it.bpm.toFloat() },
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.fillMaxWidth().height(160.dp)
                    )
                    Spacer(Modifier.height(24.dp))
                }

                Text(
                    "Metric evidence",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(12.dp))
                Surface(
                    color = if (isDark) Color.White.copy(alpha = 0.05f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f),
                    shape = RoundedCornerShape(24.dp),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.5f))
                ) {
                    Column(Modifier.padding(20.dp)) {
                        val vo2 = session.estimatedVo2Max?.takeIf { it.isFinite() && it > 0f }
                        val banister = session.banisterTrimp?.takeIf { it.isFinite() && it > 0f }
                        val efficiency = session.efficiencyFactor?.takeIf { it.isFinite() && it > 0f }
                        ModelCompareRow("VO₂ max field estimate", vo2?.let { String.format(Locale.US, "%.1f ml/kg/min", it) } ?: "Unavailable: no eligible validated protocol", isDark = isDark)
                        ModelCompareRow("Banister TRIMP", banister?.let { String.format(Locale.US, "%.1f AU", it) } ?: "Unavailable: required HR parameters missing", isDark = isDark)
                        ModelCompareRow("Efficiency factor", efficiency?.let { String.format(Locale.US, "%.3f", it) } ?: "Unavailable: insufficient matched pace and HR data", isDark = isDark)
                    }
                }

                Spacer(modifier = Modifier.height(24.dp))
                Text(
                    "External Load Analytics",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(12.dp))
                Surface(
                    color = if (isDark) Color.White.copy(alpha = 0.05f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f),
                    shape = RoundedCornerShape(24.dp),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.5f))
                ) {
                    Column(Modifier.padding(20.dp)) {
                        val distKm = (session.distanceMeters ?: 0f) / 1000f
                        DetailRow("Total Distance", if (distKm > 0f) String.format(Locale.US, "%.2f km", distKm) else "--", isDark = isDark)
                        DetailRow("Mechanical load proxy", session.mechanicalLoad?.let { String.format(Locale.US, "%.1f", it) } ?: "Unavailable", isDark = isDark)
                        DetailRow("Movement volume proxy", session.locomotionStress?.let { String.format(Locale.US, "%.1f", it) } ?: "Unavailable", isDark = isDark)
                        DetailRow("Load density proxy", session.mechanicalDensity?.let { String.format(Locale.US, "%.1f", it) } ?: "Unavailable", isDark = isDark)
                        DetailRow("Average Power Output", if (session.averagePowerWatts != null) "${session.averagePowerWatts.toInt()} W" else "--", isDark = isDark)
                        DetailRow("Max Power Output", if (session.maxPowerWatts != null) "${session.maxPowerWatts.toInt()} W" else "--", isDark = isDark)
                    }
                }

                Spacer(modifier = Modifier.height(24.dp))
                Text(
                    "Complete Biological Metrics",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(12.dp))
                Surface(
                    color = if (isDark) Color.White.copy(alpha = 0.05f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f),
                    shape = RoundedCornerShape(24.dp),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.5f))
                ) {
                    Column(Modifier.padding(20.dp)) {
                        val rhrLabel = if (session.restingHeartRate != null && !session.isRestingHrEstimated) "Resting HR" else "Estimated Resting HR"
                        DetailRow("Average Heart Rate", "${session.averageHeartRate?.toInt() ?: "--"} bpm", isDark = isDark)
                        DetailRow("Peak Heart Rate", "${session.peakHeartRate ?: "--"} bpm", isDark = isDark)
                        DetailRow(rhrLabel, "${session.restingHeartRate ?: "--"} bpm", isDark = isDark)
                        DetailRow("HR Recovery (1m drop)", "${session.heartRateRecovery ?: "--"} bpm", isDark = isDark)
                        DetailRow("Aerobic decoupling", session.heartRateDriftPercent?.let { "${String.format(Locale.US, "%.1f%%", it)} (${session.heartRateDriftSeverity ?: "--"})" } ?: "Unavailable", isDark = isDark)
                        DetailRow("Total Calories Burned", "${session.caloriesKcal?.toInt() ?: "--"} kcal", isDark = isDark)
                        DetailRow("Elevation Gained", String.format(Locale.US, "%.1f m", session.elevationGainedMeters ?: 0f), isDark = isDark)
                        DetailRow("Recovery Duration", "${session.estimatedRecoveryHours ?: "--"} hours", isDark = isDark)
                        DetailRow("Readiness Score", session.readinessScore?.toInt()?.let { "$it/100" } ?: "Unavailable", isDark = isDark)
                    }
                }

                Spacer(modifier = Modifier.height(24.dp))
                Text(
                    "Substrate oxidation",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(12.dp))
                Surface(
                    color = if (isDark) Color.White.copy(alpha = 0.05f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f),
                    shape = RoundedCornerShape(24.dp),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.5f))
                ) {
                    Column(Modifier.padding(20.dp)) {
                        DetailRow("Carbohydrates Burned", "${session.estimatedCarbsGrams?.toInt() ?: "--"} g", isDark = isDark)
                        DetailRow("Fats Burned", "${session.estimatedFatGrams?.toInt() ?: "--"} g", isDark = isDark)
                        DetailRow("Fat Burn Efficiency", "${session.metabolicEfficiency?.toInt() ?: "--"} %", isDark = isDark)

                        Spacer(Modifier.height(12.dp))
                        Text(
                            "Substrate oxidation is not measured by this app. Values are shown only when a validated source is available.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                if (session.workoutType == WorkoutType.RUNNING || 
                    session.workoutType == WorkoutType.TREADMILL || 
                    session.workoutType == WorkoutType.WALKING || 
                    session.workoutType == WorkoutType.HIIT) {
                    Spacer(modifier = Modifier.height(24.dp))
                    Text(
                        "Mechanical GAIT Analysis",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Surface(
                        color = if (isDark) Color.White.copy(alpha = 0.05f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f),
                        shape = RoundedCornerShape(24.dp),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.5f))
                    ) {
                        Column(Modifier.padding(20.dp)) {
                            DetailRow("Total Step Count", "${session.totalSteps ?: "--"}", isDark = isDark)
                            DetailRow("Average Cadence", if ((session.averageCadence ?: 0f) > 0f) "${session.averageCadence?.toInt()} spm" else "--", isDark = isDark)
                            DetailRow("Average Stride Length", if ((session.averageStrideLengthMeters ?: 0f) > 0f) String.format(Locale.US, "%.2f m", session.averageStrideLengthMeters) else "--", isDark = isDark)
                            DetailRow("Average Pace", if ((session.averagePaceMinPerKm ?: 0f) > 0f) String.format(Locale.US, "%.2f min/km", session.averagePaceMinPerKm) else "--", isDark = isDark)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(24.dp))
                Text(
                    "Heart Rate Zone Breakdown",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(12.dp))
                Surface(
                    color = if (isDark) Color.White.copy(alpha = 0.05f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f),
                    shape = RoundedCornerShape(24.dp),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.5f))
                ) {
                    Column(Modifier.padding(20.dp)) {
                        ZoneDistributionBar(session.hrZoneDistribution)
                        Spacer(Modifier.height(16.dp))
                        LegendGrid(session.hrZoneDistribution, isDark = isDark)
                    }
                }
            }
        }
    }
}

@Composable
fun ModelCompareRow(label: String, value: String, isDark: Boolean = false) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = if (isDark) Color(0xFFF1EFE7).copy(alpha = 0.8f) else MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Black,
            color = MaterialTheme.colorScheme.primary
        )
    }
}

@Composable
fun DetailRow(label: String, value: String, isDark: Boolean = false) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = if (isDark) Color(0xFF9E9E9E) else MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
fun FuelingBar(fatPct: Float) {
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Fat", style = MaterialTheme.typography.labelSmall, color = ZenClay)
            Text("Carbs", style = MaterialTheme.typography.labelSmall, color = ZenMoss)
        }
        Spacer(Modifier.height(4.dp))
        Canvas(modifier = Modifier.fillMaxWidth().height(8.dp).clip(CircleShape)) {
            val width = size.width
            val fatWidth = width * (fatPct / 100f)
            drawRect(color = ZenClay, size = Size(fatWidth, size.height))
            drawRect(color = ZenMoss, topLeft = Offset(fatWidth, 0f), size = Size(width - fatWidth, size.height))
        }
    }
}

@Composable
fun LegendGrid(dist: HrZoneDistribution?, isDark: Boolean = false) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        LegendItem(Color(0xFF8FB7B5), "Z1 Recovery", dist?.zone1RecoverySec ?: 0, isDark)
        LegendItem(Color(0xFF9FB78E), "Z2 Aerobic Base", dist?.zone2AerobicSec ?: 0, isDark)
        LegendItem(Color(0xFFD9C17A), "Z3 Tempo / Threshold", dist?.zone3TempoSec ?: 0, isDark)
        LegendItem(Color(0xFFD9A07A), "Z4 Anaerobic Threshold", dist?.zone4ThresholdSec ?: 0, isDark)
        LegendItem(Color(0xFFD98C8C), "Z5 Neuromuscular Peak", dist?.zone5AnaerobicSec ?: 0, isDark)
    }
}

@Composable
fun LegendItem(color: Color, label: String, sec: Int, isDark: Boolean = false) {
    val min = sec / 60
    val remSec = sec % 60
    val timeStr = if (min > 0) "${min}m ${remSec}s" else "${remSec}s"

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(color)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                label,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
                color = if (isDark) Color(0xFFF1EFE7) else MaterialTheme.colorScheme.onSurface
            )
        }
        Text(
            timeStr,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Bold,
            color = if (isDark) Color(0xFF9E9E9E) else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
fun SensorDataSourcesDialog(sessions: List<WorkoutSession>, onDismiss: () -> Unit) {
    val sources = remember(sessions) {
        sessions.mapNotNull { it.sourcePackage }.distinct().ifEmpty { listOf("Health Connect System") }
    }
    val sensorQualities = remember(sessions) {
        sessions.groupBy { it.sensorQuality }
    }
    val avgConfidence = remember(sessions) {
        if (sessions.isNotEmpty()) sessions.map { it.confidenceScore }.average() * 100 else 100.0
    }
    val confidenceTier = remember(avgConfidence) {
        when {
            avgConfidence >= 80 -> "High Data Fidelity"
            avgConfidence >= 50 -> "Moderate Confidence"
            else -> "Calibrating Metrics"
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(10.dp))
                Text("Sensors, Sources & Confidence", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Column {
                    Text("CONNECTED DATA SOURCES", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(8.dp))
                    sources.forEach { pkg ->
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)
                        ) {
                            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Sensors, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(10.dp))
                                Text(pkg, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                            }
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.2f))

                Column {
                    Text("DATA CONFIDENCE OVERVIEW", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(8.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.3f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(confidenceTier, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onTertiaryContainer)
                                Text("Average Score across workouts", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.8f))
                            }
                            Text(
                                String.format(Locale.US, "%.0f%%", avgConfidence),
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Black,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.2f))

                Column {
                    Text("SENSOR QUALITY BREAKDOWN", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(8.dp))
                    sensorQualities.forEach { (quality, sessionList) ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(quality.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(
                                    "${sessionList.size} workouts",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
}

@Composable
fun EmptyState(onSync: () -> Unit = {}, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Default.FitnessCenter,
            contentDescription = null,
            modifier = Modifier.size(64.dp),
            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = "No Workouts Detected",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Connect Health Connect or sync to view physical exercise analytics.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
        Spacer(Modifier.height(20.dp))
        Button(
            onClick = onSync,
            shape = RoundedCornerShape(12.dp)
        ) {
            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Sync Data Now")
        }
    }
}

@Composable
fun UserProfileDialog(currentProfile: UserProfile, onDismiss: () -> Unit, onSave: (UserProfile) -> Unit) {
    var weightText by remember { mutableStateOf(currentProfile.weightKg?.toString() ?: "") }
    var heightText by remember { mutableStateOf(currentProfile.heightCm?.toString() ?: "") }
    var ageText by remember { mutableStateOf(currentProfile.age?.toString() ?: "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text("User Physiological Profile", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = weightText,
                    onValueChange = { weightText = it },
                    label = { Text("Weight (kg)") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = heightText,
                    onValueChange = { heightText = it },
                    label = { Text("Height (cm)") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = ageText,
                    onValueChange = { ageText = it },
                    label = { Text("Age (years)") },
                    singleLine = true
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val updated = currentProfile.copy(
                        weightKg = weightText.toFloatOrNull(),
                        heightCm = heightText.toFloatOrNull(),
                        age = ageText.toIntOrNull()
                    )
                    onSave(updated)
                }
            ) {
                Text("Save Profile")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

data class WeekWorkoutGroup(
    val weekOfYear: Int,
    val year: Int,
    val monthName: String,
    val dateRangeLabel: String,
    val displayLabel: String,
    val sessions: List<WorkoutSession>
)

fun groupWorkoutsByWeek(sessions: List<WorkoutSession>): List<WeekWorkoutGroup> {
    val activeSessions = sessions.filter { it.durationSeconds > 0 || (it.trimpScore ?: 0f) > 0f }
    if (activeSessions.isEmpty()) return emptyList()
    val zoneId = ZoneId.systemDefault()
    val weekFields = WeekFields.of(Locale.getDefault())

    val grouped = activeSessions
        .distinctBy { it.sessionId }
        .groupBy { session ->
            val dt = Instant.ofEpochMilli(session.startTimeMillis).atZone(zoneId)
            val year = dt.get(weekFields.weekBasedYear())
            val weekNum = dt.get(weekFields.weekOfWeekBasedYear())
            Pair(year, weekNum)
        }

    return grouped.map { (pair, weekSessions) ->
        val sortedWeekSessions = weekSessions.sortedByDescending { it.startTimeMillis }
        val earliest = Instant.ofEpochMilli(sortedWeekSessions.last().startTimeMillis).atZone(zoneId)
        val latest = Instant.ofEpochMilli(sortedWeekSessions.first().startTimeMillis).atZone(zoneId)
        
        val monthFormatter = DateTimeFormatter.ofPattern("MMM", Locale.US)
        val rangeFormatter = DateTimeFormatter.ofPattern("MMM d", Locale.US)
        
        val monthStr = latest.format(monthFormatter)
        val yearStr = latest.year
        val weekNum = pair.second
        
        val rangeStr = "${earliest.format(rangeFormatter)} - ${latest.format(rangeFormatter)}"
        val label = "Week $weekNum • $monthStr $yearStr"
        
        WeekWorkoutGroup(
            weekOfYear = weekNum,
            year = pair.first,
            monthName = monthStr,
            dateRangeLabel = rangeStr,
            displayLabel = label,
            sessions = sortedWeekSessions
        )
    }.sortedWith(compareByDescending<WeekWorkoutGroup> { it.year }.thenByDescending { it.weekOfYear })
}

@Composable
fun WeekSelectorHeader(
    weekGroups: List<WeekWorkoutGroup>,
    selectedIndex: Int,
    onWeekSelected: (Int) -> Unit,
    onInfoClick: () -> Unit,
    isDark: Boolean
) {
    val safeIndex = selectedIndex.coerceIn(0, weekGroups.lastIndex.coerceAtLeast(0))
    val activeGroup = weekGroups.getOrNull(safeIndex)

    GlassyCard(isDark = isDark) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "WORKOUT HISTORY BY WEEK",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 1.sp,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(6.dp))
                        IconButton(
                            onClick = onInfoClick,
                            modifier = Modifier.size(22.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Info,
                                contentDescription = "Sensor Quality & Data Source Info",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        activeGroup?.displayLabel ?: "Select Week",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f))
                ) {
                    Text(
                        "${activeGroup?.sessions?.size ?: 0} Workouts",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                itemsIndexed(
                    items = weekGroups,
                    key = { _, group -> "${group.year}_${group.weekOfYear}" }
                ) { index, group ->
                    val isSelected = (index == safeIndex)
                    
                    Surface(
                        onClick = { onWeekSelected(index) },
                        shape = RoundedCornerShape(16.dp),
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.05f)
                        },
                        border = BorderStroke(
                            width = 1.dp,
                            color = if (isSelected) MaterialTheme.colorScheme.primary else (if (isDark) Color.White.copy(alpha = 0.15f) else Color.Black.copy(alpha = 0.1f))
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalAlignment = Alignment.Start
                        ) {
                            Text(
                                "Week ${group.weekOfYear}",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Black,
                                color = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                "${group.monthName} ${group.year} • ${group.sessions.size}",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isSelected) Color.White.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}
