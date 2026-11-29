package com.bharathvishal.messagecommunicationusingwearabledatalayer

import org.junit.Assert.assertEquals
import org.junit.Test

class InfluxProbeStatusTest {
    @Test fun bothBucketsMustSucceed() {
        assertEquals("OK", influxProbeStatus(204, 204))
        assertEquals("AUTH", influxProbeStatus(204, 401))
        assertEquals("AUTH", influxProbeStatus(403, 204))
        assertEquals("BUCKET", influxProbeStatus(204, 404))
        assertEquals("NETWORK", influxProbeStatus(204, 0))
        assertEquals("NETWORK", influxProbeStatus(0, 0))
    }
    @Test fun failureCategories() {
        assertEquals("SERVER", influxProbeStatus(429, 204))
        assertEquals("SERVER", influxProbeStatus(204, 503))
        assertEquals("TLS", influxProbeStatus(0, 0, "TLS"))
        assertEquals("DNS", influxProbeStatus(0, 0, "DNS"))
        assertEquals("NETWORK", influxProbeStatus(204, 204, "NETWORK"))
        assertEquals("CONFIG", influxProbeStatus(400, 204))
        assertEquals("CONFIG", influxProbeStatus(302, 204))
    }
}
