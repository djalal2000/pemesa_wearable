package com.bharathvishal.messagecommunicationusingwearabledatalayer

import org.junit.Assert.*
import org.junit.Test

class PresentationLanguageTest {
    @Test fun languageCodesAreStrictAndLegacyPingRemainsValid() {
        assertEquals("fr", languageFromConnectionPing("AppOpenWearable:fr"))
        assertEquals("en", languageFromConnectionPing("AppOpenWearable:en"))
        assertNull(languageFromConnectionPing("AppOpenWearable"))
        assertNull(languageFromConnectionPing("AppOpenWearable:de"))
        assertNull(languageFromConnectionPing("other:fr"))
        assertNull(validPresentationLanguage(""))
    }

    @Test fun onlyDisplayLabelsAreTranslated() {
        val label = "Unlabeled activity"
        assertEquals("Activité non annotée", displayActivityLabel(label, "fr"))
        assertEquals("Prendre la température", displayActivityLabel("Measure temperature", "fr"))
        assertEquals(label, displayActivityLabel(label, "en"))
        assertEquals("Custom activity", displayActivityLabel("Custom activity", "fr"))
        assertEquals("Unlabeled activity", label)
    }
}
