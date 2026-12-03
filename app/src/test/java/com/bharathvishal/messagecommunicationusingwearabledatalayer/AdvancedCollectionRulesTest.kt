package com.bharathvishal.messagecommunicationusingwearabledatalayer

import org.junit.Assert.*
import org.junit.Test

class AdvancedCollectionRulesTest {
    @Test fun originalDefaultsStayUnchanged() {
        assertEquals(500, batchSizeFor(50, 10))
        assertEquals(125, batchSizeFor(25, 5))
        assertEquals(2000, batchSizeFor(100, 20))
        assertFalse(validAcquisition(0, 10))
        assertFalse(validAcquisition(100, 60))
    }
    @Test fun diagnosesAuthorizationAndNetworkErrors() {
        assertEquals("OK", influxProbeStatus(204, 204))
        assertEquals("AUTH", influxProbeStatus(204, 401))
        assertEquals("AUTH", influxProbeStatus(204, 403))
        assertEquals("BUCKET", influxProbeStatus(204, 404))
        assertEquals("SERVER", influxProbeStatus(204, 429))
        assertEquals("SERVER", influxProbeStatus(204, 503))
        assertEquals("NETWORK", influxProbeStatus(204, 0))
        assertEquals("ENDPOINT", influxProbeStatus(204, 200))
    }
}
