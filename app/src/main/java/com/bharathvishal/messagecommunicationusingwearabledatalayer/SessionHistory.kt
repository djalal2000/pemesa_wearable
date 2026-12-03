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

/** Return exactly the requested reports in history order, or reject a stale selection. */
internal fun <T> exactReportSelection(items: List<T>, ids: Set<String>, idOf: (T) -> String): List<T>? {
    if (ids.isEmpty()) return null
    val matches = items.filter { idOf(it) in ids }
    return matches.takeIf { it.size == ids.size && it.map(idOf).toSet() == ids }
}

/** Human-readable UTF-8 session report. No raw measurements or credentials. */
internal fun sessionReportsText(reports: List<SessionReport>, french: Boolean = false): String = buildString {
    appendLine(if (french) "PEMESA — Bilans de collecte" else "PEMESA — Collection reports")
    for (report in reports) {
        appendLine()
        sessionSummaryRows(report, french).forEach { (label, value) -> appendLine("$label: $value") }
    }
}

internal fun sessionSummaryRows(report: SessionReport, french: Boolean): List<Pair<String, String>> {
    val data = report.data
    fun t(en: String, fr: String) = if (french) fr else en
    val unknown = t("Not recorded", "Non renseigné")
    fun sensors(field: String): String {
        val array = data.optJSONArray(field) ?: return unknown
        return (0 until array.length()).map { sensorDisplayName(array.optString(it), french) }.joinToString()
            .ifBlank { t("None", "Aucun") }
    }
    val seconds = data.getLong("durationMs") / 1000
    val duration = String.format(java.util.Locale.ROOT, "%02d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
    val accepted = data.getLong("activityAccepted") + data.getLong("wearableAccepted")
    val transmission = when {
        report.pending > 0 -> t("Pending", "En attente")
        report.unconfirmed > 0 -> t("Unconfirmed writes", "Écritures non confirmées")
        accepted == 0L -> t("No confirmed writes", "Aucune écriture confirmée")
        else -> t("All submitted writes accepted", "Envois soumis acceptés")
    }
    return buildList {
        add(t("Participant ID", "ID participant") to data.optString("participantId").ifBlank { unknown })
        add(t("Start", "Début") to DateFormat.getDateTimeInstance().format(Date(data.getLong("startedAt"))))
        add(t("End", "Fin") to DateFormat.getDateTimeInstance().format(Date(data.getLong("endedAt"))))
        add(t("Duration", "Durée") to duration)
        add(t("Selected signals", "Signaux sélectionnés") to sensors("selectedSensors"))
        add(t("Activated signals", "Signaux activés") to sensors("sensors"))
        add(t("Target frequency", "Fréquence demandée") to "${data.getLong("hz")} Hz")
        add(t("Batch interval (activity)", "Intervalle des lots (activité)") to data.optInt("intervalSeconds").takeIf { it > 0 }?.let { "$it s" }.orEmpty().ifBlank { unknown })
        add(t("Timer samples", "Échantillons du timer") to data.getLong("samples").toString())
        add("Transmission" to transmission)
        add(t("Accepted records (activity / wearable)", "Enregistrements acceptés (activity / wearable)") to "${data.getLong("activityAccepted")} / ${data.getLong("wearableAccepted")}")
        add(t("Unconfirmed records", "Enregistrements non confirmés") to report.unconfirmed.toString())
        add(t("Pending batches", "Lots en attente") to report.pending.toString())
        add(t("Session ID", "ID session") to report.id)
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

    fun deleteSelected(ids: Set<String>): Boolean = synchronized(lock) {
        if (ids.isEmpty()) return@synchronized false
        prefs.edit().apply { ids.forEach { remove(it) } }.commit()
    }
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
    var target by remember { mutableStateOf<Set<String>?>(null) }
    var selectedIds by remember { mutableStateOf(emptySet<String>()) }
    var notice by remember { mutableStateOf("") }
    var expanded by remember { mutableStateOf(setOf<String>()) }
    // Store the exact selected IDs across the document picker; never export newly added reports.
    var exportTarget by rememberSaveable { mutableStateOf<String?>(null) }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val selection = exportTarget
        exportTarget = null
        if (uri != null && selection != null) {
            busy = true
            scope.launch {
                try {
                    val ok = withContext(Dispatchers.IO) {
                        val ids = selection.split(',').toSet()
                        val reports = exactReportSelection(history.list(), ids) { it.id }
                        if (reports == null) false
                        else runCatching {
                            val stream = context.contentResolver.openOutputStream(uri, "wt") ?: error("Cannot open export")
                            stream.use {
                                it.write(sessionReportsText(reports, language == AppLanguage.FRENCH).toByteArray(Charsets.UTF_8))
                            }
                        }.isSuccess
                    }
                    notice = if (ok) t("Report saved.", "Rapport enregistré.")
                    else t("Save failed.", "Échec de l’enregistrement.")
                } finally { busy = false }
            }
        }
    }

    fun export(selection: Set<String>) {
        if (busy || exportTarget != null || selection.isEmpty()) return
        exportTarget = selection.sorted().joinToString(",")
        notice = ""
        val filename = if (selection.size == 1) "PEMESA_collecte_${selection.first()}.txt" else "PEMESA_collectes_selection.txt"
        try { exportLauncher.launch(filename) }
        catch (_: Exception) {
            exportTarget = null
            notice = t("File picker unavailable.", "Sélecteur de fichiers indisponible.")
        }
    }

    suspend fun reload() {
        items = withContext(Dispatchers.IO) { history.list() }
        selectedIds = selectedIds.intersect(items.map { it.id }.toSet())
    }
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
            notice = if (unavailable) t("Some reports are pending.", "Certains bilans sont en attente.") else ""
        } finally { busy = false }
    }
    LaunchedEffect(history) { refresh() }

    if (items.isEmpty() && !busy) Text(t("No completed sessions", "Aucune collecte terminée"))
    val actionsEnabled = !busy && exportTarget == null
    if (items.isNotEmpty()) {
        val allIds = items.map { it.id }.toSet()
        val allSelected = selectedIds == allIds
        Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Checkbox(checked = allSelected, enabled = actionsEnabled, onCheckedChange = { checked ->
                selectedIds = if (checked) allIds else emptySet()
            })
            Text(t("Select all", "Tout sélectionner"), Modifier.weight(1f))
            Text("${selectedIds.size}/${items.size}", style = MaterialTheme.typography.labelMedium)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(modifier = Modifier.weight(1f), enabled = actionsEnabled && selectedIds.isNotEmpty(),
                onClick = { export(selectedIds) }) { Text(t("Download .txt", "Télécharger .txt")) }
            OutlinedButton(modifier = Modifier.weight(1f), enabled = actionsEnabled && selectedIds.isNotEmpty(),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                onClick = { target = selectedIds.toSet() }) { Text(t("Delete", "Supprimer")) }
        }
    }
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
                Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Checkbox(checked = item.id in selectedIds, enabled = actionsEnabled, onCheckedChange = { checked ->
                        selectedIds = if (checked) selectedIds + item.id else selectedIds - item.id
                    })
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(DateFormat.getDateTimeInstance().format(Date(data.getLong("startedAt"))),
                            style = MaterialTheme.typography.titleMedium)
                        Text(status, color = statusColor, style = MaterialTheme.typography.bodySmall)
                        Text(t("Duration: ", "Durée : ") + time)
                    }
                }
                TextButton(onClick = {
                    expanded = if (item.id in expanded) expanded - item.id else expanded + item.id
                }) { Text(if (item.id in expanded) t("Hide details", "Masquer") else t("Details", "Détails")) }
                if (item.id in expanded) {
                    sessionSummaryRows(item, language == AppLanguage.FRENCH).forEach { (label, value) ->
                        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(value, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    OutlinedButton(modifier = Modifier.fillMaxWidth(), enabled = actionsEnabled, onClick = { scope.launch { refresh() } }) {
        Text(t("Refresh reports", "Actualiser les bilans"))
    }
    if (notice.isNotBlank()) Text(notice, style = MaterialTheme.typography.bodySmall)
    target?.let { selected ->
        AlertDialog(onDismissRequest = { target = null },
            title = { Text(t("Delete selected reports (${selected.size})?", "Supprimer la sélection (${selected.size}) ?")) },
            text = { Text(t("Only local reports will be removed. InfluxDB data will remain unchanged.",
                "Seuls les bilans locaux seront supprimés. Les données InfluxDB resteront inchangées.")) },
            confirmButton = { TextButton(onClick = {
                target = null
                busy = true
                scope.launch {
                    try {
                        val ok = withContext(Dispatchers.IO) { history.deleteSelected(selected) }
                        if (ok) {
                            selectedIds = selectedIds - selected
                            expanded = expanded - selected
                        }
                        reload()
                        notice = if (ok) t("Reports deleted", "Suppression effectuée") else t("Deletion failed", "Échec de la suppression")
                    } finally { busy = false }
                }
            }) { Text(t("Delete", "Supprimer")) } },
            dismissButton = { TextButton(onClick = { target = null }) { Text(t("Cancel", "Annuler")) } })
    }
}
