package com.bharathvishal.messagecommunicationusingwearabledatalayer

internal const val PROFESSION_NAMES_PREFERENCES = "profession_display_names"

internal enum class SettingsNameError { EMPTY, DELIMITER, DUPLICATE }

internal fun professionNameError(name: String, otherNames: List<String>): SettingsNameError? =
    when {
        name.isBlank() -> SettingsNameError.EMPTY
        otherNames.any { it.equals(name.trim(), ignoreCase = true) } -> SettingsNameError.DUPLICATE
        else -> null
    }

internal fun activityNameError(name: String, otherNames: List<String>): SettingsNameError? =
    when {
        name.isBlank() -> SettingsNameError.EMPTY
        name.any { it == ',' || it == ':' || it == '\n' || it == '\r' } -> SettingsNameError.DELIMITER
        otherNames.any { it == name.trim() } -> SettingsNameError.DUPLICATE
        else -> null
    }

/** Field-level hints: HTTP auth and missing-resource responses may be ambiguous. */
internal enum class InfluxFieldIssue {
    REQUIRED, INVALID_URL, SAME_BUCKET, UNREACHABLE, TLS, ENDPOINT, SERVER,
    CHECK_ORG, CHECK_TOKEN, CHECK_BUCKET, BUCKET_DENIED
}

internal fun influxDraftIssues(url: String, org: String, activity: String, wearable: String, hasToken: Boolean): Map<String, InfluxFieldIssue> = buildMap {
    if (!validServerUrl(url)) put("url", InfluxFieldIssue.INVALID_URL)
    if (org.isBlank()) put("org", InfluxFieldIssue.REQUIRED)
    if (activity.isBlank()) put("activity", InfluxFieldIssue.REQUIRED)
    if (wearable.isBlank()) put("wearable", InfluxFieldIssue.REQUIRED)
    if (activity.isNotBlank() && activity == wearable) {
        put("activity", InfluxFieldIssue.SAME_BUCKET)
        put("wearable", InfluxFieldIssue.SAME_BUCKET)
    }
    if (!hasToken) put("token", InfluxFieldIssue.REQUIRED)
}

internal fun influxFieldIssues(activity: Int, wearable: Int, error: String): Map<String, InfluxFieldIssue> = buildMap {
    val responses = mapOf("activity" to activity, "wearable" to wearable)
    val anyAccepted = responses.values.any { it == 204 }
    if (error.isNotBlank()) {
        put("url", when (error) {
            "TLS" -> InfluxFieldIssue.TLS
            "CONFIG" -> InfluxFieldIssue.ENDPOINT
            else -> InfluxFieldIssue.UNREACHABLE
        })
    }
    for ((field, code) in responses) {
        when {
            code == 204 || code <= 0 -> Unit
            code == 401 || code == 403 -> {
                put(field, InfluxFieldIssue.BUCKET_DENIED)
                if (!anyAccepted) {
                    put("org", InfluxFieldIssue.CHECK_ORG)
                    put("token", InfluxFieldIssue.CHECK_TOKEN)
                }
            }
            code == 400 || code == 404 -> {
                put(field, InfluxFieldIssue.CHECK_BUCKET)
                if (!anyAccepted) {
                    put("org", InfluxFieldIssue.CHECK_ORG)
                    if (code == 404 && !containsKey("url")) put("url", InfluxFieldIssue.ENDPOINT)
                }
            }
            code == 429 || code >= 500 -> {
                if (!containsKey("url")) put("url", InfluxFieldIssue.SERVER)
            }
            (code in 200..399) || code == 405 -> {
                if (!containsKey("url")) put("url", InfluxFieldIssue.ENDPOINT)
            }
            else -> put(field, InfluxFieldIssue.CHECK_BUCKET)
        }
    }
    if (isEmpty() && !responses.values.all { it == 204 }) put("url", InfluxFieldIssue.UNREACHABLE)
}
