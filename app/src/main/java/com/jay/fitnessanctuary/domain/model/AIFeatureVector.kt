package com.jay.fitnessanctuary.domain.model

/**
 * PRODUCTION-GRADE MODEL INPUT REGISTRY
 * Strictly aligned with the Global Ensemble ML Pipeline.
 */

/**
 * The consolidated "Interpretation Vector" used for final readiness synthesis.
 */
@Deprecated("Legacy positional M1-M6 feature vector; not used by production analysis.")
data class AIFeatureVector(
    val loadZScore: Float,
    val intensityEfficiency: Float,
    val autonomicRefinement: Float,
    val cardiacDriftIndex: Float,
    val metabolicShift: Float,
    val adaptationRate: Float,
    val fatigueResidual: Float
)

/**
 * Model 1: TRIMP Neural Refiner
 */
data class M1_TrimpInput(
    val rawTrimp: Float,
    val hrvDelta: Float,
    val thermalStress: Float,
    val cardiacDrift: Float,
    val intensityRatio: Float,
    val sleepDebt: Float
) {
    fun toFloatArray(): FloatArray = floatArrayOf(
        rawTrimp, hrvDelta, thermalStress, cardiacDrift, intensityRatio, sleepDebt
    )
}

/**
 * Model 2: VO2Max Ensemble Refiner
 */
data class M2_Vo2Input(
    val speedToHrRatio: Float,
    val mechanicalEfficiency: Float,
    val gradeFactor: Float,
    val cadenceConsistency: Float,
    val duration: Float,
    val age: Float,
    val weight: Float,
    val gender: Float
) {
    fun toFloatArray(): FloatArray = floatArrayOf(
        speedToHrRatio, mechanicalEfficiency, gradeFactor, cadenceConsistency,
        duration, age, weight, gender
    )
}

/**
 * Model 3: Recovery Regressor
 */
data class M3_RecoveryInput(
    val cumulativeTrimp: Float,
    val sleepDurationHours: Float,
    val deepSleepPct: Float,
    val remSleepPct: Float,
    val morningHrv: Float,
    val restingHrDelta: Float,
    val tsb: Float
) {
    fun toFloatArray(): FloatArray = floatArrayOf(
        cumulativeTrimp, sleepDurationHours, deepSleepPct, remSleepPct,
        morningHrv, restingHrDelta, tsb
    )
}

/**
 * Model 4: Temporal Risk Engine
 */
data class M4_RiskDay(
    val acwr: Float,
    val monotony: Float,
    val strain: Float,
    val ctlSlope: Float,
    val efficiencyDecay: Float,
    val autonomicInstability: Float,
    val loadJump: Float
) {
    fun toFloatArray(): FloatArray = floatArrayOf(
        acwr, monotony, strain, ctlSlope, efficiencyDecay, autonomicInstability, loadJump
    )
}

/**
 * Model 5: Adaptive Load Forecaster
 */
data class M5_ForecastDay(
    val chronotypeSin: Float,
    val chronotypeCos: Float,
    val historicalFrequency: Float,
    val typicalIntensity: Float,
    val restDayProximity: Float,
    val chronicLoad: Float
) {
    fun toFloatArray(): FloatArray = floatArrayOf(
        chronotypeSin, chronotypeCos, historicalFrequency, typicalIntensity, restDayProximity, chronicLoad
    )
}

/**
 * Model 6: Global Correction Layer
 */
data class M6_GlobalInput(
    val riskProbability: Float,
    val predictedRecovery: Float,
    val algorithmicReadiness: Float,
    val consistencyStreak: Float,
    val confidenceScore: Float,

    val trimpRefined: Float,
    val vo2Refined: Float,
    val forecastTrimp1: Float,
    val forecastTrimp2: Float,
    val forecastTrimp3: Float,

    val age: Float,
    val weight: Float,
    val gender: Float,
    val height: Float,
    val trainingAge: Float,
    val fitness: Float,
    val recoverySpeed: Float,
    val heatTolerance: Float,
    val injuryProneness: Float,
    val restHr: Float,
    val maxHr: Float,
    val baselineRmssd: Float,
    val baselineVo2: Float,
    val chronotype: Float
) {
    fun toFloatArray(): FloatArray = floatArrayOf(
        riskProbability, predictedRecovery, algorithmicReadiness, consistencyStreak, confidenceScore,
        trimpRefined, vo2Refined, forecastTrimp1, forecastTrimp2, forecastTrimp3,
        age, weight, gender, height, trainingAge, fitness, recoverySpeed, heatTolerance,
        injuryProneness, restHr, maxHr, baselineRmssd, baselineVo2, chronotype
    )
}
