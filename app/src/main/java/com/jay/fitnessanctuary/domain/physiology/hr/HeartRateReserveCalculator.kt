package com.jay.fitnessanctuary.domain.physiology.hr

object HeartRateReserveCalculator {
    fun fraction(hr: Double, restingHr: Double, maxHr: Double): Double? {
        val reserve = maxHr - restingHr
        if (!hr.isFinite() || !restingHr.isFinite() || !maxHr.isFinite() || reserve <= 0.0) return null
        return ((hr - restingHr) / reserve).coerceIn(0.0, 1.0)
    }
}
