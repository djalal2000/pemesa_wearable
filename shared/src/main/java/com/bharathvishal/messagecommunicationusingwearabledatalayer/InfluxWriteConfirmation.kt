package com.bharathvishal.messagecommunicationusingwearabledatalayer

/** A write is confirmed only by the InfluxDB v2 write endpoint's success response. */
internal fun influxWriteAccepted(httpCode: Int): Boolean = httpCode == 204
