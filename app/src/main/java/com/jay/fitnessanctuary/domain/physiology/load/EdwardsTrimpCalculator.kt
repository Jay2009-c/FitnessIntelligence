package com.jay.fitnessanctuary.domain.physiology.load

import com.jay.fitnessanctuary.domain.physiology.hr.HeartRateZoneResult

object EdwardsTrimpCalculator {
    fun calculate(zones: HeartRateZoneResult): Double = zones.zoneSeconds.withIndex().sumOf { (index, seconds) ->
        (index + 1) * (seconds / 60.0)
    }
}
