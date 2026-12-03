package com.bharathvishal.messagecommunicationusingwearabledatalayer

import org.junit.Assert.*
import org.junit.Test

class InfluxFieldIssuesTest {
    @Test fun invalidLocalFields() {
        assertEquals(setOf("url", "org", "activity", "wearable", "token"),
            influxDraftIssues("http://example.org", "", "same", "same", false).keys)
        assertTrue(influxDraftIssues("https://example.org", "org", "a", "w", true).isEmpty())
    }

    @Test fun singleBucketErrorDoesNotBlameSharedCredentials() {
        assertEquals(mapOf("wearable" to InfluxFieldIssue.CHECK_BUCKET), influxFieldIssues(204, 404, ""))
        assertEquals(mapOf("activity" to InfluxFieldIssue.BUCKET_DENIED), influxFieldIssues(403, 204, ""))
    }

    @Test fun ambiguousAuthenticationShowsAllSuspects() {
        val issues = influxFieldIssues(401, 403, "")
        assertEquals(InfluxFieldIssue.CHECK_TOKEN, issues["token"])
        assertEquals(InfluxFieldIssue.CHECK_ORG, issues["org"])
        assertEquals(InfluxFieldIssue.BUCKET_DENIED, issues["activity"])
        assertEquals(InfluxFieldIssue.BUCKET_DENIED, issues["wearable"])
        assertFalse(issues.containsKey("url"))
    }

    @Test fun networkAndEndpointErrorsUnderUrl() {
        assertEquals(mapOf("url" to InfluxFieldIssue.UNREACHABLE), influxFieldIssues(0, 0, "DNS"))
        assertEquals(mapOf("url" to InfluxFieldIssue.TLS), influxFieldIssues(0, 0, "TLS"))
        assertEquals(mapOf("url" to InfluxFieldIssue.ENDPOINT), influxFieldIssues(200, 200, ""))
        assertTrue(influxFieldIssues(204, 204, "").isEmpty())
    }
}
