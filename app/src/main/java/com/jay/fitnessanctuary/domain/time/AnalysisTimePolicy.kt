package com.jay.fitnessanctuary.domain.time

import java.time.Instant
import java.time.ZoneId
import java.time.LocalDate

data class AnalysisTimePolicy(val zoneId: String) {
    private val zone get() = ZoneId.of(zoneId)
    fun dayKey(timestampMillis: Long): Long = Instant.ofEpochMilli(timestampMillis).atZone(zone).toLocalDate().toEpochDay()
    fun dayStartMillis(dayKey: Long): Long = LocalDate.ofEpochDay(dayKey).atStartOfDay(zone).toInstant().toEpochMilli()
}
