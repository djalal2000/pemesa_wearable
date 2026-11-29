package com.bharathvishal.messagecommunicationusingwearabledatalayer

import org.junit.Assert.*
import org.junit.Test

class PhoneConnectionTest {
    @Test fun onlyAssociatedPhoneCounts() {
        assertFalse(associatedPhoneReachable(null, setOf("phone")))
        assertFalse(associatedPhoneReachable("phone", setOf("other")))
        assertTrue(associatedPhoneReachable("phone", setOf("phone", "other")))
    }

    @Test fun disconnectAndReconnectFollowReachability() {
        assertTrue(associatedPhoneReachable("phone", setOf("phone")))
        assertFalse(associatedPhoneReachable("phone", emptySet()))
        assertTrue(associatedPhoneReachable("phone", setOf("phone")))
    }
}
