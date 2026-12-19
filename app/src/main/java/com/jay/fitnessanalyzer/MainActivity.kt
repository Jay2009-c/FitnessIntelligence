package com.jay.fitnessanalyzer

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import com.jay.fitnessanalyzer.data.local.FitnessDatabase
import com.jay.fitnessanalyzer.data.local.UserPreferences
import com.jay.fitnessanalyzer.data.repository.WorkoutRepositoryImpl
import com.jay.fitnessanalyzer.domain.usecase.*
import com.jay.fitnessanalyzer.presentation.dashboard.DashboardScreen
import com.jay.fitnessanalyzer.presentation.dashboard.DashboardViewModel
import com.jay.fitnessanalyzer.presentation.dashboard.DashboardViewModelFactory
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val neededPermissions = setOf(
        HealthPermission.getReadPermission(ExerciseSessionRecord::class),
        HealthPermission.getReadPermission(HeartRateRecord::class),
        HealthPermission.getReadPermission(androidx.health.connect.client.records.RestingHeartRateRecord::class),
        HealthPermission.getReadPermission(androidx.health.connect.client.records.WeightRecord::class),
        HealthPermission.getReadPermission(androidx.health.connect.client.records.HeightRecord::class),
        HealthPermission.getReadPermission(androidx.health.connect.client.records.TotalCaloriesBurnedRecord::class),
        HealthPermission.getReadPermission(ActiveCaloriesBurnedRecord::class),
        HealthPermission.getReadPermission(androidx.health.connect.client.records.DistanceRecord::class),
        HealthPermission.getReadPermission(androidx.health.connect.client.records.StepsRecord::class),
        HealthPermission.getReadPermission(androidx.health.connect.client.records.SpeedRecord::class),
        HealthPermission.getReadPermission(androidx.health.connect.client.records.ElevationGainedRecord::class),
        HealthPermission.getReadPermission(androidx.health.connect.client.records.PowerRecord::class),
        HealthPermission.getReadPermission(androidx.health.connect.client.records.SleepSessionRecord::class),
        HealthPermission.getReadPermission(androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord::class),
        HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY
    )

    private lateinit var predictionPipeline: FitnessPredictionPipeline

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        predictionPipeline = LegacyEnsemblePipeline(EnsembleInferenceEngine(applicationContext))

        val database = FitnessDatabase.getDatabase(applicationContext)
        val workoutDao = database.workoutDao()
        val userPreferences = UserPreferences(applicationContext)

        val intelligenceEngine = TrainingIntelligenceEngine()

        val calculateUseCase = CalculateAdvancedMetricsUseCase(predictionPipeline, intelligenceEngine)
        val analyzeTrendsUseCase = AnalyzeTrainingTrendsUseCase(predictionPipeline, intelligenceEngine = intelligenceEngine)

        val repository = WorkoutRepositoryImpl(applicationContext, workoutDao, userPreferences, calculateUseCase)

        val factory = DashboardViewModelFactory(repository, workoutDao, calculateUseCase, analyzeTrendsUseCase, userPreferences)
        val viewModel = ViewModelProvider(this, factory)[DashboardViewModel::class.java]

        val requestPermissionContract = PermissionController.createRequestPermissionResultContract()
        val permissionLauncher = registerForActivityResult(requestPermissionContract) { granted ->
            val missing = neededPermissions.filter { it !in granted }
            if (missing.isEmpty()) {
                viewModel.triggerLocalSyncPipeline()
            } else {
                Toast.makeText(this, "Permissions required for analysis.", Toast.LENGTH_LONG).show()
            }
        }

        val sdkStatus = HealthConnectClient.getSdkStatus(this)
        if (sdkStatus == HealthConnectClient.SDK_AVAILABLE) {
            val client = HealthConnectClient.getOrCreate(this)
            lifecycleScope.launch {
                val granted = client.permissionController.getGrantedPermissions()
                val missing = neededPermissions.filter { it !in granted }
                if (missing.isNotEmpty()) {
                    permissionLauncher.launch(neededPermissions)
                } else {
                    viewModel.triggerLocalSyncPipeline()
                }
            }
        }

        setContent {
            com.jay.fitnessanalyzer.presentation.theme.FitnessIntelligenceTheme {
                DashboardScreen(viewModel = viewModel)
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        predictionPipeline.close()
    }
}
