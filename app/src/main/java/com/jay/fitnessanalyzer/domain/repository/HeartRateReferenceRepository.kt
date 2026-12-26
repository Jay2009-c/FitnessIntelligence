package com.jay.fitnessanalyzer.domain.repository

import com.jay.fitnessanalyzer.domain.model.HeartRateReference

interface HeartRateReferenceRepository {
    suspend fun save(reference: HeartRateReference)
    suspend fun latestEligible(userKey: String, asOfMillis: Long): HeartRateReference?
}
