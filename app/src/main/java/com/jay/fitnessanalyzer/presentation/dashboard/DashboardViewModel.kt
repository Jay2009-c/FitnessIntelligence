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

    private val _isDarkMode = MutableStateFlow(userPreferences.isDarkMode())
    val isDarkMode: StateFlow<Boolean> = _isDarkMode.asStateFlow()
    private val profileVersion = MutableStateFlow(0)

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

    val viewState: StateFlow<DashboardState> = combine(
        workoutDao.readLocalDatabaseStream().distinctUntilChanged(),
        profileVersion
    ) { records, _ ->
        val profile = userPreferences.getUserProfile()
        val domainSessions = records.map { entity ->
            val domain = entity.toDomain()
            val age = profile.age ?: domain.age
            val estimatedMaxHr = age?.let { (208.0 - 0.7 * it).toInt() } ?: domain.estimatedMaxHeartRate
            domain.copy(
                age = age,
                weightKg = profile.weightKg ?: domain.weightKg,
                heightCm = profile.heightCm ?: domain.heightCm,
                isMale = profile.isMale ?: domain.isMale,
                estimatedMaxHeartRate = estimatedMaxHr
            )
        }
        val currentHash = Pair(
            domainSessions.map { Pair(it.sessionId, it.startTimeMillis) },
            profile
        ).hashCode()

        val analyzedList = calculateUseCase.execute(domainSessions)
        val trends = if (currentHash == cachedSessionsHash && cachedTrends != null) {
            cachedTrends!!
        } else {
            val newTrends = analyzeTrendsUseCase.execute(analyzedList)
            cachedSessionsHash = currentHash
            cachedTrends = newTrends
            newTrends
        }
        DashboardState.Success(analyzedList, trends) as DashboardState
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
                if (userPreferences.isReprocessRequired(CalculateAdvancedMetricsUseCase.ALGORITHM_VERSION)) {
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
        profileVersion.value += 1
        viewModelScope.launch(Dispatchers.IO) {
            _isSyncing.value = true
            try {
                repository.reprocessAndSaveAllWorkouts(force = true)
                repository.runLocalHealthConnectSync()
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                _isSyncing.value = false
            }
        }
    }

    fun getUserProfile(): UserProfile = userPreferences.getUserProfile()
}
