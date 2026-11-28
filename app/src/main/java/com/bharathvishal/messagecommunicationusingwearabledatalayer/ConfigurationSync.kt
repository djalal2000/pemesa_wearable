package com.bharathvishal.messagecommunicationusingwearabledatalayer

import android.content.Context
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.MessageClient
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.TimeUnit

internal data class PhoneConfigurationView(
    val result: String = "UNVERIFIED", val watchName: String = "", val version: String = "",
    val hz: Int = 0, val interval: Int = 0, val sensors: Set<String> = emptySet(),
    val custom: Boolean = false, val url: String = "", val org: String = "",
    val activity: String = "", val wearable: String = "", val tokenConfigured: Boolean = false,
    val checkedAt: Long = 0L
)

internal class ConfigSnapshot(val version: String, val hash: String, val payload: String) {
    fun startEnvelope(session: String): JSONObject = JSONObject().put("session", session)
        .put("version", version).put("hash", hash)
}
internal enum class ConfigSyncResult { CONFIRMED, OFFLINE, BUSY, ERROR, CHANGED }

/** Synchronizes the phone configuration with the selected watch. */
internal object ConfigurationSync {
    private val mutex = Mutex()
    private suspend fun exchange(context: Context, node: String, watchId: String, body: JSONObject): JSONObject? {
        val id = UUID.randomUUID().toString()
        body.put("id", id)
        val result = CompletableDeferred<JSONObject>()
        val client = Wearable.getMessageClient(context)
        val listener = MessageClient.OnMessageReceivedListener { event ->
            if (event.sourceNodeId == node && event.path == CONFIG_PATH) {
                runCatching { JSONObject(String(event.data, Charsets.UTF_8)) }.getOrNull()
                    ?.takeIf { it.optString("id") == id && it.optString("watchId") == watchId }
                    ?.let { result.complete(it) }
            }
        }
        try {
            Tasks.await(client.addListener(listener), 3, TimeUnit.SECONDS)
            Tasks.await(client.sendMessage(node, CONFIG_PATH, body.toString().toByteArray(Charsets.UTF_8)), 3, TimeUnit.SECONDS)
            return withTimeoutOrNull(5000L) { result.await() }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { return null }
        finally { result.cancel(); client.removeListener(listener) }
    }

    /** Only explicit Save buttons call this function. Start never transfers configuration. */
    suspend fun saveAndConfirm(context: Context): ConfigSyncResult =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val registry = WatchRegistry(context)
                if (registry.pinned != null) return@withLock ConfigSyncResult.BUSY
                val prefs = CollectionPreferences(context)
                if (!prefs.clearConfirmation()) return@withLock ConfigSyncResult.ERROR
                discoverWatches(context)
                val node = registry.target ?: return@withLock ConfigSyncResult.OFFLINE
                if (registry.pinned != null) return@withLock ConfigSyncResult.BUSY
                val watch = registry.list().firstOrNull { it.node == node } ?: return@withLock ConfigSyncResult.OFFLINE
                if (!prefs.serverConfigured) return@withLock ConfigSyncResult.ERROR
                val snapshot = try { prefs.configuration() } catch (_: Exception) { return@withLock ConfigSyncResult.ERROR }
                val reachable = try {
                    Tasks.await(Wearable.getNodeClient(context).connectedNodes, 3, TimeUnit.SECONDS).any { it.id == node }
                } catch (_: Exception) { false }
                if (!reachable) return@withLock ConfigSyncResult.OFFLINE
                val status = exchange(context, node, watch.id, JSONObject().put("action", "status"))
                    ?: return@withLock ConfigSyncResult.OFFLINE
                if (status.optString("result") != "OK") return@withLock if (status.optString("result") == "BUSY") ConfigSyncResult.BUSY else ConfigSyncResult.ERROR
                val oldVersion = status.optString("version")
                val oldHash = status.optString("hash")
                if (prefs.version() != snapshot.version || registry.target != node) return@withLock ConfigSyncResult.CHANGED
                fun recordReceipt(): ConfigSyncResult {
                    if (registry.pinned != null || registry.target != node ||
                        registry.list().none { it.node == node && it.id == watch.id } ||
                        prefs.version() != snapshot.version) return ConfigSyncResult.CHANGED
                    return if (prefs.recordConfirmation(watch.id, snapshot.version)) ConfigSyncResult.CONFIRMED
                    else ConfigSyncResult.ERROR
                }
                if (configMatches(snapshot.version, snapshot.hash, oldVersion, oldHash)) return@withLock recordReceipt()
                if (registry.pinned != null) return@withLock ConfigSyncResult.BUSY
                val reply = exchange(context, node, watch.id, JSONObject().put("action", "save")
                    .put("version", snapshot.version).put("hash", snapshot.hash).put("payload", snapshot.payload)
                    .put("expectedVersion", oldVersion).put("expectedHash", oldHash))
                    ?: return@withLock ConfigSyncResult.OFFLINE
                if (reply.optString("result") == "BUSY") return@withLock ConfigSyncResult.BUSY
                if (reply.optString("result") != "OK" ||
                    !configMatches(snapshot.version, snapshot.hash, reply.optString("version"), reply.optString("hash"))) return@withLock ConfigSyncResult.ERROR
                recordReceipt()
            }
        }

    /** Local receipt only: opening settings must not confirm or send configuration. */
    suspend fun inspectLocal(context: Context): PhoneConfigurationView = withContext(Dispatchers.IO) {
        mutex.withLock {
            val prefs = CollectionPreferences(context)
            val snapshot = runCatching { prefs.configuration() }.getOrNull()
            val registry = WatchRegistry(context)
            val node = registry.target
            val watch = registry.list().firstOrNull { it.node == node }
            val payload = snapshot?.let { JSONObject(it.payload) }
            val server = payload?.optJSONObject("server")
            val array = payload?.optJSONArray("sensors")
            val sensors = array?.let { a -> (0 until a.length()).map { a.getString(it) }.toSet() } ?: prefs.sensors
            val local = PhoneConfigurationView(
                watchName = watch?.name ?: "", version = snapshot?.version ?: "",
                hz = payload?.getInt("hz") ?: prefs.hz, interval = payload?.getInt("interval") ?: prefs.interval,
                sensors = sensors, custom = payload?.has("server") ?: prefs.custom,
                url = server?.optString("url") ?: prefs.url, org = server?.optString("org") ?: prefs.organization,
                activity = server?.optString("activity") ?: prefs.activity,
                wearable = server?.optString("wearable") ?: prefs.wearable,
                tokenConfigured = server?.optString("token")?.isNotBlank() == true
            )
            if (snapshot == null) return@withLock local.copy(result = "ERROR")
            if (node == null || watch == null) return@withLock local.copy(result = "NO_WATCH")
            val at = prefs.confirmedAt(watch.id, snapshot.version)
            if (registry.target != node || prefs.version() != snapshot.version)
                return@withLock local.copy(result = "CHANGED")
            local.copy(result = if (at > 0L) "CONFIRMED" else "UNVERIFIED", checkedAt = at)
        }
    }

    /** A local gate for Start; the watch independently checks version and digest before acquiring. */
    fun confirmedForStart(context: Context, node: String?, snapshot: ConfigSnapshot): Boolean {
        val registry = WatchRegistry(context)
        if (node == null || registry.pinned != node || registry.target != node) return false
        val watch = registry.list().firstOrNull { it.node == node } ?: return false
        return CollectionPreferences(context).confirmedAt(watch.id, snapshot.version) > 0L
    }

    fun message(result: ConfigSyncResult, french: Boolean): String = when (result) {
        ConfigSyncResult.CONFIRMED -> if (french) "Enregistré et confirmé par la montre." else "Saved and confirmed by the watch."
        ConfigSyncResult.OFFLINE -> if (french) "Enregistré sur le téléphone. Synchronisation en attente de la montre." else "Saved on phone. Waiting for the watch."
        ConfigSyncResult.BUSY -> if (french) "Enregistré. Synchronisation en attente de la fin de la collecte." else "Saved. Waiting for the watch to be idle."
        ConfigSyncResult.ERROR -> if (french) "Enregistré sur le téléphone. Synchronisation non confirmée." else "Saved on phone. Synchronization not confirmed."
        ConfigSyncResult.CHANGED -> if (french) "Configuration modifiée. Nouvelle synchronisation nécessaire." else "Configuration changed. Synchronization required."
    }
}
