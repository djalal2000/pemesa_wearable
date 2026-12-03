package com.bharathvishal.messagecommunicationusingwearabledatalayer

import org.junit.Assert.*
import org.junit.Test

class RecordingButtonsTest {
    @Test fun stopIsDisabledUntilConfirmedStart() {
        assertFalse(stopAvailable(false, false, false, false))
        assertFalse(stopAvailable(false, false, true, false))
        assertTrue(stopAvailable(true, false, false, false))
        assertFalse(stopAvailable(true, false, false, true))
    }
    @Test fun uncertainStartRetainsSafetyStop() {
        assertTrue(stopAvailable(false, true, false, false))
        assertFalse(startAvailable(true, false, true, false))
        assertFalse(commandNeedsRecovery("Action: Start", "START_NOT_STARTED"))
        assertTrue(commandNeedsRecovery("Action: Start", "UNKNOWN"))
        assertTrue(validCommandAck("watch", "watch", "START_NOT_STARTED"))
    }
    @Test fun startRequiresConnectedIdleState() {
        assertTrue(startAvailable(true, false, false, false))
        assertFalse(startAvailable(false, false, false, false))
        assertFalse(startAvailable(true, true, false, false))
        assertFalse(startAvailable(true, false, false, true))
    }
}
