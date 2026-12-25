package com.jay.fitnessanalyzer.domain.quality

import com.jay.fitnessanalyzer.domain.model.WorkoutSession
import com.jay.fitnessanalyzer.domain.model.quality.SufficiencyAssessment

class MetricQualityAssessor {
    fun heartRateAverage(session: WorkoutSession): SufficiencyAssessment {
        val valid = session.heartRateSamples.count { it.bpm in 25..240 && it.confidence > 0f }
        val sufficient = valid >= 2 && session.durationSeconds > 0
        return SufficiencyAssessment(sufficient, valid, 2, if (sufficient) null else "INSUFFICIENT_VALID_HR_SAMPLES")
    }

    fun actualHrv(session: WorkoutSession): SufficiencyAssessment {
        val valid = if (!session.isHrvEstimated && session.hrvRmssd?.let { it.isFinite() && it > 0f } == true) 1 else 0
        return SufficiencyAssessment(valid == 1, valid, 1, if (valid == 1) null else "NO_DIRECT_HRV_OBSERVATION")
    }
}
