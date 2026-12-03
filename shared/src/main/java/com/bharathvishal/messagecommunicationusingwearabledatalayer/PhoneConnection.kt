package com.bharathvishal.messagecommunicationusingwearabledatalayer

internal const val PEMESA_PHONE_CAPABILITY = "pemesa_phone_v1"

/** Only the associated phone counts, not other reachable devices. */
internal fun associatedPhoneReachable(owner: String?, reachablePhones: Set<String>): Boolean =
    !owner.isNullOrBlank() && owner in reachablePhones
