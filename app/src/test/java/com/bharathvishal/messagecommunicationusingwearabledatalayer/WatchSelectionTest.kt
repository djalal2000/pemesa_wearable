package com.bharathvishal.messagecommunicationusingwearabledatalayer

import org.junit.Assert.*
import org.junit.Test
class WatchSelectionTest {
    @Test fun noFallbackToAnotherWatch() {
        assertNull(selectedReachableNode("A", null, listOf("B")))
        assertNull(selectedReachableNode(null, null, listOf("A")))
        assertEquals("A", selectedReachableNode("A", null, listOf("B", "A")))
    }
    @Test fun automaticSelectionOnlyWhenUnambiguous() {
        assertEquals("A", detectedSelection(null, null, listOf("A")))
        assertNull(detectedSelection(null, null, listOf("A", "B")))
        assertEquals("B", detectedSelection("B", null, listOf("A", "B")))
        assertEquals("A", detectedSelection("A", "A", listOf("B")))
    }
    @Test fun selectedWatchSurvivesDisconnectionAndOtherWatchDiscovery() {
        assertEquals("A", detectedSelection("A", null, emptyList()))
        assertEquals("A", detectedSelection("A", null, listOf("B")))
        assertEquals("A", detectedSelection("A", null, listOf("A")))
        assertNull(selectedReachableNode("A", null, emptyList()))
    }

    @Test fun remembersSelectedIdentityWithoutClaimingReachability() {
        val a = RegisteredWatch("A", "id-a", "Watch A", 1L)
        val b = RegisteredWatch("B", "id-b", "Watch B", 2L)
        assertEquals(listOf(a), rememberedWatches(listOf(a, b), emptyList(), "A", null))
        assertEquals(listOf(b, a), rememberedWatches(listOf(a), listOf(b), "A", null))
        val replaced = a.copy(id = "new-id")
        assertEquals(listOf(replaced), rememberedWatches(listOf(a), listOf(replaced), "A", null))
        assertEquals(listOf(a), rememberedWatches(listOf(a), listOf(replaced), "A", "A"))
    }

    @Test fun pinnedSessionAlwaysWins() {
        assertEquals("A", selectedReachableNode("B", "A", listOf("A", "B")))
        assertNull(selectedReachableNode("B", "A", listOf("B")))
    }
}
