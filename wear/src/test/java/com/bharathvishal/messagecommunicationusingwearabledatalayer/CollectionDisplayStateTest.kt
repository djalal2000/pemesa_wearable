package com.bharathvishal.messagecommunicationusingwearabledatalayer

import org.junit.Assert.assertEquals
import org.junit.Test

class CollectionDisplayStateTest {
    @Test fun reflectsStartPauseResumeStop() {
        assertEquals(CollectionDisplayState.READY, collectionDisplayState(false, false, false, false))
        assertEquals(CollectionDisplayState.STARTING, collectionDisplayState(false, false, true, false))
        assertEquals(CollectionDisplayState.RUNNING, collectionDisplayState(true, false, true, false))
        assertEquals(CollectionDisplayState.PAUSED, collectionDisplayState(true, true, false, false))
        assertEquals(CollectionDisplayState.RUNNING, collectionDisplayState(true, false, false, false))
        assertEquals(CollectionDisplayState.STOPPED, collectionDisplayState(false, false, false, true))
    }
}
