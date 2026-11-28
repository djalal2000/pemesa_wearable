package com.bharathvishal.messagecommunicationusingwearabledatalayer

import org.junit.Assert.*
import org.junit.Test

class MagnetometerSelectionTest {
    @Test fun noSignalsAreEnabledByDefault() {
        assertTrue(DEFAULT_SENSOR_KEYS.isEmpty())
        assertEquals(11, SENSOR_KEYS.size)
        assertEquals(11, SENSOR_KEYS.toSet().size)
        assertTrue("magnetometer" in SENSOR_KEYS)
        assertTrue(validSensorConfiguration(DEFAULT_SENSOR_KEYS))
        assertFalse(validSensorSelection(DEFAULT_SENSOR_KEYS))
    }

    @Test fun magnetometerCanBeEnabledAloneOrWithExistingSensors() {
        assertTrue(validSensorSelection(setOf("magnetometer")))
        assertTrue(validSensorSelection(SENSOR_KEYS.toSet()))
        assertFalse(validSensorSelection(emptySet()))
        assertFalse(validSensorConfiguration(setOf("unknown")))
        assertFalse(validSensorSelection(setOf("unknown")))
        assertEquals(500, batchSizeFor(50, 10))
    }

    @Test fun enableAllRespectsKnownSensorAvailabilityAndIncludesManualFatigue() {
        assertEquals(SENSOR_KEYS.toSet(), allSelectableSensors(null))
        assertEquals(setOf("accelerometer", "magnetometer", "fatigue"),
            allSelectableSensors(setOf("accelerometer", "magnetometer", "unknown")))
        assertEquals(setOf("fatigue"), allSelectableSensors(emptySet()))
    }
}
