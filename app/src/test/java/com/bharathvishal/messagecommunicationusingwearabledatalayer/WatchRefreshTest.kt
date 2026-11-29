package com.bharathvishal.messagecommunicationusingwearabledatalayer

import org.junit.Assert.assertEquals
import org.junit.Test

class WatchRefreshTest {
    private val version = "00000000-0000-0000-0000-000000000001"
    private val hash = configDigest("settings")

    @Test fun matchingConfirmedRevision() {
        assertEquals(WatchRefreshResult.MATCHED, watchRefreshResult(version, hash, version, hash, true))
    }
    @Test fun refreshCannotConfirmUnsavedSections() {
        assertEquals(WatchRefreshResult.UNCONFIRMED, watchRefreshResult(version, hash, version, hash, false))
    }
    @Test fun mismatchedOrMissingWatchRevision() {
        assertEquals(WatchRefreshResult.MISMATCH, watchRefreshResult(version, hash, version, configDigest("other"), true))
        assertEquals(WatchRefreshResult.MISMATCH, watchRefreshResult(version, hash, "", "", true))
    }
}
