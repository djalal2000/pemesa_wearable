package com.bharathvishal.messagecommunicationusingwearabledatalayer

import android.content.Context
import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.layout.*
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
import java.util.UUID
import java.util.concurrent.TimeUnit

internal data class DiagnosticResult(val code: String, val detail: JSONObject? = null, val roundTripMs: Long = 0)

internal suspend fun runDiagnostics(context: Context, journalOnly: Boolean = false, clearJournal: Boolean = false): DiagnosticResult = withContext(Dispatchers.IO) {
    val configuration = try { if (journalOnly) null else CollectionPreferences(context).configuration() }
        catch (_: Exception) { return@withContext DiagnosticResult("CONFIG") }
    val id = UUID.randomUUID().toString()
    val client = Wearable.getMessageClient(context)
    val node = try {
        val target = WatchRegistry(context).target
        Tasks.await(Wearable.getNodeClient(context).connectedNodes, 7, TimeUnit.SECONDS).firstOrNull { it.id == target }
    } catch (_: Exception) { null }
    if (node == null) return@withContext DiagnosticResult("NODE")
    val result = CompletableDeferred<JSONObject>()
    val listener = MessageClient.OnMessageReceivedListener { event ->
        if (event.sourceNodeId == node.id && event.path == "/pemesa/diagnostics-v1") {
            runCatching { JSONObject(String(event.data, Charsets.UTF_8)) }.getOrNull()
                ?.takeIf { it.optString("id") == id }?.let { result.complete(it) }
        }
    }
    try {
        Tasks.await(client.addListener(listener), 7, TimeUnit.SECONDS)
        val request = JSONObject().put("id", id).put("journalOnly", journalOnly).put("clearJournal", clearJournal)
        configuration?.let { request.put("version", it.version).put("hash", it.hash) }
        val start = android.os.SystemClock.elapsedRealtime()
        Tasks.await(client.sendMessage(node.id, "/pemesa/diagnostics-v1", request.toString().toByteArray(Charsets.UTF_8)), 7, TimeUnit.SECONDS)
        val answer = withTimeoutOrNull(20000L) { result.await() }
        if (answer == null) DiagnosticResult("TIMEOUT")
        else DiagnosticResult("OK", answer, android.os.SystemClock.elapsedRealtime() - start)
    } catch (cancelled: CancellationException) { throw cancelled }
    catch (_: Exception) { DiagnosticResult("TIMEOUT") }
    finally { result.cancel(); client.removeListener(listener) }
}

internal fun diagnosticHttpIssue(code: Int): String = when {
    code in 200..299 -> "OK"
    code == 401 || code == 403 -> "AUTH"
    code == 404 -> "BUCKET"
    code == 429 || code >= 500 -> "SERVER"
    else -> "CONFIG"
}

@Composable
internal fun DiagnosticsSettings(language: String) {
    val context = LocalContext.current
    val prefs = remember(context) { CollectionPreferences(context) }
    val scope = rememberCoroutineScope()
    fun t(en: String, fr: String) = if (language == AppLanguage.FRENCH) fr else en
    var report by remember { mutableStateOf<DiagnosticResult?>(null) }
    var local by remember { mutableStateOf(HealthJournal.snapshot()) }
    var remote by remember { mutableStateOf<List<HealthEvent>>(emptyList()) }
    var busy by remember { mutableStateOf(true) }
    var notice by remember { mutableStateOf("") }
    var confirmClear by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        try {
            val answer = runDiagnostics(context)
            report = answer
            remote = answer.detail?.optJSONArray("journal")?.let { parseHealthJson(it) } ?: emptyList()
            HealthJournal.add(if (answer.code == "OK" && answer.detail?.optString("error").isNullOrBlank())
                HealthCode.DIAGNOSTIC_OK else HealthCode.DIAGNOSTIC_FAILED)
            local = HealthJournal.snapshot()
        } finally { busy = false }
    }
    LaunchedEffect(Unit) {
        while (isActive) { local = HealthJournal.snapshot(); delay(1500L) }
    }
    val rows = mutableListOf<Pair<String, String>>()
    report?.let { answer ->
        val json = answer.detail
        rows.add(t("Watch", "Montre") to when (answer.code) {
            "OK" -> if (json?.optString("error").isNullOrBlank()) t("Connected", "Connectée") + " · ${answer.roundTripMs} ms" else t("Error", "Erreur")
            "NODE" -> t("Not connected", "Non connectée")
            "CONFIG" -> t("Configuration invalid", "Configuration invalide")
            else -> t("No response", "Aucune réponse")
        })
        if (answer.code == "OK" && json != null) {
            val probe = json.optJSONObject("probe")
            val influx = when {
                json.optBoolean("busy") -> t("Busy", "Occupé")
                probe == null -> t("Not tested", "Non testé")
                else -> {
                    val issue = probe.optString("error").ifBlank {
                        listOf("activity", "wearable").map { diagnosticHttpIssue(probe.optInt(it)) }
                            .firstOrNull { it != "OK" } ?: "OK"
                    }
                    issue + " · activity: " + probe.optInt("activity").takeIf { it > 0 }.let { it?.toString() ?: "—" } +
                        " · wearable: " + probe.optInt("wearable").takeIf { it > 0 }.let { it?.toString() ?: "—" }
                }
            }
            rows.add("InfluxDB" to influx)
            json.optJSONArray("sensors")?.let { array ->
                val available = (0 until array.length()).map { array.optString(it) }.toSet()
                val selected = prefs.sensors
                val missing = selected - available
                rows.add(t("Sensors", "Capteurs") to when {
                    selected.isEmpty() -> t("None selected", "Aucun sélectionné")
                    missing.isEmpty() -> "${selected.size}/${selected.size} OK"
                    else -> t("Missing: ", "Manquants : ") + missing.sorted().joinToString()
                })
            }
            val battery = json.optInt("battery", -1)
            rows.add(t("Battery", "Batterie") to if (battery in 0..100) "$battery %" else "—")
            rows.add(t("RAM available", "RAM disponible") to if (json.has("freeMb")) "${json.optLong("freeMb")} MB" else "—")
            rows.add(t("Temperature", "Température") to when (json.optInt("thermalStatus", -1)) {
                0 -> t("Normal", "Normale")
                1, 2 -> t("Elevated", "Élevée")
                3 -> t("High", "Haute")
                4, 5, 6 -> t("Critical", "Critique")
                else -> "—"
            })
            json.optJSONObject("writes")?.let {
                rows.add(t("Writes", "Écritures") to t("Pending: ", "En attente : ") + it.optLong("pending") +
                    t(" · Failed: ", " · Échecs : ") + it.optLong("failures"))
            }
            json.optJSONObject("acquisition")?.let {
                val hz = it.optDouble("observedHz", Double.NaN)
                rows.add(t("Timer", "Timer") to "${it.optLong("targetHz")} Hz · " +
                    if (hz.isFinite()) String.format(java.util.Locale.ROOT, "%.1f Hz", hz) else "—")
            }
        }
    }
    val entries = (local.map { "PHONE" to it } + remote.map { "WATCH" to it }).sortedByDescending { it.second.time }
    val formatter = remember { java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.ROOT) }
    fun eventLine(source: String, event: HealthEvent): String =
        "${formatter.format(java.util.Date(event.time))} [$source] [${event.code.level}] ${event.code.module}: ${event.code.name}" +
            (event.value?.let { " ($it)" } ?: "") + if (event.count > 1) " ×${event.count}" else ""
    val text = buildString {
        appendLine("PEMESA diagnostics")
        rows.forEach { (label, value) -> appendLine("$label: $value") }
        appendLine(t("Technical journal", "Journal technique"))
        entries.forEach { (source, event) -> appendLine(eventLine(source, event)) }
    }

    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    rows.forEach { (label, value) ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(label, Modifier.weight(0.38f), style = MaterialTheme.typography.bodyMedium)
            Text(value, Modifier.weight(0.62f), style = MaterialTheme.typography.bodyMedium)
        }
        HorizontalDivider()
    }
    Text(t("Journal", "Journal") + " · " + entries.size, style = MaterialTheme.typography.titleMedium)
    Text("INFO ${entries.count { it.second.code.level == "INFO" }}  ·  WARNING ${entries.count { it.second.code.level == "WARNING" }}  ·  ERROR ${entries.count { it.second.code.level == "ERROR" }}  ·  CRITICAL ${entries.count { it.second.code.level == "CRITICAL" }}",
        style = MaterialTheme.typography.labelSmall)
    entries.take(10).forEach { (source, event) ->
        Text(eventLine(source, event), style = MaterialTheme.typography.bodySmall)
    }
    if (entries.size > 10) Text(t("Full journal in copied report.", "Journal complet dans le rapport copié."), style = MaterialTheme.typography.bodySmall)
    if (!busy && rows.isEmpty() && entries.isEmpty()) Text(t("No events", "Aucun événement"))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(modifier = Modifier.weight(1f), enabled = !busy, onClick = {
            (context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager)?.setPrimaryClip(ClipData.newPlainText("PEMESA diagnostics", text))
            notice = t("Copied", "Copié")
        }) { Text(t("Copy report", "Copier le rapport")) }
        OutlinedButton(modifier = Modifier.weight(1f), enabled = !busy, onClick = { confirmClear = true }) { Text(t("Clear", "Effacer")) }
    }
    if (notice.isNotBlank()) Text(notice, style = MaterialTheme.typography.bodySmall)
    if (confirmClear) AlertDialog(onDismissRequest = { confirmClear = false },
        title = { Text(t("Clear diagnostic journal?", "Effacer le journal ?")) },
        confirmButton = { TextButton(onClick = {
            confirmClear = false
            busy = true
            scope.launch {
                try {
                    HealthJournal.clear()
                    local = emptyList()
                    val answer = runDiagnostics(context, journalOnly = true, clearJournal = true)
                    val cleared = answer.code == "OK" && answer.detail?.optBoolean("journalCleared") == true
                    if (cleared) remote = answer.detail?.optJSONArray("journal")?.let { parseHealthJson(it) } ?: emptyList()
                    report = null
                    notice = if (cleared) t("Journal cleared", "Journal effacé")
                        else t("Phone cleared; watch not cleared", "Téléphone effacé ; montre non effacée")
                } finally { busy = false }
            }
        }) { Text(t("Clear", "Effacer")) } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text(t("Cancel", "Annuler")) } })
}
