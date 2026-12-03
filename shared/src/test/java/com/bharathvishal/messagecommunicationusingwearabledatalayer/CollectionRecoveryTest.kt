package com.bharathvishal.messagecommunicationusingwearabledatalayer

import org.junit.Assert.*
import org.junit.Test

class CollectionRecoveryTest {
    private val session = "00000000-0000-4000-8000-000000000001"
    private val watch = "00000000-0000-4000-8000-000000000002"
    private val snapshot = RecoverySnapshot(session, watch, "P001", "RN",
        RecoveryState.RUNNING, 123456L, "Bed bathing", 3, true)
    private fun valid(value: RecoverySnapshot) =
        validRecoverySnapshot(value, session, watch, "P001", "RN")

    @Test fun acceptsSameRunningOrPausedSession() {
        assertTrue(valid(snapshot))
        assertTrue(valid(snapshot.copy(state = RecoveryState.PAUSED)))
        assertTrue(valid(snapshot.copy(state = RecoveryState.STOPPED)))
        assertTrue(canResumeAnnotations(RecoveryState.RUNNING, false))
        assertTrue(canResumeAnnotations(RecoveryState.PAUSED, false))
        assertFalse(canResumeAnnotations(RecoveryState.STOPPED, false))
    }

    @Test fun rejectsOtherSessionWatchParticipantAndInvalidValues() {
        assertFalse(valid(snapshot.copy(session = watch)))
        assertFalse(valid(snapshot.copy(watchId = session)))
        assertFalse(valid(snapshot.copy(participant = "P002")))
        assertFalse(valid(snapshot.copy(profession = "AS")))
        assertFalse(valid(snapshot.copy(elapsedMs = -1L)))
        assertFalse(valid(snapshot.copy(fatigue = 6)))
        assertFalse(valid(snapshot.copy(activity = "")))
    }

    @Test fun requestedStopRetainsPriority() {
        assertFalse(canResumeAnnotations(RecoveryState.RUNNING, true))
        assertFalse(canResumeAnnotations(RecoveryState.PAUSED, true))
    }
}
