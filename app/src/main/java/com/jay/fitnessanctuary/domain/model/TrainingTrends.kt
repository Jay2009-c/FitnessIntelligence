package com.jay.fitnessanctuary.domain.model

data class TrainingTrends(
    val readinessScore: Int?,
    val vo2Max: Float?,
    val loadMetrics: LoadMetrics,
    val fitnessMetrics: FitnessMetrics,
    val insights: List<TrainingInsight>,
    val efficiencyTrend: List<EfficiencyPoint>,
    val confidence: DataConfidence = DataConfidence.LOW,
    val physiologyProfile: PhysiologyProfile = PhysiologyProfile(),
    val intelligence: TrainingIntelligence = TrainingIntelligence(),
    val workloadChannels: Map<String, ChannelLoadSummary> = emptyMap(),
    val loadStateAvailable: Boolean = true
)

data class ChannelLoadSummary(val modalityKey: String, val dailyLoad: Double?, val atl7: Double?, val ctl28: Double?, val ctl42: Double?, val tsb: Double?, val acwr: Double?, val status: String, val initializing: Boolean, val unit: String = "AU")

data class PhysiologyProfile(
    val rollingRestingHr: BaselineSnapshot = BaselineSnapshot(),
    val avgTrainingHr: BaselineSnapshot = BaselineSnapshot(),
    val avgEfficiency: BaselineSnapshot = BaselineSnapshot(),
    val typicalWeeklyLoad: BaselineSnapshot = BaselineSnapshot(),
    val hrvBaseline: BaselineSnapshot = BaselineSnapshot(),
    val sleepQualityBaseline: BaselineSnapshot = BaselineSnapshot(),
    val environmentalBaseline: BaselineSnapshot = BaselineSnapshot(),
    val consistencyStreakDays: Int = 0,
    val stressIndexBaseline: Float? = null
)

data class BaselineSnapshot(
    val shortTerm14d: Float? = null,
    val mediumTerm28d: Float? = null,
    val longTerm42d: Float? = null,
    val standardDeviation: Float? = null // For Z-Score Normalization
) {
    val value: Float? get() = mediumTerm28d ?: shortTerm14d

    fun toInt(): Int = value?.toInt() ?: 0
}

data class TrainingIntelligence(
    val currentState: TrainingState = TrainingState.MAINTAINING,
    val stateDescription: String = "",
    val readinessExplanation: String = "",
    val trendInsights: List<TrainingInsight> = emptyList(),
    val anomalies: List<AnomalySignal> = emptyList(),
    val workoutClassifications: Map<String, EffortContext> = emptyMap(),
    val mlRiskScore: Float = 0f, 
    val recoveryEndTimeMillis: Long? = null, 
    val dailyLoadTarget: Float? = null, 
    val fuelEfficiencyScore: Float? = null,
    val predictedReadinessImpact: Map<String, Int> = emptyMap(), // Map of EffortContext to predicted score change
    val aiInterpretationVector: AIFeatureVector? = null
)

enum class EffortContext {
    RECOVERY, ENDURANCE, TEMPO, THRESHOLD, INTERVAL, MAX_EFFORT, UNKNOWN
}

enum class TrainingState {
    FRESH, PRODUCTIVE, FATIGUED, OVERREACHING, RECOVERING, DETRAINING, MAINTAINING
}

data class AnomalySignal(
    val metric: String,
    val message: String,
    val severity: Int // 1-3
)

enum class DataConfidence {
    LOW,    // < 7 days of data
    MEDIUM, // 7-21 days of data
    HIGH    // > 21 days of data
}

data class LoadMetrics(
    val acuteLoad: Float,      // ATL (short-term)
    val chronicLoad: Float,    // CTL (long-term)
    val acwr: Float,           // Acute:Chronic Workload Ratio
    val monotony: Float,
    val strain: Float,
)

data class FitnessMetrics(
    val ctl: Float,   // Chronic Training Load (42-day EMA for TSB)
    val ctl28: Float, // Chronic Training Load (28-day EMA for ACWR)
    val atl: Float,   // Acute Training Load (7-day EMA for Fatigue)
    val tsb: Float,   // Training Stress Balance (Form)
    val ctlSlope: Float = 0f 
) {
    val ctl42: Float get() = ctl
}

data class DailyFitnessSnapshot(
    val epochDay: Long,
    val dayStartMillis: Long,
    val dailyTrimp: Float,
    val fitness: FitnessMetrics,
    val load: LoadMetrics
)

data class TrainingInsight(
    val title: String,
    val message: String,
    val type: InsightType,
    val priority: Int // 1 (Highest) to 5
)

enum class InsightType {
    WARNING,
    OPTIMIZATION,
    ACHIEVEMENT,
    INFO
}

data class EfficiencyPoint(
    val timestampMillis: Long,
    val efficiencyFactor: Float // Pace / HR
)
