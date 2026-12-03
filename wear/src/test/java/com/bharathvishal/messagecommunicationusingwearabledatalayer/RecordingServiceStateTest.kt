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

    @Test fun quitOnlyWhenAcquisitionAndControlAreIdleAndStopVerified() {
        val idle = RecordingServiceState(false, false, false, 0)
        assertNull(quitBlock(idle, false, false))
        assertEquals(QuitBlock.ACTIVE, quitBlock(RecordingServiceState(true, true, false, 0), false, false))
        assertEquals(QuitBlock.ACTIVE, quitBlock(RecordingServiceState(false, false, true, 0), false, false))
        assertEquals(QuitBlock.PENDING, quitBlock(RecordingServiceState(false, false, false, 1), false, false))
        assertEquals(QuitBlock.CONTROL, quitBlock(idle, true, false))
        assertEquals(QuitBlock.VERIFY_STOP, quitBlock(idle, false, true))
    }

    @Test fun stoppedAcquisitionAndPendingWritesHaveDistinctNotifications() {
        assertEquals("Sending remaining data to InfluxDB",
            RecordingServiceState(false, false, false, 1).message)
        assertEquals("Ready for collection",
            RecordingServiceState(false, false, false, 0).message)
    }
}
