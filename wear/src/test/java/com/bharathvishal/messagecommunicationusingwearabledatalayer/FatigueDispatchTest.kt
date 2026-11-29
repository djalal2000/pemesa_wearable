package com.bharathvishal.messagecommunicationusingwearabledatalayer

import org.junit.Assert.*
import org.junit.Test

class FatigueDispatchTest {
    @Test fun fatigueFlushesEvenWhenBatchIsNotFull() {
        assertTrue(flushWearableImmediately(false, true))
        assertTrue(flushWearableImmediately(true, true))
    }

    @Test fun otherSensorsKeepNormalBatching() {
        assertFalse(flushWearableImmediately(false, false))
        assertTrue(flushWearableImmediately(true, false))
    }

    @Test fun immediateFlushPreservesBufferedOrder() {
        val batch = WearableBatch<String>()
        batch.add("heart")
        batch.add("fatigue")
        assertEquals(listOf("heart", "fatigue"), batch.drain())
        assertEquals(0, batch.size)
    }
}
