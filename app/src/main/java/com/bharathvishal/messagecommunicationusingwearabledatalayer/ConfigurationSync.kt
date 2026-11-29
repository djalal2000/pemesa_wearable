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
internal enum class ConfigSyncResult {
    CONFIRMED, OFFLINE, NO_SELECTED_WATCH, NO_SERVER, PHONE_CONFIG_ERROR, BUSY,
    TIMEOUT, WATCH_VERSION, INVALID_PAYLOAD, INVALID_DIGEST, STORAGE_ERROR,
    CONFLICT, ACK_MISMATCH, PHONE_STORAGE_ERROR, CHANGED,
    INFLUX_AUTH, INFLUX_BUCKET, INFLUX_SERVER, INFLUX_NETWORK, INFLUX_TLS, INFLUX_CONFIG, INFLUX_ENDPOINT, INFLUX_DNS
}

internal enum class WatchRefreshResult { MATCHED, MISMATCH, UNCONFIRMED, UNAVAILABLE, BUSY, UPDATE_REQUIRED }

internal fun watchRefreshResult(expectedVersion: String, expectedHash: String,
                                actualVersion: String, actualHash: String, allConfirmed: Boolean): WatchRefreshResult =
    if (!configMatches(expectedVersion, expectedHash, actualVersion, actualHash)) WatchRefreshResult.MISMATCH
    else if (allConfirmed) WatchRefreshResult.MATCHED else WatchRefreshResult.UNCONFIRMED

/** Synchronizes the phone configuration with the selected watch. */
internal object ConfigurationSync {
    private val mutex = Mutex()
    private suspend fun exchange(context: Context, node: String, watchId: String, body: JSONObject, timeoutMs: Long = 12000L): JSONObject? {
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
            Tasks.await(client.addListener(listener), 5, TimeUnit.SECONDS)
            Tasks.await(client.sendMessage(node, CONFIG_PATH, body.toString().toByteArray(Charsets.UTF_8)), 5, TimeUnit.SECONDS)
            return withTimeoutOrNull(timeoutMs) { result.await() }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { return null }
        finally { result.cancel(); client.removeListener(listener) }
    }

    /** Only explicit Save buttons call this function. Start never transfers configuration. */
    suspend fun saveAndConfirm(context: Context, section: ConfigSection,
                               onFieldIssues: (Map<String, InfluxFieldIssue>) -> Unit = {}): ConfigSyncResult =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val registry = WatchRegistry(context)
                if (registry.pinned != null) return@withLock ConfigSyncResult.BUSY
                val prefs = CollectionPreferences(context)
                if (!prefs.serverConfigured) return@withLock ConfigSyncResult.NO_SERVER
                if (!prefs.clearConfirmation(section)) return@withLock ConfigSyncResult.PHONE_STORAGE_ERROR
                val found = discoverWatches(context)
                if (found.isEmpty()) return@withLock ConfigSyncResult.OFFLINE
                val node = registry.target ?: return@withLock ConfigSyncResult.NO_SELECTED_WATCH
                if (registry.pinned != null) return@withLock ConfigSyncResult.BUSY
                val watch = registry.list().firstOrNull { it.node == node } ?: return@withLock ConfigSyncResult.NO_SELECTED_WATCH
                val protocol = found.firstOrNull { it.node == node }?.info?.optInt("configProtocol", 1) ?: 1
                val snapshot = try { prefs.configuration() } catch (_: Exception) { return@withLock ConfigSyncResult.PHONE_CONFIG_ERROR }
                if (snapshot.payload.length > 16384) return@withLock ConfigSyncResult.INVALID_PAYLOAD
                if (protocol < CONFIG_PROTOCOL_REVISION) return@withLock ConfigSyncResult.WATCH_VERSION

                fun unchanged(): Boolean = registry.pinned == null && registry.target == node &&
                    registry.list().any { it.node == node && it.id == watch.id } &&
                    prefs.version() == snapshot.version

                suspend fun recordReceipt(): ConfigSyncResult {
                    if (!unchanged()) return ConfigSyncResult.CHANGED
                    if (section == ConfigSection.SERVER) {
                        // A matching stored revision alone is never evidence of InfluxDB access.
                        val checked = exchange(context, node, watch.id, JSONObject()
                            .put("action", "validateServer").put("version", snapshot.version)
                            .put("hash", snapshot.hash), timeoutMs = 25000L)
                            ?: return ConfigSyncResult.TIMEOUT
                        if (!unchanged()) return ConfigSyncResult.CHANGED
                        when (checked.optString("result")) {
                            "BUSY" -> return ConfigSyncResult.BUSY
                            "CONFLICT" -> return ConfigSyncResult.CONFLICT
                            "OK" -> Unit
                            else -> return ConfigSyncResult.ACK_MISMATCH
                        }
                        if (!configMatches(snapshot.version, snapshot.hash, checked.optString("version"), checked.optString("hash")))
                            return ConfigSyncResult.ACK_MISMATCH
                        val probe = checked.optJSONObject("probe") ?: return ConfigSyncResult.ACK_MISMATCH
                        val activityCode = probe.optInt("activity")
                        val wearableCode = probe.optInt("wearable")
                        val probeError = probe.optString("error")
                        onFieldIssues(influxFieldIssues(activityCode, wearableCode, probeError))
                        when (influxProbeStatus(activityCode, wearableCode, probeError)) {
                            "OK" -> Unit
                            "AUTH" -> return ConfigSyncResult.INFLUX_AUTH
                            "BUCKET" -> return ConfigSyncResult.INFLUX_BUCKET
                            "SERVER" -> return ConfigSyncResult.INFLUX_SERVER
                            "TLS" -> return ConfigSyncResult.INFLUX_TLS
                            "DNS" -> return ConfigSyncResult.INFLUX_DNS
                            "NETWORK" -> return ConfigSyncResult.INFLUX_NETWORK
                            "ENDPOINT" -> return ConfigSyncResult.INFLUX_ENDPOINT
                            else -> return ConfigSyncResult.INFLUX_CONFIG
                        }
                    }
                    if (!unchanged()) return ConfigSyncResult.CHANGED
                    return if (prefs.recordConfirmation(watch.id, snapshot.version, section)) ConfigSyncResult.CONFIRMED
                    else ConfigSyncResult.PHONE_STORAGE_ERROR
                }

                fun failure(reply: JSONObject): ConfigSyncResult = when (reply.optString("result")) {
                    "BUSY" -> ConfigSyncResult.BUSY
                    "INVALID_PAYLOAD" -> ConfigSyncResult.INVALID_PAYLOAD
                    "INVALID_DIGEST" -> ConfigSyncResult.INVALID_DIGEST
                    "STORAGE_ERROR" -> ConfigSyncResult.STORAGE_ERROR
                    "CONFLICT" -> ConfigSyncResult.CONFLICT
                    "REJECTED" -> if (protocol < CONFIG_PROTOCOL_REVISION) ConfigSyncResult.WATCH_VERSION else ConfigSyncResult.INVALID_PAYLOAD
                    else -> ConfigSyncResult.ACK_MISMATCH
                }

                var last = ConfigSyncResult.TIMEOUT
                // Only within this explicit Save: repeat once with fresh status if the reply was lost,
                // the watch was temporarily busy, or the previous revision changed.
                repeat(2) { attempt ->
                    if (!unchanged()) return@withLock ConfigSyncResult.CHANGED
                    if (attempt > 0) delay(500L)
                    val status = exchange(context, node, watch.id, JSONObject().put("action", "status"))
                    if (status == null) {
                        last = ConfigSyncResult.TIMEOUT
                        return@repeat
                    }
                    if (status.optString("result") != "OK") {
                        last = failure(status)
                        if (last != ConfigSyncResult.BUSY && last != ConfigSyncResult.CONFLICT) return@withLock last
                        return@repeat
                    }
                    val oldVersion = status.optString("version")
                    val oldHash = status.optString("hash")
                    if (!unchanged()) return@withLock ConfigSyncResult.CHANGED
                    if (configMatches(snapshot.version, snapshot.hash, oldVersion, oldHash)) return@withLock recordReceipt()
                    val reply = exchange(context, node, watch.id, JSONObject().put("action", "save")
                        .put("version", snapshot.version).put("hash", snapshot.hash).put("payload", snapshot.payload)
                        .put("expectedVersion", oldVersion).put("expectedHash", oldHash))
                    if (reply == null) {
                        last = ConfigSyncResult.TIMEOUT
                        return@repeat
                    }
                    if (reply.optString("result") == "OK") {
                        if (!configMatches(snapshot.version, snapshot.hash, reply.optString("version"), reply.optString("hash")))
                            return@withLock ConfigSyncResult.ACK_MISMATCH
                        return@withLock recordReceipt()
                    }
                    last = failure(reply)
                    if (last != ConfigSyncResult.BUSY && last != ConfigSyncResult.CONFLICT) return@withLock last
                }
                last
            }
        }

    /** Manual refresh reads the watch's stored revision; it never sends settings or creates receipts. */
    suspend fun refreshWatchConfiguration(context: Context): WatchRefreshResult = withContext(Dispatchers.IO) {
        if (!mutex.tryLock()) return@withContext WatchRefreshResult.BUSY
        try {
            val registry = WatchRegistry(context)
            val prefs = CollectionPreferences(context)
            val node = registry.target ?: return@withContext WatchRefreshResult.UNAVAILABLE
            val watch = registry.list().firstOrNull { it.node == node } ?: return@withContext WatchRefreshResult.UNAVAILABLE
            if (!prefs.serverConfigured) return@withContext WatchRefreshResult.UNCONFIRMED
            val snapshot = runCatching { prefs.configuration() }.getOrNull()
                ?: return@withContext WatchRefreshResult.UNCONFIRMED
            val reply = exchange(context, node, watch.id, JSONObject().put("action", "status"), timeoutMs = 6000L)
                ?: return@withContext WatchRefreshResult.UNAVAILABLE
            if (registry.target != node || prefs.version() != snapshot.version ||
                registry.list().none { it.node == node && it.id == watch.id }) return@withContext WatchRefreshResult.UNAVAILABLE
            if (reply.optString("result") == "BUSY") return@withContext WatchRefreshResult.BUSY
            if (reply.optString("result") != "OK") return@withContext WatchRefreshResult.UNAVAILABLE
            if (reply.optInt("configProtocol", 1) < CONFIG_PROTOCOL_REVISION) return@withContext WatchRefreshResult.UPDATE_REQUIRED
            val result = watchRefreshResult(snapshot.version, snapshot.hash, reply.optString("version"),
                reply.optString("hash"), prefs.allConfirmed(watch.id, snapshot.version))
            // A confirmed revision that no longer exists on an idle watch must be explicitly saved again.
            // Do not alter confirmation state during a pinned recording or pending command.
            if (result == WatchRefreshResult.MISMATCH && registry.pinned == null && registry.target == node) {
                prefs.invalidateLostConfiguration(watch.id, snapshot.version)
            }
            result
        } finally { mutex.unlock() }
    }

    /** Local receipt only: opening settings must not confirm or send configuration. */
    suspend fun inspectLocal(context: Context, section: ConfigSection): PhoneConfigurationView = withContext(Dispatchers.IO) {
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
            val at = prefs.sectionConfirmedAt(watch.id, section)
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
        return CollectionPreferences(context).allConfirmed(watch.id, snapshot.version)
    }

    fun message(result: ConfigSyncResult, french: Boolean): String = when (result) {
        ConfigSyncResult.CONFIRMED -> if (french) "Enregistré et confirmé par la montre." else "Saved and confirmed by the watch."
        ConfigSyncResult.OFFLINE -> if (french) "Enregistré sur le téléphone. Synchronisation en attente de la montre." else "Saved on phone. Waiting for the watch."
        ConfigSyncResult.BUSY -> if (french) "Enregistré. Synchronisation en attente de la fin de la collecte." else "Saved. Waiting for the watch to be idle."
        ConfigSyncResult.NO_SELECTED_WATCH -> if (french) "Aucune montre PEMESA sélectionnée. Ouvrez PEMESA sur la montre et choisissez-la dans Gestion des montres." else "No PEMESA watch selected. Open PEMESA on the watch and select it in Smartwatch management."
        ConfigSyncResult.NO_SERVER -> if (french) "Configurez d’abord InfluxDB et son jeton API." else "Configure InfluxDB and its API token first."
        ConfigSyncResult.PHONE_CONFIG_ERROR -> if (french) "Impossible de lire les réglages du téléphone. Ressaisissez le jeton API et vérifiez les paramètres." else "Cannot read phone settings. Re-enter the API token and check settings."
        ConfigSyncResult.TIMEOUT -> if (french) "La montre ne répond pas. Ouvrez PEMESA et réessayez Save." else "No reply from the watch. Open PEMESA and retry Save."
        ConfigSyncResult.WATCH_VERSION -> if (french) "La montre a refusé les réglages. Installez les deux APK de la même compilation." else "The watch rejected settings. Install both APKs from the same build."
        ConfigSyncResult.INVALID_PAYLOAD -> if (french) "La montre refuse le contenu des réglages. Vérifiez InfluxDB, les capteurs et l’acquisition." else "The watch rejected the settings content. Check InfluxDB, sensors and acquisition."
        ConfigSyncResult.INVALID_DIGEST -> if (french) "Erreur d’intégrité de la configuration. Réessayez Save avec les deux APK à jour." else "Configuration integrity error. Retry Save with both APKs updated."
        ConfigSyncResult.STORAGE_ERROR -> if (french) "La montre ne parvient pas à enregistrer ou relire les réglages chiffrés." else "The watch could not save or read back the encrypted settings."
        ConfigSyncResult.CONFLICT -> if (french) "La version des réglages a changé sur la montre. Réessayez Save." else "Watch settings changed during synchronization. Retry Save."
        ConfigSyncResult.ACK_MISMATCH -> if (french) "Confirmation incohérente reçue de la montre. Réessayez Save." else "Mismatched confirmation received from the watch. Retry Save."
        ConfigSyncResult.PHONE_STORAGE_ERROR -> if (french) "Impossible d’enregistrer la confirmation sur le téléphone." else "Could not store confirmation on the phone."
        ConfigSyncResult.CHANGED -> if (french) "Configuration modifiée. Nouvelle synchronisation nécessaire." else "Configuration changed. Synchronization required."
        ConfigSyncResult.INFLUX_AUTH -> if (french) "Accès refusé (401/403). Vérifiez le jeton, l’organisation et les droits des buckets." else "Access denied (401/403). Check token, organization and bucket permissions."
        ConfigSyncResult.INFLUX_BUCKET -> if (french) "URL API, organisation ou bucket introuvable (404)." else "API URL, organization or bucket not found (404)."
        ConfigSyncResult.INFLUX_SERVER -> if (french) "Serveur InfluxDB indisponible." else "InfluxDB server unavailable."
        ConfigSyncResult.INFLUX_NETWORK -> if (french) "Connexion InfluxDB impossible depuis la montre." else "Watch cannot reach InfluxDB."
        ConfigSyncResult.INFLUX_TLS -> if (french) "Erreur de certificat HTTPS." else "HTTPS certificate error."
        ConfigSyncResult.INFLUX_CONFIG -> if (french) "Configuration InfluxDB refusée. Vérifiez l’organisation et les buckets." else "InfluxDB configuration rejected. Check organization and buckets."
        ConfigSyncResult.INFLUX_ENDPOINT -> if (french) "URL incorrecte : réponse API InfluxDB inattendue." else "Incorrect URL: unexpected InfluxDB API response."
        ConfigSyncResult.INFLUX_DNS -> if (french) "Adresse du serveur introuvable. Vérifiez l’URL." else "Server address not found. Check URL."
    }
}
