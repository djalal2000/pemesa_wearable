package com.bharathvishal.messagecommunicationusingwearabledatalayer

internal fun validCommandAck(expectedNode: String, sourceNode: String, result: String): Boolean =
    expectedNode == sourceNode && result in setOf("OK", "REJECTED", "UNKNOWN", "START_NOT_STARTED")

internal fun validInfluxStatus(status: InfluxWriteStatus): Boolean {
    val states = setOf("NONE", "OK", "ERROR", "RETRYING")
    return status.activity in states && status.wearable in states &&
        status.pending >= 0 && status.failures >= 0 && status.lastAcceptedAgeMs >= -1L
}

internal enum class InfluxDisplayState { UNAVAILABLE, FAILED, RETRYING, PREVIOUS_FAILURES, OK, PENDING, NO_WRITES }

internal fun influxDisplayState(status: InfluxWriteStatus?): InfluxDisplayState = when {
    status == null -> InfluxDisplayState.UNAVAILABLE
    status.activity == "ERROR" || status.wearable == "ERROR" -> InfluxDisplayState.FAILED
    status.activity == "RETRYING" || status.wearable == "RETRYING" -> InfluxDisplayState.RETRYING
    status.failures > 0 && (status.activity == "OK" || status.wearable == "OK") -> InfluxDisplayState.PREVIOUS_FAILURES
    status.activity == "OK" && status.wearable == "OK" -> InfluxDisplayState.OK
    status.pending > 0 || status.activity == "OK" || status.wearable == "OK" -> InfluxDisplayState.PENDING
    status.failures > 0 -> InfluxDisplayState.PREVIOUS_FAILURES
    else -> InfluxDisplayState.NO_WRITES
}

internal fun lastConfirmationSeconds(status: InfluxWriteStatus): Long? =
    status.lastAcceptedAgeMs.takeIf { it >= 0L }?.div(1000L)

/** Reject stale push/poll snapshots; a correlated poll establishes the watch process stream. */
internal class InfluxStatusOrder {
    private var node = ""
    private var stream = ""
    private var revision = -1L
    @Synchronized fun accept(source: String, process: String, next: Long, solicited: Boolean): Boolean {
        // Older watch releases do not publish spontaneous events or sequence information.
        if (process.isEmpty() && next == -1L) return solicited && (node != source || stream.isEmpty())
        if (!validConfigVersion(process) || next <= 0L) return false
        if (node != source || stream != process) {
            if (!solicited) return false
            node = source
            stream = process
            revision = -1L
        }
        if (next <= revision) return false
        revision = next
        return true
    }
    @Synchronized fun clear() { node = ""; stream = ""; revision = -1L }
}

internal enum class InfluxAlert { NONE, RETRYING, LOST, RECOVERED }

/** Unknown status is not recovery. Neither bucket may still be retrying or failed. */
internal class InfluxAlertTracker {
    private var problem = InfluxAlert.NONE
    fun update(status: InfluxWriteStatus?): InfluxAlert {
        if (status == null) return InfluxAlert.NONE
        val next = when {
            status.activity == "ERROR" || status.wearable == "ERROR" -> InfluxAlert.LOST
            status.activity == "RETRYING" || status.wearable == "RETRYING" -> InfluxAlert.RETRYING
            else -> InfluxAlert.NONE
        }
        if (next != InfluxAlert.NONE) {
            if (problem == next) return InfluxAlert.NONE
            problem = next
            return next
        }
        if (problem != InfluxAlert.NONE && (status.activity == "OK" || status.wearable == "OK")) {
            problem = InfluxAlert.NONE
            return InfluxAlert.RECOVERED
        }
        return InfluxAlert.NONE
    }
}
