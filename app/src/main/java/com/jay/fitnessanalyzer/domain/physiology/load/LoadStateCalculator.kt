package com.jay.fitnessanalyzer.domain.physiology.load

import kotlin.math.exp

data class DailyLoadState(val day: Long, val dailyLoad: Double, val atl7: Double, val ctl28: Double, val ctl42: Double, val tsb: Double)

object LoadStateCalculator {
    /** Zero-load days are included; state initialization is explicitly zero. */
    fun calculate(dailyLoad: Map<Long, Double>): List<DailyLoadState> {
        if (dailyLoad.isEmpty()) return emptyList()
        var atl = 0.0; var ctl28 = 0.0; var ctl42 = 0.0
        val result = mutableListOf<DailyLoadState>()
        for (day in dailyLoad.keys.min()..dailyLoad.keys.max()) {
            val load = (dailyLoad[day] ?: 0.0).coerceAtLeast(0.0)
            atl += (load - atl) * (1.0 - exp(-1.0 / 7.0))
            ctl28 += (load - ctl28) * (1.0 - exp(-1.0 / 28.0))
            ctl42 += (load - ctl42) * (1.0 - exp(-1.0 / 42.0))
            result += DailyLoadState(day, load, atl, ctl28, ctl42, ctl42 - atl)
        }
        return result
    }
}
