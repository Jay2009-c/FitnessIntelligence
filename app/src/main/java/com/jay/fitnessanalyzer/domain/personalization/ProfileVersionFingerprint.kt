package com.jay.fitnessanalyzer.domain.personalization

import com.jay.fitnessanalyzer.domain.model.UserProfile
import java.security.MessageDigest

object ProfileVersionFingerprint {
    fun of(profile: UserProfile, version: String): String {
        val stable = "$version|${profile.age}|${profile.weightKg}|${profile.heightCm}|${profile.isMale}"
        return MessageDigest.getInstance("SHA-256").digest(stable.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
