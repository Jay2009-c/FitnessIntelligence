package com.jay.fitnessanctuary.domain.physiology.load

import kotlin.math.exp

data class DailyLoadState(val day: Long, val dailyLoad: Double, val atl7: Double, val ctl28: Double, val ctl42: Double, val tsb: Double)
enum class DailyObservationStatus { COMPLETE_WITH_LOAD, COMPLETE_NO_WORKOUT, PARTIAL, UNKNOWN, PERMISSION_MISSING, SYNC_FAILED }
enum class LoadChannel { BANISTER_TRIMP, EDWARDS_TRIMP, SESSION_RPE, RUNNING_DISTANCE, CYCLING_DISTANCE, CYCLING_POWER, OTHER_EXTERNAL }
data class LoadChannelKey(val channel: LoadChannel, val modalityKey: String)
data class StatusAwareDailyLoad(val load: Double?, val status: DailyObservationStatus)
data class DailyChannelState(val day: Long, val dailyLoad: Double?, val atl7: Double?, val ctl28: Double?, val ctl42: Double?, val tsb: Double?, val acwr: Double?, val status: DailyObservationStatus, val initializing: Boolean)

object LoadStateCalculator {
    /** Unknown and incomplete days invalidate the state until a later complete history rebuild. */
    fun calculateStatusAware(dailyLoad: Map<Long, StatusAwareDailyLoad>, channel: String): List<DailyChannelState> {
        if (dailyLoad.isEmpty()) return emptyList()
        var atl = 0.0; var ctl28 = 0.0; var ctl42 = 0.0; var valid = true
        val first = dailyLoad.keys.min()
        val last = dailyLoad.keys.max()
        val output = mutableListOf<DailyChannelState>()
        for (day in first..last) {
            val item = dailyLoad[day] ?: StatusAwareDailyLoad(null, DailyObservationStatus.UNKNOWN)
            if (item.status in setOf(DailyObservationStatus.UNKNOWN, DailyObservationStatus.PERMISSION_MISSING, DailyObservationStatus.SYNC_FAILED, DailyObservationStatus.PARTIAL) ||
                (item.status == DailyObservationStatus.COMPLETE_WITH_LOAD && item.load?.let { it.isFinite() && it >= 0.0 } != true)) valid = false
            val load = when (item.status) {
                DailyObservationStatus.COMPLETE_NO_WORKOUT -> 0.0
                DailyObservationStatus.COMPLETE_WITH_LOAD -> item.load?.takeIf { it.isFinite() && it >= 0 }
                else -> null
            }
            if (valid && load != null) {
                atl += (load - atl) * (1.0 - exp(-1.0 / 7.0)); ctl28 += (load - ctl28) * (1.0 - exp(-1.0 / 28.0)); ctl42 += (load - ctl42) * (1.0 - exp(-1.0 / 42.0))
            }
            val warmupDays = day - first + 1
            output += DailyChannelState(day, load, atl.takeIf { valid }, ctl28.takeIf { valid }, ctl42.takeIf { valid }, (ctl42-atl).takeIf { valid }, (atl/ctl28).takeIf { valid && ctl28 > 0 && warmupDays >= 84 }, item.status, warmupDays < 126)
        }
        return output
    }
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
