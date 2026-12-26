package com.jay.fitnessanctuary.domain.repository

import com.jay.fitnessanctuary.domain.model.HeartRateReference

interface HeartRateReferenceRepository {
    suspend fun save(reference: HeartRateReference)
    suspend fun latestEligible(userKey: String, asOfMillis: Long): HeartRateReference?
}
