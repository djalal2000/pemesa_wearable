package com.bharathvishal.messagecommunicationusingwearabledatalayer

import java.security.MessageDigest
import java.util.UUID

internal const val CONFIG_PATH = "/pemesa/config-v1"
internal const val CONFIG_PROTOCOL_REVISION = 3
internal fun configDigest(payload: String): String = MessageDigest.getInstance("SHA-256")
    .digest(payload.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 255) }
internal fun validConfigVersion(version: String): Boolean =
    version.length == 36 && runCatching { UUID.fromString(version).toString() == version }.getOrDefault(false)
internal fun validConfigDigest(hash: String): Boolean = hash.length == 64 && hash.all { it in '0'..'9' || it in 'a'..'f' }
internal fun configMatches(expectedVersion: String, expectedHash: String, actualVersion: String, actualHash: String): Boolean =
    validConfigVersion(expectedVersion) && validConfigDigest(expectedHash) &&
        expectedVersion == actualVersion && expectedHash == actualHash
internal fun canReplaceConfig(expectedVersion: String, expectedHash: String, actualVersion: String, actualHash: String): Boolean =
    if (actualVersion.isEmpty() && actualHash.isEmpty()) expectedVersion.isEmpty() && expectedHash.isEmpty()
    else configMatches(expectedVersion, expectedHash, actualVersion, actualHash)

/** Classify the two authenticated, empty-body write responses. Never accept a missing response. */
internal fun influxProbeStatus(activity: Int, wearable: Int, error: String = ""): String {
    if (error.isNotBlank()) return when (error) {
        "TLS", "DNS", "NETWORK", "CONFIG" -> error
        else -> "NETWORK"
    }
    val codes = listOf(activity, wearable)
    return when {
        codes.all { it == 204 } -> "OK"
        401 in codes || 403 in codes -> "AUTH"
        404 in codes -> "BUCKET"
        400 in codes -> "CONFIG"
        codes.any { it == 429 || it >= 500 } -> "SERVER"
        codes.any { it <= 0 } -> "NETWORK"
        codes.any { (it in 200..399 && it != 204) || it == 405 } -> "ENDPOINT"
        else -> "CONFIG"
    }
}
