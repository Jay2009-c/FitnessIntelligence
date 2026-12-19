package com.jay.fitnessanalyzer.domain.usecase

import com.jay.fitnessanalyzer.domain.model.*

class InsightGenerator {

    fun generateInsights(
        loadMetrics: LoadMetrics,
        fitnessMetrics: FitnessMetrics,
        efficiencyTrend: List<EfficiencyPoint>,
        confidence: DataConfidence
    ): List<TrainingInsight> {
        val insights = mutableListOf<TrainingInsight>()

        if (confidence == DataConfidence.LOW) {
            insights.add(TrainingInsight(
                "Analytics Initializing",
                "We are still learning your baseline. Insights will become more accurate in a few days.",
                InsightType.INFO,
                5
            ))
        }

        // 1. ACWR & TSB Compound Insights (Safety first)
        when {
            loadMetrics.acwr > 1.5f && fitnessMetrics.tsb < -15f -> {
                insights.add(TrainingInsight(
                    "High Overload Risk",
                    "A rapid increase in load combined with high fatigue (TSB) significantly increases injury risk. Prioritize recovery.",
                    InsightType.WARNING,
                    1
                ))
            }
            loadMetrics.acwr > 1.3f -> {
                insights.add(TrainingInsight(
                    "Aggressive Building",
                    "Your workload is increasing rapidly. Monitor for unusual fatigue or persistent soreness.",
                    InsightType.OPTIMIZATION,
                    3
                ))
            }
            loadMetrics.acwr in 0.8f..1.2f -> {
                insights.add(TrainingInsight(
                    "Productive Training",
                    "Your workload is increasing at a safe and effective rate.",
                    InsightType.OPTIMIZATION,
                    3
                ))
            }
        }

        // 2. Peaking / Freshness
        if (fitnessMetrics.tsb > 10f && loadMetrics.acwr < 0.8f && confidence != DataConfidence.LOW) {
            insights.add(TrainingInsight(
                "Fresh & Ready",
                "Your fatigue has cleared and you are in a 'Peaking' state. Great time for a high-intensity effort.",
                InsightType.OPTIMIZATION,
                2
            ))
        }

        // 3. Efficiency & Fatigue Compound
        if (efficiencyTrend.size >= 10 && confidence != DataConfidence.LOW) {
            val recent = efficiencyTrend.takeLast(10)
            val firstHalf = recent.take(4).map { it.efficiencyFactor }.average()
            val secondHalf = recent.takeLast(4).map { it.efficiencyFactor }.average()
            
            if (secondHalf > firstHalf * 1.05) {
                insights.add(TrainingInsight(
                    "Aerobic Improvement",
                    "Your heart rate is lower for the same pace. Your cardiovascular system is adapting well.",
                    InsightType.ACHIEVEMENT,
                    2
                ))
            } else if (secondHalf < firstHalf * 0.90 && fitnessMetrics.tsb < -10f) {
                insights.add(TrainingInsight(
                    "Fatigue Impacting Efficiency",
                    "Your heart rate is higher than usual for your pace. This drop in efficiency is likely due to accumulated fatigue.",
                    InsightType.WARNING,
                    2
                ))
            }
        }

        // 4. Monotony Insights
        if (loadMetrics.monotony > 2.0f && loadMetrics.acuteLoad > 50f) {
            insights.add(TrainingInsight(
                "High Training Monotony",
                "Every day feels the same. Add variability in intensity (polarized training) to improve adaptation.",
                InsightType.WARNING,
                4
            ))
        }

        // 5. Detraining Insight
        if (loadMetrics.acwr < 0.5f && confidence != DataConfidence.LOW) {
            val message = if (fitnessMetrics.ctl > 5f) {
                "Your training load has dropped significantly. Your cardiovascular base is starting to decline."
            } else {
                "Not enough recent activity to maintain fitness. Consistency is key to seeing improvements."
            }
            insights.add(TrainingInsight(
                "Inactivity Detected",
                message,
                InsightType.INFO,
                3
            ))
        }

        return insights.sortedBy { it.priority }
    }
}
