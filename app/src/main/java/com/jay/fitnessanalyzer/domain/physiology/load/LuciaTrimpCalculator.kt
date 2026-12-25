package com.jay.fitnessanalyzer.domain.physiology.load

import com.jay.fitnessanalyzer.domain.physiology.hr.HeartRateZoneResult

object LuciaTrimpCalculator {
    fun calculate(zones: HeartRateZoneResult): Double =
        zones.zoneSeconds[0] / 60.0 +
            (zones.zoneSeconds[1] + zones.zoneSeconds[2]) / 60.0 * 2.0 +
            (zones.zoneSeconds[3] + zones.zoneSeconds[4]) / 60.0 * 3.0
}
