package com.jay.fitnessanalyzer.domain.personalization

data class ColdStartDecision(val eligible: Boolean, val reasonCode: String)

object ColdStartPolicy {
    fun assess(sampleCount: Int, requiredSamples: Int): ColdStartDecision =
        if (sampleCount >= requiredSamples) ColdStartDecision(true, "SUFFICIENT_HISTORY")
        else ColdStartDecision(false, "INSUFFICIENT_HISTORY")
}
