package com.bharathvishal.messagecommunicationusingwearabledatalayer

import java.net.URI

internal val SENSOR_KEYS = listOf("accelerometer", "gyroscope", "gravity", "linear", "rotation",
    "heart", "steps", "light", "pressure", "fatigue", "magnetometer")
internal val DEFAULT_SENSOR_KEYS: Set<String> = emptySet()

// An empty configuration can be saved; a recording still requires at least one signal.
internal fun validSensorConfiguration(keys: Set<String>): Boolean = keys.all { it in SENSOR_KEYS }

internal fun allSelectableSensors(available: Set<String>?): Set<String> =
    SENSOR_KEYS.filter { available == null || it in available || it == "fatigue" }.toSet()

internal fun validServerUrl(value: String): Boolean = runCatching {
    val uri = URI(value)
    uri.scheme.equals("https", true) && !uri.host.isNullOrBlank() &&
        uri.userInfo == null && uri.query == null && uri.fragment == null &&
        (uri.port == -1 || uri.port in 1..65535)
}.getOrDefault(false)

internal fun validSensorSelection(keys: Set<String>): Boolean =
    keys.isNotEmpty() && validSensorConfiguration(keys)

internal fun validAcquisition(hz: Int, interval: Int): Boolean =
    hz in setOf(25, 50, 100) && interval in setOf(5, 10, 20) && hz * interval <= 2000

internal fun batchSizeFor(hz: Int, interval: Int): Int {
    require(validAcquisition(hz, interval))
    return hz * interval
}
