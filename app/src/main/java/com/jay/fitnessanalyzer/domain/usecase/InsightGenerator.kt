package com.jay.fitnessanalyzer.domain.usecase

import com.jay.fitnessanalyzer.domain.model.*

/** Describes calculated load views without converting them into safety or recovery claims. */
class InsightGenerator {
    fun generateInsights(
        loadMetrics: LoadMetrics,
        fitnessMetrics: FitnessMetrics,
        efficiencyTrend: List<EfficiencyPoint>,
        confidence: DataConfidence,
    ): List<TrainingInsight> = buildList {
        if (confidence == DataConfidence.LOW) add(TrainingInsight(
            "Limited history", "There is not enough longitudinal history for a stable personal trend view.", InsightType.INFO, 5))

        if (loadMetrics.acuteLoad > 0f || loadMetrics.chronicLoad > 0f) add(TrainingInsight(
            "Training load reference", "ATL and CTL are exponentially weighted summaries of recorded session load, not direct measurements of fatigue or fitness.", InsightType.INFO, 4))

        if (loadMetrics.acwr > 0f) add(TrainingInsight(
            "ACWR is descriptive", "The current acute-to-chronic ratio summarizes the selected load history. It does not determine injury risk or a safe workload.", InsightType.INFO, 4))

        if (loadMetrics.monotony > 0f) add(TrainingInsight(
            "Recent load variability", "Seven-day load monotony is ${"%.2f".format(loadMetrics.monotony)} from the recorded daily load series.", InsightType.INFO, 5))

        if (efficiencyTrend.isNotEmpty()) add(TrainingInsight(
            "Efficiency observations", "${efficiencyTrend.size} pace and heart-rate observations are available for comparison. Differences can reflect route, weather, device and workout structure.", InsightType.INFO, 5))
    }
}
