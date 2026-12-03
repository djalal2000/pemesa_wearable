package com.bharathvishal.messagecommunicationusingwearabledatalayer

import org.junit.Assert.*
import org.junit.Test

class SessionHistorySelectionTest {
    private val reports = listOf("newest", "middle", "oldest", "unselected")

    @Test fun selectedReportsOnlyInHistoryOrder() {
        assertEquals(listOf("newest", "oldest"),
            exactReportSelection(reports, setOf("oldest", "newest")) { it })
    }

    @Test fun selectingOneOrAll() {
        assertEquals(listOf("middle"), exactReportSelection(reports, setOf("middle")) { it })
        assertEquals(reports, exactReportSelection(reports, reports.toSet()) { it })
    }

    @Test fun emptyOrStaleSelectionRejected() {
        assertNull(exactReportSelection(reports, emptySet()) { it })
        assertNull(exactReportSelection(reports, setOf("newest", "missing")) { it })
    }

    @Test fun duplicateIdsRejected() {
        assertNull(exactReportSelection(listOf("newest", "newest"), setOf("newest", "missing")) { it })
    }
}
