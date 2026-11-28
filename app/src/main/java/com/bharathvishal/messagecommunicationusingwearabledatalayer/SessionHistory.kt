package com.bharathvishal.messagecommunicationusingwearabledatalayer

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.MessageClient
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.*
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date
import java.util.UUID
import java.util.concurrent.TimeUnit

internal data class SessionReport(val node: String, val data: JSONObject) {
    val id: String get() = data.getString("session")
    val pending: Long get() = data.getLong("pendingBatches")
    val unconfirmed: Long get() = data.getLong("activityUnconfirmed") + data.getLong("wearableUnconfirmed")
}

internal fun validSessionReport(data: JSONObject): Boolean = runCatching {
    UUID.fromString(data.getString("session"))
    UUID.fromString(data.getString("watchId"))
    require(data.getBoolean("stopVerified"))
    require(data.getLong("startedAt") > 0 && data.getLong("endedAt") >= data.getLong("startedAt"))
    require(data.getLong("hz") in setOf(25L, 50L, 100L))
    require(listOf("durationMs", "samples", "activityAccepted", "activityUnconfirmed", "activityPending",
        "wearableAccepted", "wearableUnconfirmed", "wearablePending", "pendingBatches").all { data.getLong(it) >= 0 })
    require(listOf("batteryStart", "batteryEnd").all { data.getInt(it) in -1..100 })
    true
}.getOrDefault(false)

/** Stable machine-readable columns; timestamps are Unix milliseconds (UTC). */
internal fun sessionReportsCsv(reports: List<SessionReport>): String {
    val columns = listOf(
        "session_id" to "session", "watch_id" to "watchId",
        "started_at_epoch_ms" to "startedAt", "ended_at_epoch_ms" to "endedAt",
        "total_duration_ms_including_pauses" to "durationMs",
        "target_hz" to "hz", "timer_samples" to "samples",
        "activity_records_accepted" to "activityAccepted",
        "activity_records_unconfirmed" to "activityUnconfirmed",
        "activity_records_pending" to "activityPending",
        "wearable_records_accepted" to "wearableAccepted",
        "wearable_records_unconfirmed" to "wearableUnconfirmed",
        "wearable_records_pending" to "wearablePending",
        "pending_batches" to "pendingBatches",
        "battery_start_percent" to "batteryStart", "battery_end_percent" to "batteryEnd",
        "stop_verified" to "stopVerified"
    )
    fun escaped(value: String): String {
        // CSV quoting and spreadsheet formula protection.
        val safe = if (value.firstOrNull() in listOf('=', '+', '-', '@', '\t', '\r', '\n')) "'$value" else value
        return "\"" + safe.replace("\"", "\"\"") + "\""
    }
    return buildString {
        append(columns.joinToString(",") { it.first })
        append(",transmission_status\r\n")
        for (report in reports) {
            val data = report.data
            append(columns.joinToString(",") { (_, key) ->
                when (key) {
                    "session", "watchId" -> escaped(data.getString(key))
                    "stopVerified" -> data.getBoolean(key).toString()
                    "batteryStart", "batteryEnd" -> data.getInt(key).takeIf { it >= 0 }?.toString() ?: ""
                    else -> data.getLong(key).toString()
                }
            })
            val status = when {
                report.pending > 0 -> "PENDING"
                report.unconfirmed > 0 -> "UNCONFIRMED"
                data.getLong("activityAccepted") + data.getLong("wearableAccepted") == 0L -> "NO_CONFIRMED_WRITES"
                else -> "ALL_SUBMITTED_WRITES_ACCEPTED"
            }
            append(',').append(status).append("\r\n")
        }
    }
}

/** Dedicated local history, not the server suggestion history and never InfluxDB deletion. */
internal class SessionHistory(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("pemesa_phone_sessions_v1", Context.MODE_PRIVATE)
    companion object { private val lock = Any() }

    fun list(): List<SessionReport> = synchronized(lock) {
        prefs.all.values.mapNotNull { value ->
            runCatching {
                val record = JSONObject(value as String)
                val data = record.getJSONObject("report")
                if (validSessionReport(data)) SessionReport(record.getString("node"), data) else null
            }.getOrNull()
        }.sortedByDescending { it.data.getLong("endedAt") }
    }

    fun save(node: String, data: JSONObject, onlyExisting: Boolean = false): Boolean = synchronized(lock) {
        if (!validSessionReport(data)) return false
        val id = data.getString("session")
        val old = list().firstOrNull { it.id == id }
        if (onlyExisting && old == null) return false
        if (old != null) {
            if (old.node != node || old.data.getString("watchId") != data.getString("watchId")) return false
            // Do not replace a final or newer snapshot with a stale response.
            if (old.pending == 0L || data.getLong("pendingBatches") > old.pending) return true
            for (key in listOf("activityAccepted", "activityUnconfirmed", "wearableAccepted", "wearableUnconfirmed"))
                if (data.getLong(key) < old.data.getLong(key)) return true
        }
        prefs.edit().putString(id, JSONObject().put("node", node).put("report", data).toString()).commit()
    }

    fun delete(id: String): Boolean = synchronized(lock) { prefs.edit().remove(id).commit() }
    fun clear(): Boolean = synchronized(lock) { prefs.edit().clear().commit() }
}

private suspend fun refreshSessionReport(context: Context, item: SessionReport): JSONObject? = withContext(Dispatchers.IO) {
    val client = Wearable.getMessageClient(context)
    val requestId = UUID.randomUUID().toString()
    val reply = CompletableDeferred<JSONObject?>()
    val listener = MessageClient.OnMessageReceivedListener { event ->
        if (event.sourceNodeId == item.node && event.path == "/pemesa/session-report-v1") {
            val response = runCatching { JSONObject(String(event.data, Charsets.UTF_8)) }.getOrNull()
            if (response?.optString("id") == requestId) {
                reply.complete(response.optJSONObject("report")?.takeIf {
                    validSessionReport(it) && it.optString("session") == item.id &&
                        it.optString("watchId") == item.data.optString("watchId")
                })
            }
        }
    }
    try {
        val connected = Tasks.await(Wearable.getNodeClient(context).connectedNodes, 4, TimeUnit.SECONDS)
        if (connected.none { it.id == item.node }) return@withContext null
        Tasks.await(client.addListener(listener), 4, TimeUnit.SECONDS)
        val request = JSONObject().put("id", requestId).put("session", item.id)
        Tasks.await(client.sendMessage(item.node, "/pemesa/session-report-v1", request.toString().toByteArray(Charsets.UTF_8)), 4, TimeUnit.SECONDS)
        withTimeoutOrNull(4000L) { reply.await() }
    } catch (cancelled: CancellationException) { throw cancelled }
    catch (_: Exception) { null }
    finally { reply.cancel(); client.removeListener(listener) }
}

@Composable
internal fun SessionHistoryPanel(language: String) {
    val context = LocalContext.current
    val history = remember(context) { SessionHistory(context) }
    val scope = rememberCoroutineScope()
    fun t(en: String, fr: String) = if (language == AppLanguage.FRENCH) fr else en
    var items by remember { mutableStateOf(emptyList<SessionReport>()) }
    var busy by remember { mutableStateOf(false) }
    var target by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf("") }
    var expanded by remember { mutableStateOf(setOf<String>()) }
    // Keep only the selection in saved state; load the actual report from local storage.
    var exportTarget by rememberSaveable { mutableStateOf<String?>(null) }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        val selection = exportTarget
        exportTarget = null
        if (uri != null && selection != null) {
            busy = true
            scope.launch {
                try {
                    val ok = withContext(Dispatchers.IO) {
                        val reports = history.list().filter { selection == "all" || it.id == selection }
                        if (reports.isEmpty()) false
                        else runCatching {
                            val stream = context.contentResolver.openOutputStream(uri, "wt") ?: error("Cannot open export")
                            stream.use {
                                // UTF-8 BOM helps spreadsheet applications recognize the encoding.
                                it.write(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()))
                                it.write(sessionReportsCsv(reports).toByteArray(Charsets.UTF_8))
                            }
                        }.isSuccess
                    }
                    notice = if (ok) t("CSV saved.", "Fichier CSV enregistré.")
                    else t("Could not save CSV.", "Impossible d’enregistrer le CSV.")
                } finally { busy = false }
            }
        }
    }

    fun export(selection: String) {
        if (busy || exportTarget != null) return
        exportTarget = selection
        notice = ""
        val filename = if (selection == "all") "PEMESA_collectes.csv" else "PEMESA_collecte_$selection.csv"
        try { exportLauncher.launch(filename) }
        catch (_: Exception) {
            exportTarget = null
            notice = t("File picker unavailable.", "Sélecteur de fichiers indisponible.")
        }
    }

    suspend fun reload() { items = withContext(Dispatchers.IO) { history.list() } }
    suspend fun refresh() {
        busy = true
        try {
            reload()
            var unavailable = false
            for (item in items.filter { it.pending > 0L }) {
                val data = refreshSessionReport(context, item)
                if (data == null) unavailable = true
                else if (!withContext(Dispatchers.IO) { history.save(item.node, data, onlyExisting = true) }) unavailable = true
            }
            reload()
            notice = if (unavailable) t("Some reports could not be refreshed. Reopen PEMESA on the corresponding watch.",
                "Certains bilans n’ont pas pu être actualisés. Rouvrez PEMESA sur la montre correspondante.") else ""
        } finally { busy = false }
    }
    LaunchedEffect(history) { refresh() }

    Text(t("Collection history", "Historique des collectes"), style = MaterialTheme.typography.titleLarge)
    Text(t("Reports saved after verified Stop. Delete removes only the local report, not InfluxDB measurements.",
        "Bilans enregistrés après confirmation de Stop. La suppression efface uniquement le bilan local, pas les mesures InfluxDB."),
        style = MaterialTheme.typography.bodySmall)
    if (items.isEmpty() && !busy) Text(t("No completed sessions", "Aucune collecte terminée"))
    for (item in items) {
        val data = item.data
        val duration = data.getLong("durationMs") / 1000L
        val time = String.format(java.util.Locale.ROOT, "%02d:%02d:%02d", duration / 3600, duration / 60 % 60, duration % 60)
        val status = when {
            item.pending > 0 -> t("Transmission not yet finalized", "Transmission non finalisée")
            item.unconfirmed > 0 -> t("Some writes not confirmed", "Écritures non confirmées")
            data.getLong("activityAccepted") + data.getLong("wearableAccepted") == 0L -> t("No confirmed writes", "Aucune écriture confirmée")
            else -> t("All submitted writes accepted", "Tous les envois soumis acceptés")
        }
        val statusColor = when {
            item.pending > 0 -> MaterialTheme.colorScheme.onSurfaceVariant
            item.unconfirmed > 0 -> MaterialTheme.colorScheme.error
            else -> MaterialTheme.colorScheme.primary
        }
        Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(DateFormat.getDateTimeInstance().format(Date(data.getLong("startedAt"))),
                    style = MaterialTheme.typography.titleMedium)
                Text(t("Stop verified on watch", "Arrêt vérifié sur la montre"))
                Text(status, color = statusColor)
                Text(t("Session duration: ", "Durée totale : ") + time)
                Text(t("Timer samples: ", "Échantillons du timer : ") + data.getLong("samples"))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = {
                        expanded = if (item.id in expanded) expanded - item.id else expanded + item.id
                    }) { Text(if (item.id in expanded) t("Hide details", "Masquer") else t("Details", "Détails")) }
                    TextButton(enabled = !busy, onClick = { target = item.id }) { Text(t("Delete", "Supprimer")) }
                }
                OutlinedButton(modifier = Modifier.fillMaxWidth(), enabled = !busy && exportTarget == null,
                    onClick = { export(item.id) }) { Text(t("Download CSV", "Télécharger le CSV")) }
                if (item.id in expanded) {
                    Text(t("Session ID: ", "ID de session : ") + item.id, style = MaterialTheme.typography.bodySmall)
                    Text(t("Target frequency: ", "Fréquence demandée : ") + data.getLong("hz") + " Hz")
                    Text(t("Activity records accepted: ", "Enregistrements activité acceptés : ") + data.getLong("activityAccepted"))
                    Text(t("Wearable records accepted: ", "Enregistrements montre acceptés : ") + data.getLong("wearableAccepted"))
                    Text(t("Unconfirmed records: ", "Enregistrements non confirmés : ") + item.unconfirmed)
                    Text(t("Pending batches: ", "Lots en attente : ") + item.pending)
                    fun battery(key: String) = data.getInt(key).let { if (it < 0) "—" else "$it %" }
                    Text(t("Watch battery at start: ", "Batterie montre au début : ") + battery("batteryStart"))
                    Text(t("Watch battery at Stop: ", "Batterie montre à Stop : ") + battery("batteryEnd"))
                    Text(t("Counts reflect HTTP acceptance, not an independent database readback. Timer samples are not individual sensor events.",
                        "Les compteurs reflètent les réponses HTTP, pas une relecture indépendante de la base. Les échantillons du timer ne sont pas des événements individuels de capteur."),
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    OutlinedButton(modifier = Modifier.fillMaxWidth(), enabled = !busy, onClick = { scope.launch { refresh() } }) {
        Text(t("Refresh reports", "Actualiser les bilans"))
    }
    OutlinedButton(modifier = Modifier.fillMaxWidth(), enabled = !busy && exportTarget == null && items.isNotEmpty(),
        onClick = { export("all") }) { Text(t("Download all reports (CSV)", "Télécharger tous les bilans (CSV)")) }
    Text(t("Exports contain the saved report snapshot, not raw sensor measurements. Refresh pending reports before exporting if possible.",
        "L’export contient les bilans enregistrés, pas les mesures brutes. Actualisez les bilans en attente avant de télécharger si possible."),
        style = MaterialTheme.typography.bodySmall)
    TextButton(enabled = !busy && items.isNotEmpty(), onClick = { target = "all" }) {
        Text(t("Delete all reports", "Supprimer tous les bilans"))
    }
    if (notice.isNotBlank()) Text(notice, style = MaterialTheme.typography.bodySmall)
    target?.let { selected ->
        AlertDialog(onDismissRequest = { target = null },
            title = { Text(if (selected == "all") t("Delete all reports?", "Supprimer tous les bilans ?") else t("Delete this report?", "Supprimer ce bilan ?")) },
            text = { Text(t("Only local reports will be removed. InfluxDB data will remain unchanged.",
                "Seuls les bilans locaux seront supprimés. Les données InfluxDB resteront inchangées.")) },
            confirmButton = { TextButton(onClick = {
                target = null
                busy = true
                scope.launch {
                    try {
                        val ok = withContext(Dispatchers.IO) { if (selected == "all") history.clear() else history.delete(selected) }
                        reload()
                        notice = if (ok) t("Reports deleted", "Suppression effectuée") else t("Deletion failed", "Échec de la suppression")
                    } finally { busy = false }
                }
            }) { Text(t("Delete", "Supprimer")) } },
            dismissButton = { TextButton(onClick = { target = null }) { Text(t("Cancel", "Annuler")) } })
    }
}
