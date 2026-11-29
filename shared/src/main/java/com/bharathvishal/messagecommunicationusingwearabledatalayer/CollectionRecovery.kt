package com.bharathvishal.messagecommunicationusingwearabledatalayer

internal const val COLLECTION_STATE_PATH = "/pemesa/collection-state-v1"

internal enum class RecoveryState { RUNNING, PAUSED, STOPPED }

internal data class RecoverySnapshot(
    val session: String, val watchId: String, val participant: String, val profession: String,
    val state: RecoveryState, val elapsedMs: Long, val activity: String,
    val fatigue: Int, val fatigueEnabled: Boolean
)

/** Never adopt a different participant, session or physical watch after a loss of transport. */
internal fun validRecoverySnapshot(snapshot: RecoverySnapshot, expectedSession: String,
                                   expectedWatch: String, participant: String, profession: String): Boolean =
    validConfigVersion(expectedSession) && validConfigVersion(expectedWatch) &&
        snapshot.session == expectedSession && snapshot.watchId == expectedWatch &&
        snapshot.participant == participant && snapshot.profession == profession &&
        snapshot.elapsedMs in 0L..Long.MAX_VALUE / 2 &&
        snapshot.activity.isNotBlank() && snapshot.fatigue in 0..5

internal fun canResumeAnnotations(state: RecoveryState, stopRequested: Boolean): Boolean =
    state != RecoveryState.STOPPED && !stopRequested
