package com.jay.fitnessanalyzer.data.ml

import android.content.Context
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

data class LoadedModelAsset(val buffer: ByteBuffer, val sha256: String)

object ModelAssetLoader {
    fun load(context: Context, assetPath: String, expectedSha256: String): LoadedModelAsset {
        require(assetPath.isNotBlank() && expectedSha256.matches(Regex("[0-9a-fA-F]{64}")))
        val bytes = context.assets.open(assetPath).use { it.readBytes() }
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        require(hash.equals(expectedSha256, ignoreCase = true)) { "Model asset hash mismatch: $assetPath" }
        val direct = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder())
        direct.put(bytes).rewind()
        return LoadedModelAsset(direct, hash)
    }
}
