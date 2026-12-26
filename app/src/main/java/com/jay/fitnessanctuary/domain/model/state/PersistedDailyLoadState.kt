package com.jay.fitnessanctuary.domain.model.state

/** Storage-independent projection of one persisted channel state for downstream analysis. */
data class PersistedDailyLoadState(
    val dayKey: String,
    val timezoneId: String,
    val loadChannel: String,
    val modalityKey: String,
    val asOfTimestampMillis: Long,
    val cardioLoadState: Double?,
    val externalLoadState: Double?,
    val fitnessFatigueState: String,
    val recoveryObservationState: String,
    val sourceCoverage: Double?,
    val algorithmVersion: String,
    val inputFingerprint: String,
    val dailyLoad: Double?,
    val atl7: Double?,
    val ctl28: Double?,
    val ctl42: Double?,
    val tsb: Double?,
    val acwr: Double?,
    val observationStatus: String,
    val initializing: Boolean,
)
