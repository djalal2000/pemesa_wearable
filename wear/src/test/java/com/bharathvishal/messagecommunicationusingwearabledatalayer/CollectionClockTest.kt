package com.bharathvishal.messagecommunicationusingwearabledatalayer

import org.junit.Assert.assertEquals
import org.junit.Test

class CollectionClockTest {
    @Test fun ringCompletesOneTurnPerHour() {
        assertEquals(0f, hourlyClockSweep(0), 0.001f)
        assertEquals(90f, hourlyClockSweep(900), 0.001f)
        assertEquals(180f, hourlyClockSweep(1800), 0.001f)
        assertEquals(270f, hourlyClockSweep(2700), 0.001f)
        assertEquals(360f, hourlyClockSweep(3600), 0.001f)
        assertEquals(0.1f, hourlyClockSweep(3601), 0.001f)
        assertEquals(60f, hourlyClockSweep(4200), 0.001f)
        assertEquals(360f, hourlyClockSweep(7200), 0.001f)
    }

    @Test fun excludesPausesAndResumesWithoutReset() {
        val clock = CollectionClock()
        clock.start(1000)
        assertEquals(4000L, clock.elapsed(5000))
        clock.pause(5000)
        assertEquals(4000L, clock.elapsed(15000))
        clock.resume(15000)
        assertEquals(6000L, clock.elapsed(17000))
        clock.pause(17000)
        assertEquals(6000L, clock.elapsed(20000))
    }

    @Test fun newSessionResetsAndRepeatedCommandsAreIdempotent() {
        val clock = CollectionClock()
        assertEquals(0L, clock.elapsed(1000))
        clock.start(1000)
        clock.resume(2000)
        clock.pause(3000)
        clock.pause(4000)
        assertEquals(2000L, clock.elapsed(5000))
        clock.start(6000)
        assertEquals(0L, clock.elapsed(6000))
        assertEquals(1000L, clock.elapsed(7000))
    }
}
