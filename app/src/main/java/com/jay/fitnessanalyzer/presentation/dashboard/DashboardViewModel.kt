package com.jay.fitnessanalyzer.presentation.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jay.fitnessanalyzer.data.local.UserPreferences
import com.jay.fitnessanalyzer.data.local.WorkoutDao
import com.jay.fitnessanalyzer.data.local.toDomain
import com.jay.fitnessanalyzer.data.repository.WorkoutRepositoryImpl
import com.jay.fitnessanalyzer.data.repository.FitnessAnalysisRepository
import com.jay.fitnessanalyzer.domain.model.TrainingTrends
import com.jay.fitnessanalyzer.domain.model.UserProfile
import com.jay.fitnessanalyzer.domain.model.HeartRateReference
import com.jay.fitnessanalyzer.domain.model.observation.MeasurementProvenance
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
    , private val analysisRepository: FitnessAnalysisRepository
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

    val viewState: StateFlow<DashboardState> = combine(
        workoutDao.readLocalDatabaseStream().distinctUntilChanged(),
        analysisRepository.observeDailyStates().distinctUntilChanged(),
    ) { records, persistedStates -> records to persistedStates }.map { (records, persistedStates) ->
        val domainSessions = records.map { it.toDomain() }
        val currentHash = 31 * domainSessions.hashCode() + persistedStates.hashCode()
        val trends = if (currentHash == cachedSessionsHash && cachedTrends != null) {
            cachedTrends!!
        } else {
            val analyzedList = calculateUseCase.execute(domainSessions)
            val newTrends = analyzeTrendsUseCase.executeFromPersisted(analyzedList, persistedStates)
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
                cachedSessionsHash = null
                cachedTrends = null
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

    fun saveVerifiedHeartRateReference(resting: Double, maximum: Double) {
        val profile = userPreferences.getUserProfile()
        val gender = profile.isMale ?: return
        if ((profile.age ?: 0) < 18 || resting <= 0 || maximum <= resting) return
        viewModelScope.launch(Dispatchers.IO) {
            analysisRepository.save(HeartRateReference("local-profile", resting, maximum,
                MeasurementProvenance.USER_ENTERED, MeasurementProvenance.USER_ENTERED,
                System.currentTimeMillis(), true, if (gender) "adult_conventional_banister_male" else "adult_conventional_banister_female"))
            cachedSessionsHash = null
            cachedTrends = null
        }
    }

    fun saveSessionRpe(sessionId: String, rpeCr10: Float) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.recordSessionRpe(sessionId, rpeCr10)
            cachedSessionsHash = null
            cachedTrends = null
        }
    }
}
