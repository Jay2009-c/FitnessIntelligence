package com.jay.fitnessanalyzer.domain.model

data class ProfileSnapshot(val profileId: String, val version: String, val effectiveFromMillis: Long,
    val age: Int?, val weightKg: Float?, val heightCm: Float?, val sexParameter: String?)
