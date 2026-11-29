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

internal suspend fun runDiagnostics(context: Context, capabilitiesOnly: Boolean = false): DiagnosticResult = withContext(Dispatchers.IO) {
    val configuration = if (capabilitiesOnly) null else runCatching {
        CollectionPreferences(context).takeIf { it.serverConfigured }?.configuration()
    }.getOrNull()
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
        val request = JSONObject().put("id", id).put("journalOnly", capabilitiesOnly)
        configuration?.let { request.put("version", it.version).put("hash", it.hash) }
        val start = android.os.SystemClock.elapsedRealtime()
        Tasks.await(client.sendMessage(node.id, "/pemesa/diagnostics-v1", request.toString().toByteArray(Charsets.UTF_8)), 7, TimeUnit.SECONDS)
        val answer = withTimeoutOrNull(20000L) { result.await() }
        if (answer == null || WatchRegistry(context).target != node.id) DiagnosticResult("TIMEOUT")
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

internal enum class CheckLevel { OK, WARNING, ERROR, UNKNOWN }
internal fun batteryCheckLevel(level: Int): CheckLevel = when {
    level !in 0..100 -> CheckLevel.UNKNOWN
    level <= 10 -> CheckLevel.ERROR
    level <= 20 -> CheckLevel.WARNING
    else -> CheckLevel.OK
}
internal fun samplingCheckLevel(target: Double, observed: Double): CheckLevel =
    if (!target.isFinite() || !observed.isFinite() || target <= 0 || observed < 0) CheckLevel.UNKNOWN
    else if (kotlin.math.abs(observed - target) > target * 0.20) CheckLevel.WARNING else CheckLevel.OK

private data class DiagnosticCheck(val name: String, val value: String, val level: CheckLevel, val action: String = "")

internal fun sensorDisplayName(key: String, french: Boolean): String {
    val names = mapOf("accelerometer" to ("Accelerometer" to "Accéléromètre"),
        "gyroscope" to ("Gyroscope" to "Gyroscope"), "gravity" to ("Gravity" to "Gravité"),
        "linear" to ("Linear acceleration" to "Accélération linéaire"), "rotation" to ("Rotation" to "Rotation"),
        "heart" to ("Heart rate" to "Fréquence cardiaque"), "steps" to ("Steps" to "Pas"),
        "light" to ("Light" to "Luminosité"), "pressure" to ("Pressure" to "Pression"),
        "fatigue" to ("Fatigue" to "Fatigue"), "magnetometer" to ("Magnetometer" to "Magnétomètre"))
    return names[key]?.let { if (french) it.second else it.first } ?: key
}

@Composable
internal fun DiagnosticsSettings(language: String) {
    val context = LocalContext.current
    val prefs = remember(context) { CollectionPreferences(context) }
    val scope = rememberCoroutineScope()
    val french = language == AppLanguage.FRENCH
    fun t(en: String, fr: String) = if (french) fr else en
    var report by remember { mutableStateOf<DiagnosticResult?>(null) }
    var busy by remember { mutableStateOf(true) }
    var notice by remember { mutableStateOf("") }
    var configured by remember { mutableStateOf(false) }
    suspend fun refresh() {
        busy = true; notice = ""
        try {
            configured = withContext(Dispatchers.IO) { prefs.serverConfigured && prefs.activeTokenForSettings() != null }
            report = runDiagnostics(context)
        }
        finally { busy = false }
    }
    LaunchedEffect(Unit) { refresh() }

    val checks = mutableListOf<DiagnosticCheck>()
    fun check(name: String, value: String, level: CheckLevel, action: String = "") {
        checks.add(DiagnosticCheck(name, value, level, action))
    }
    report?.let { answer ->
        val json = answer.detail
        val connected = answer.code == "OK" && json != null
        check(t("Watch", "Montre"),
            if (connected) t("Connected", "Connectée") else t("Unavailable", "Indisponible"),
            if (connected) CheckLevel.OK else CheckLevel.ERROR,
            if (connected) "" else t("Connect the watch, launch PEMESA and retry.", "Connectez la montre, lancez PEMESA puis réessayez."))
        val registry = WatchRegistry(context)
        val watchId = registry.list().firstOrNull { it.node == registry.target }?.id
        val missing = ConfigSection.entries.filter { watchId == null || prefs.sectionConfirmedAt(watchId, it) <= 0L }
        val configMatch = json?.optString("configuration", "").orEmpty()
        check(t("Configuration", "Configuration"),
            when { !configured -> t("InfluxDB not configured", "InfluxDB non configuré")
                configMatch == "MISMATCH" -> t("Watch settings differ", "Paramètres différents")
                missing.isNotEmpty() -> t("Save required", "Save requis")
                configMatch == "MATCH" -> t("Confirmed", "Confirmée")
                else -> t("Not verified", "Non vérifiée") },
            when { !configured || configMatch == "MISMATCH" -> CheckLevel.ERROR
                missing.isNotEmpty() -> CheckLevel.WARNING
                configMatch == "MATCH" -> CheckLevel.OK
                else -> CheckLevel.UNKNOWN },
            when { !configured -> t("Configure InfluxDB and press Save.", "Configurez InfluxDB puis appuyez sur Save.")
                configMatch == "MISMATCH" -> t("Save InfluxDB, Sensors and Acquisition again.", "Confirmez InfluxDB, Capteurs et Acquisition avec Save.")
                missing.isNotEmpty() -> t("Confirm: ", "Confirmez : ") + missing.joinToString { when (it) {
                    ConfigSection.SERVER -> "InfluxDB"
                    ConfigSection.SENSORS -> t("Sensors", "Capteurs")
                    ConfigSection.ACQUISITION -> "Acquisition"
                } }
                else -> "" })
        if (connected && json != null) {
            if (json.optString("error").isNotBlank()) check(t("Watch check", "Contrôle montre"),
                t("Incomplete", "Incomplet"), CheckLevel.ERROR, t("Reopen PEMESA and retry.", "Relancez PEMESA puis réessayez."))
            val probe = json.optJSONObject("probe")
            val issue = probe?.let { influxProbeStatus(it.optInt("activity"), it.optInt("wearable"), it.optString("error")) }
            val influx = when {
                json.optBoolean("busy") -> t("Test deferred", "Test différé") to t("Stop collection and wait for pending writes, then retry.", "Arrêtez la collecte, attendez les envois puis réessayez.")
                issue == "OK" -> t("Both buckets accessible", "Deux buckets accessibles") to ""
                issue == "AUTH" -> t("Access denied", "Accès refusé") to t("Check token, organization and write permissions.", "Vérifiez le jeton, l’organisation et les droits d’écriture.")
                issue == "BUCKET" -> t("Resource not found", "Ressource introuvable") to t("Check URL, organization and bucket names.", "Vérifiez l’URL, l’organisation et les buckets.")
                issue == "TLS" -> t("HTTPS error", "Erreur HTTPS") to t("Check the server certificate and watch date.", "Vérifiez le certificat et la date de la montre.")
                issue == "DNS" || issue == "ENDPOINT" -> t("Server address error", "Erreur d’adresse") to t("Check the HTTPS URL.", "Vérifiez l’URL HTTPS.")
                issue == "NETWORK" -> t("Network unavailable", "Réseau indisponible") to t("Restore Internet access on the watch.", "Rétablissez Internet sur la montre.")
                issue == "SERVER" -> t("Server unavailable", "Serveur indisponible") to t("Check InfluxDB and retry.", "Vérifiez InfluxDB puis réessayez.")
                issue == "CONFIG" -> t("Invalid settings", "Réglages invalides") to t("Review InfluxDB settings and press Save.", "Vérifiez InfluxDB puis appuyez sur Save.")
                else -> t("Not tested", "Non testé") to t("Confirm configuration and retry.", "Confirmez les paramètres puis réessayez.")
            }
            check("InfluxDB", influx.first, when {
                json.optBoolean("busy") || issue == null -> CheckLevel.UNKNOWN
                issue == "OK" -> CheckLevel.OK
                else -> CheckLevel.ERROR
            }, influx.second)
            val array = json.optJSONArray("sensors")
            val selected = prefs.sensors
            val unavailable = if (array == null) emptySet() else selected - (0 until array.length()).map { array.optString(it) }.toSet()
            check(t("Sensors", "Capteurs"),
                when { selected.isEmpty() -> t("None selected", "Aucun sélectionné")
                    array == null -> t("Not verified", "Non vérifiés")
                    unavailable.isNotEmpty() -> unavailable.sorted().joinToString { sensorDisplayName(it, french) }
                    else -> "${selected.size}/${selected.size} " + t("available", "disponibles") },
                when { selected.isEmpty() || unavailable.isNotEmpty() -> CheckLevel.ERROR
                    array == null -> CheckLevel.UNKNOWN
                    else -> CheckLevel.OK },
                when { selected.isEmpty() -> t("Select sensors and press Save.", "Sélectionnez les capteurs puis appuyez sur Save.")
                    unavailable.isNotEmpty() -> t("Check watch permissions or deselect unsupported sensors.", "Vérifiez les autorisations ou retirez les capteurs indisponibles.")
                    else -> "" })
            val battery = json.optInt("battery", -1)
            val batteryLevel = batteryCheckLevel(battery)
            check(t("Battery", "Batterie"), if (battery in 0..100) "$battery %" else "—", batteryLevel,
                if (batteryLevel == CheckLevel.WARNING || batteryLevel == CheckLevel.ERROR) t("Charge the watch before collection.", "Rechargez la montre avant la collecte.") else "")
            val memoryLevel = if (!json.has("lowMemory")) CheckLevel.UNKNOWN else if (json.optBoolean("lowMemory")) CheckLevel.WARNING else CheckLevel.OK
            check("RAM", if (json.has("freeMb")) "${json.optLong("freeMb")} MB" else "—", memoryLevel,
                if (memoryLevel == CheckLevel.WARNING) t("Close unused apps.", "Fermez les applications inutilisées.") else "")
            val thermal = json.optInt("thermalStatus", -1)
            check(t("Temperature", "Température"), when (thermal) {
                0 -> t("Normal", "Normale"); 1, 2 -> t("Elevated", "Élevée"); 3 -> t("High", "Haute")
                4, 5, 6 -> t("Critical", "Critique"); else -> "—"
            }, when (thermal) { 0 -> CheckLevel.OK; 1, 2, 3 -> CheckLevel.WARNING; 4, 5, 6 -> CheckLevel.ERROR; else -> CheckLevel.UNKNOWN },
                if (thermal in 1..6) t("Let the watch cool down.", "Laissez refroidir la montre.") else "")
            json.optJSONObject("writes")?.let { writes ->
                val pending = writes.optLong("pending")
                val failures = writes.optLong("failures")
                val failed = writes.optString("activity") == "ERROR" || writes.optString("wearable") == "ERROR"
                val accepted = writes.optString("activity") == "OK" && writes.optString("wearable") == "OK"
                check(t("Transmission", "Transmission"),
                    t("Pending: ", "En attente : ") + pending + t(" · Failed: ", " · Échecs : ") + failures,
                    when { failed -> CheckLevel.ERROR; pending > 0 || failures > 0 -> CheckLevel.WARNING
                        accepted -> CheckLevel.OK; else -> CheckLevel.UNKNOWN },
                    when { failed -> t("Check Internet and InfluxDB.", "Vérifiez Internet et InfluxDB.")
                        pending > 0 -> t("Keep PEMESA running until writes finish.", "Laissez PEMESA actif jusqu’à la fin des envois.")
                        failures > 0 -> t("Previous write failures. Review the session report.", "Échecs antérieurs. Consultez le bilan de collecte.")
                        else -> "" })
            }
            json.optJSONObject("acquisition")?.let { acquisition ->
                val target = acquisition.optDouble("targetHz", Double.NaN)
                val observed = acquisition.optDouble("observedHz", Double.NaN)
                val running = acquisition.optBoolean("running") && !acquisition.optBoolean("paused")
                val level = if (running) samplingCheckLevel(target, observed) else CheckLevel.UNKNOWN
                check(t("Sampling", "Échantillonnage"),
                    if (running && observed.isFinite()) String.format(java.util.Locale.ROOT, "%.1f / %.0f Hz", observed, target)
                    else t("Not measured", "Non mesuré"), level,
                    if (level == CheckLevel.WARNING) t("Reduce sampling frequency or close unused apps.", "Réduisez la fréquence ou fermez les applications inutilisées.") else "")
            }
        }
    }
    fun status(level: CheckLevel): String = when (level) {
        CheckLevel.OK -> "OK"
        CheckLevel.WARNING -> t("Warning", "Attention")
        CheckLevel.ERROR -> t("Problem", "Problème")
        CheckLevel.UNKNOWN -> t("Not verified", "Non vérifié")
    }
    val errors = checks.count { it.level == CheckLevel.ERROR }
    val warnings = checks.count { it.level == CheckLevel.WARNING }
    val unknown = checks.count { it.level == CheckLevel.UNKNOWN }
    val headline = when {
        busy -> t("Checking…", "Vérification…")
        errors > 0 -> t("$errors problem(s) detected", "$errors problème(s) détecté(s)")
        warnings > 0 -> t("$warnings warning(s)", "$warnings point(s) à vérifier")
        unknown > 0 -> t("Checks incomplete", "Vérifications incomplètes")
        else -> t("All checks passed", "Tous les contrôles sont OK")
    }
    Text(headline, style = MaterialTheme.typography.titleLarge)
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    checks.forEach { row ->
        val color = when (row.level) {
            CheckLevel.ERROR -> MaterialTheme.colorScheme.error
            CheckLevel.WARNING -> androidx.compose.ui.graphics.Color(0xFF965018)
            CheckLevel.OK -> MaterialTheme.colorScheme.primary
            CheckLevel.UNKNOWN -> MaterialTheme.colorScheme.onSurfaceVariant
        }
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(row.name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                Text(status(row.level), color = color, style = MaterialTheme.typography.labelMedium)
            }
            Text(row.value, style = MaterialTheme.typography.bodyMedium)
            if (row.action.isNotBlank()) Text(row.action, color = color, style = MaterialTheme.typography.bodySmall)
        }
        HorizontalDivider()
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(modifier = Modifier.weight(1f), enabled = !busy, onClick = { scope.launch { refresh() } }) {
            Text(t("Refresh", "Actualiser"))
        }
        OutlinedButton(modifier = Modifier.weight(1f), enabled = !busy && checks.isNotEmpty(), onClick = {
            val text = buildString {
                appendLine("PEMESA — " + headline)
                checks.forEach { row ->
                    appendLine("${row.name}: ${row.value} [${status(row.level)}]")
                    if (row.action.isNotBlank()) appendLine(row.action)
                }
            }
            (context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager)?.setPrimaryClip(ClipData.newPlainText("PEMESA diagnostics", text))
            notice = t("Copied", "Copié")
        }) { Text(t("Copy report", "Copier")) }
    }
    if (notice.isNotBlank()) Text(notice, style = MaterialTheme.typography.bodySmall)
}
