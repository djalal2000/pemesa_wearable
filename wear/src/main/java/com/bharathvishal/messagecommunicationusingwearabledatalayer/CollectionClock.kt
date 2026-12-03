package com.bharathvishal.messagecommunicationusingwearabledatalayer

/** Monotonic elapsed collection time, excluding pauses. Access under recordingLock. */
internal class CollectionClock {
    private var accrued = 0L
    private var runningSince: Long? = null

    fun start(now: Long) {
        accrued = 0L
        runningSince = now
    }

    fun pause(now: Long) {
        accrued = elapsed(now)
        runningSince = null
    }

    fun resume(now: Long) {
        if (runningSince == null) runningSince = now
    }

    fun elapsed(now: Long): Long = accrued + (runningSince?.let { (now - it).coerceAtLeast(0L) } ?: 0L)
}

internal data class CollectionClockSnapshot(val state: CollectionDisplayState, val seconds: Long)

/** A full turn is one active hour; exact hour boundaries show a complete ring. */
internal fun hourlyClockSweep(seconds: Long): Float {
    val elapsed = seconds.coerceAtLeast(0L)
    val remainder = elapsed % 3600L
    return if (elapsed > 0L && remainder == 0L) 360f else remainder / 10f
}
