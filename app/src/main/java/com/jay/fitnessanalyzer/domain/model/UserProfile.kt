package com.jay.fitnessanalyzer.domain.model

data class UserProfile(
    val age: Int? = null,
    val weightKg: Float? = null,
    val heightCm: Float? = null,
    val isMale: Boolean? = null
) {
    val gender: Gender?
        get() = when (isMale) { true -> Gender.MALE; false -> Gender.FEMALE; null -> null }
}
