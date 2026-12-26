package com.jay.fitnessanalyzer.domain.quality

object SyncPermissionPolicy {
    fun statusFor(sourceKey: String, missingSources: Set<String>): String =
        if (sourceKey in missingSources) "PERMISSION_MISSING" else "COMPLETE"

    fun processingStatus(missingSources: Set<String>, recordsFound: Boolean): String = when {
        missingSources.isNotEmpty() && recordsFound -> "PARTIAL_PERMISSION"
        missingSources.isNotEmpty() -> "PERMISSION_MISSING"
        recordsFound -> "COMPLETED"
        else -> "COMPLETED_EMPTY"
    }
}
