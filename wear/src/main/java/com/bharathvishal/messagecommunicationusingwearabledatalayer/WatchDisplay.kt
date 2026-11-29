package com.bharathvishal.messagecommunicationusingwearabledatalayer

/** Presentation-only snapshot; never changes the acquisition or transmission settings. */
internal data class WatchDisplay(
    val connection: String,
    val connected: Boolean? = null,
    val participant: String? = null,
    val profession: String? = null,
    val activity: String? = null,
    val bpm: String? = null,
    val steps: String? = null,
    val lux: String? = null,
    val fatigue: String? = null
)
