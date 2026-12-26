package com.jay.fitnessanctuary.domain.physiology.hr

import com.jay.fitnessanctuary.domain.model.HeartRateSample

object HeartRateRecoveryCalculator {
    /** The caller must assert a documented exercise and recovery protocol. */
    fun hrr60(samples: List<HeartRateSample>, recoveryProtocolStandardized: Boolean): Int? {
        if (!recoveryProtocolStandardized) return null
        val ordered = samples.filter { it.bpm in 25..240 }.sortedBy { it.timestampMillis }
        if (ordered.size < 2) return null
        val end = ordered.last().timestampMillis
        val terminalStart = end - 60_000L
        val terminal = ordered.filter { it.timestampMillis >= terminalStart }
        val peak = terminal.maxByOrNull { it.bpm } ?: return null
        val target = peak.timestampMillis + 60_000L
        val recovery = ordered.firstOrNull { it.timestampMillis in target..(target + 10_000L) } ?: return null
        return (peak.bpm - recovery.bpm).takeIf { it >= 0 }
    }
}
