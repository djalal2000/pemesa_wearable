package com.bharathvishal.messagecommunicationusingwearabledatalayer

import org.junit.Assert.*
import org.junit.Test

// Exercise the same combined serializer used by the acquisition pipeline.
internal fun Data.activityBatchLines(): List<String> =
    buildString { appendActivityBatchLines(this) }.lines()

class DataProtocolTest {
    @Test fun noArtificialSteps() {
        assertFalse(Data(bpm = "80").toLineProtocolWearable().contains("steps,"))
        assertTrue(Data(steps = 0).toLineProtocolWearable().contains("steps=0"))
    }
    @Test fun initialFatigueZeroIsValid() {
        assertTrue(Data(fatigueLevel = "0").toLineProtocolWearable().contains("fatigue_level=0"))
        assertFalse(Data(fatigueLevel = "6").toLineProtocolWearable().contains("fatigue_level"))
    }
    @Test fun nonFiniteValuesAreOmitted() {
        assertTrue(Data(acceX = Float.NaN).activityBatchLines().none { it.startsWith("inertial_data,") })
        assertEquals("", Data(pressure = Float.POSITIVE_INFINITY, bpm = "NaN").toLineProtocolWearable())
        val inertial = Data(acceX = 1f, gyroX = Float.NaN).activityBatchLines().first()
        assertTrue(inertial.contains("acceX=1.0"))
        assertFalse(inertial.contains("gyroX"))
    }
    @Test fun labelsAndTimestampRemainPresent() {
        val data = Data(timestamp = "2026-01-01:12:00:00.000", person_id = "P01",
            label = "Bed bathing", acceX = 1f)
        val lines = data.activityBatchLines()
        val line = lines.single { it.startsWith("inertial_data,") }
        assertTrue(line.contains("person_id=P01,label=Bed\\ bathing"))
        assertTrue(line.endsWith(parseTimestampToMillis(data.timestamp).toString()))
        assertTrue(lines.single { it.startsWith("activity,") }.contains("dummy=1"))
    }
}
