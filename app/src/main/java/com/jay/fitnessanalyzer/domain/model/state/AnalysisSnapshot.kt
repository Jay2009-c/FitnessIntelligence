package com.jay.fitnessanalyzer.domain.model.state

import com.jay.fitnessanalyzer.domain.model.metric.MetricEstimate
import com.jay.fitnessanalyzer.domain.physiology.load.DailyLoadState
import com.jay.fitnessanalyzer.domain.physiology.load.LoadChannelKey
import com.jay.fitnessanalyzer.domain.physiology.load.DailyChannelState
import com.jay.fitnessanalyzer.domain.model.metric.PersonalBaselineSnapshot

data class AnalysisSnapshot(
    val algorithmVersion: String,
    val asOfTimestampMillis: Long,
    val inputFingerprint: String,
    val sessionEstimates: Map<String, List<MetricEstimate<Double>>>,
    val dailyCardioLoad: Map<Long, Double>,
    val dailyExternalLoad: Map<Long, Double>,
    val dailyLoadStates: List<DailyLoadState>,
    val channelStates: Map<LoadChannelKey, List<DailyChannelState>> = emptyMap(),
    val baselinesUsed: List<PersonalBaselineSnapshot> = emptyList(),
)
