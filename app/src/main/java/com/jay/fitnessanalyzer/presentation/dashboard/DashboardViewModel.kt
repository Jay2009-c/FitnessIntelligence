package com.jay.fitnessanalyzer.presentation.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jay.fitnessanalyzer.data.local.UserPreferences
import com.jay.fitnessanalyzer.data.local.WorkoutDao
import com.jay.fitnessanalyzer.data.local.toDomain
import com.jay.fitnessanalyzer.data.repository.WorkoutRepositoryImpl
import com.jay.fitnessanalyzer.domain.model.TrainingTrends
import com.jay.fitnessanalyzer.domain.model.UserProfile
import com.jay.fitnessanalyzer.domain.usecase.AnalyzeTrainingTrendsUseCase
import com.jay.fitnessanalyzer.domain.usecase.CalculateAdvancedMetricsUseCase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

class DashboardViewModel(
    private val repository: WorkoutRepositoryImpl,
    workoutDao: WorkoutDao,
    private val calculateUseCase: CalculateAdvancedMetricsUseCase,
    private val analyzeTrendsUseCase: AnalyzeTrainingTrendsUseCase,
    private val userPreferences: UserPreferences
) : ViewModel() {

    private var cachedSessionsHash: Int? = null
    private var cachedTrends: TrainingTrends? = null
    private var cachedAnalyzedSessions: List<com.jay.fitnessanalyzer.domain.model.WorkoutSession>? = null

    private val _isDarkMode = MutableStateFlow(userPreferences.isDarkMode())
    val isDarkMode: StateFlow<Boolean> = _isDarkMode.asStateFlow()

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    init {
        triggerLocalSyncPipeline()
    }

    fun toggleDarkMode() {
        val nextMode = !_isDarkMode.value
        userPreferences.setDarkMode(nextMode)
        _isDarkMode.value = nextMode
    }

    val viewState: StateFlow<DashboardState> = workoutDao.readLocalDatabaseStream().distinctUntilChanged().map { records ->
        val domainSessions = records.map { it.toDomain() }
        val currentHash = domainSessions.hashCode()
        val trends = if (currentHash == cachedSessionsHash && cachedTrends != null) {
            cachedTrends!!
        } else {
            val analyzedList = calculateUseCase.execute(domainSessions)
            val newTrends = analyzeTrendsUseCase.execute(analyzedList)
            cachedSessionsHash = currentHash
            cachedTrends = newTrends
            cachedAnalyzedSessions = analyzedList
            newTrends
        }
        DashboardState.Success(cachedAnalyzedSessions.orEmpty(), trends) as DashboardState
    }
        .flowOn(Dispatchers.Default)
        .catch { err ->
            err.printStackTrace()
            emit(DashboardState.Error(err.message ?: "Critical SQLite stream capture error"))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), DashboardState.Loading)

    fun triggerLocalSyncPipeline() {
        if (_isSyncing.value) return
        viewModelScope.launch(Dispatchers.IO) {
            _isSyncing.value = true
            try {
                if (repository.isReprocessRequired()) {
                    repository.reprocessAndSaveAllWorkouts(force = true)
                }
                repository.runLocalHealthConnectSync()
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                _isSyncing.value = false
            }
        }
    }

    fun saveUserProfile(profile: UserProfile) {
        userPreferences.saveUserProfile(profile)
        // Profile edits apply to future imports. Historical session snapshots are preserved.
        triggerLocalSyncPipeline()
    }

    fun getUserProfile(): UserProfile = userPreferences.getUserProfile()
}
