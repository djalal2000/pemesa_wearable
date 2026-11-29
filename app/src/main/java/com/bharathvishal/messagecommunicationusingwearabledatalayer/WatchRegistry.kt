package com.bharathvishal.messagecommunicationusingwearabledatalayer

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

internal data class RegisteredWatch(val node: String, val id: String, val name: String, val lastSeen: Long)

internal fun selectedReachableNode(selected: String?, pinned: String?, reachable: Collection<String>): String? =
    (pinned ?: selected)?.takeIf { it in reachable }

/** Keep the selected watch across transport loss; auto-select only on first discovery. */
internal fun detectedSelection(selected: String?, pinned: String?, ready: Collection<String>): String? =
    if (pinned != null) selected else selected ?: ready.singleOrNull()

/** Remember the selected/pinned identity offline without marking it as reachable. */
internal fun rememberedWatches(old: List<RegisteredWatch>, detected: List<RegisteredWatch>,
                               selected: String?, pinned: String?): List<RegisteredWatch> {
    val retained = detected.distinctBy { it.node }.filterNot { item ->
        item.node == pinned && old.any { it.node == pinned && it.id != item.id }
    }.toMutableList()
    for (node in listOfNotNull(selected, pinned).distinct()) {
        if (retained.none { it.node == node }) old.firstOrNull { it.node == node }?.let(retained::add)
    }
    return retained
}

/** Configuration only. A pending or uncertain Start pins its destination across activity recreation. */
internal class WatchRegistry(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("pemesa_watches_v1", Context.MODE_PRIVATE)
    companion object { private val lock = Any() }
    val selected: String? get() = prefs.getString("selected", null)
    val pinned: String? get() = prefs.getString("pinned", null)
    val pinnedSession: String? get() = prefs.getString("pinned_session", null)
    val stopRequested: Boolean get() = prefs.getBoolean("pinned_stop_requested", false)
    val target: String? get() = pinned ?: selected
    fun list(): List<RegisteredWatch> = synchronized(lock) {
        val array = runCatching { JSONArray(prefs.getString("watches", "[]")) }.getOrElse { JSONArray() }
        (0 until array.length()).mapNotNull { index ->
            runCatching {
                val obj = array.getJSONObject(index)
                RegisteredWatch(obj.getString("node"), obj.getString("id"), obj.getString("name"), obj.optLong("seen"))
            }.getOrNull()
        }
    }
    private fun encoded(items: List<RegisteredWatch>): String = JSONArray().apply {
        items.forEach { put(JSONObject().put("node", it.node).put("id", it.id).put("name", it.name).put("seen", it.lastSeen)) }
    }.toString()
    fun updateDetected(detected: List<RegisteredWatch>) = synchronized(lock) {
        val old = list()
        val pin = pinned
        val choice = detectedSelection(selected, pin, detected.map { it.node }.distinct())
        val next = rememberedWatches(old, detected, choice, pin)
        val editor = prefs.edit().putString("watches", encoded(next))
        if (choice == null) editor.remove("selected") else editor.putString("selected", choice)
        editor.commit()
    }
    fun select(node: String): Boolean = synchronized(lock) {
        pinned == null && list().any { it.node == node } && prefs.edit().putString("selected", node).commit()
    }
    fun seen(node: String) = synchronized(lock) {
        val items = list()
        if (items.any { it.node == node }) prefs.edit().putString("watches", encoded(items.map {
            if (it.node == node) it.copy(lastSeen = System.currentTimeMillis()) else it
        })).apply()
    }
    fun pin(node: String, session: String? = null): Boolean = synchronized(lock) {
        if (selected != node || pinned != null || (session != null && !validConfigVersion(session))) return false
        prefs.edit().putString("pinned", node).putString("pinned_session", session)
            .remove("pinned_stop_requested").commit()
    }
    fun rememberStopRequest() = synchronized(lock) {
        if (pinned != null) prefs.edit().putBoolean("pinned_stop_requested", true).apply()
    }
    fun release(node: String): Boolean = synchronized(lock) {
        if (pinned == null) return true
        pinned == node && prefs.edit().remove("pinned").remove("pinned_session").remove("pinned_stop_requested").commit()
    }
}
