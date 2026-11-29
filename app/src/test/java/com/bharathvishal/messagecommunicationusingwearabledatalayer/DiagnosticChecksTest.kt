package com.bharathvishal.messagecommunicationusingwearabledatalayer

import org.junit.Assert.assertEquals
import org.junit.Test

class DiagnosticChecksTest {
    @Test fun batteryThresholds() {
        assertEquals(CheckLevel.UNKNOWN, batteryCheckLevel(-1))
        assertEquals(CheckLevel.ERROR, batteryCheckLevel(10))
        assertEquals(CheckLevel.WARNING, batteryCheckLevel(20))
        assertEquals(CheckLevel.OK, batteryCheckLevel(21))
    }
    @Test fun measuredSampling() {
        assertEquals(CheckLevel.UNKNOWN, samplingCheckLevel(50.0, Double.NaN))
        assertEquals(CheckLevel.OK, samplingCheckLevel(50.0, 48.0))
        assertEquals(CheckLevel.WARNING, samplingCheckLevel(50.0, 30.0))
    }
}
