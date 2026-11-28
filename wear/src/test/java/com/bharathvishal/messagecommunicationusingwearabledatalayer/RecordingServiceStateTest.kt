package com.bharathvishal.messagecommunicationusingwearabledatalayer

import org.junit.Assert.*
import org.junit.Test

class RecordingServiceStateTest {
    @Test fun protectsRunningPausedStartingAndDrainingSessions() {
        assertTrue(RecordingServiceState(true, false, false, 0).needsProtection)
        assertTrue(RecordingServiceState(true, true, false, 0).needsProtection)
        assertTrue(RecordingServiceState(false, false, true, 0).needsProtection)
        assertTrue(RecordingServiceState(false, false, false, 1).needsProtection)
        assertFalse(RecordingServiceState(false, false, false, 0).needsProtection)
    }

    @Test fun stoppedAcquisitionAndPendingWritesHaveDistinctNotifications() {
        assertEquals("Sending remaining data to InfluxDB",
            RecordingServiceState(false, false, false, 1).message)
        assertEquals("Ready for collection",
            RecordingServiceState(false, false, false, 0).message)
    }
}
