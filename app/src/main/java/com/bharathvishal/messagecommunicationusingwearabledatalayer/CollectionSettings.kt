package com.bharathvishal.messagecommunicationusingwearabledatalayer

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.CancellationException
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
private fun ConfigField(value: String, change: (String) -> Unit, label: String, enabled: Boolean,
                        suggestions: List<String>, historyLabel: String, error: String? = null) {
    var expanded by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth()) {
        OutlinedTextField(value, change, label = { Text(label) }, singleLine = true, enabled = enabled,
            isError = error != null,
            supportingText = if (error != null) { { Text(error) } } else null,
            modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp),
            trailingIcon = if (suggestions.isEmpty()) null else {
                { IconButton(enabled = enabled, onClick = { expanded = true }) {
                    Icon(Icons.Filled.ArrowDropDown, contentDescription = historyLabel)
                } }
            })
        DropdownMenu(expanded = expanded && enabled, onDismissRequest = { expanded = false }) {
            suggestions.take(SERVER_HISTORY_LIMIT).forEach { previous ->
                DropdownMenuItem(text = { Text(previous) }, onClick = { expanded = false; change(previous) })
            }
        }
    }
}

@Composable
internal fun ServerSettings(language: String) {
    val context = LocalContext.current
    val prefs = remember(context) { CollectionPreferences(context) }
    fun t(en: String, fr: String) = if (language == AppLanguage.FRENCH) fr else en
    var url by remember { mutableStateOf(if (prefs.custom) prefs.url else BuildConfig.PEMESA_INFLUX_URL) }
    var org by remember { mutableStateOf(if (prefs.custom) prefs.organization else BuildConfig.PEMESA_INFLUX_ORG) }
    var activity by remember { mutableStateOf(prefs.activity) }
    var wearable by remember { mutableStateOf(prefs.wearable) }
    fun defaultToken(url: String, org: String): String =
        if (validServerUrl(url.trim()) && url.trim() == BuildConfig.PEMESA_INFLUX_URL &&
            org.trim().isNotBlank() && org.trim() == BuildConfig.PEMESA_INFLUX_ORG)
            BuildConfig.PEMESA_INFLUX_TOKEN else ""
    var token by remember { mutableStateOf(if (prefs.hasToken) "" else defaultToken(url, org)) }
    var savedCredential by remember { mutableStateOf("") }
    var savedToken by remember { mutableStateOf(prefs.hasToken) }
    var savedTarget by remember { mutableStateOf(ServerTarget(prefs.url, prefs.organization, prefs.activity, prefs.wearable)) }
    var history by remember { mutableStateOf(ServerHistorySuggestions()) }
    var tokenVisible by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }
    var custom by remember { mutableStateOf(prefs.custom) }
    var editing by remember { mutableStateOf(!prefs.serverConfigured) }
    var busy by remember { mutableStateOf(true) }
    var current by remember { mutableStateOf<PhoneConfigurationView?>(null) }
    var notice by remember { mutableStateOf("") }
    var remoteIssues by remember { mutableStateOf<Map<String, InfluxFieldIssue>>(emptyMap()) }
    val scope = rememberCoroutineScope()
    val target = ServerTarget(url.trim(), org.trim(), activity.trim(), wearable.trim())
    val canKeepToken = savedToken && savedCredential.isNotBlank() && target == savedTarget
    val draftIssues = influxDraftIssues(target.url, target.org, target.activity, target.wearable, canKeepToken || token.isNotBlank())
    val validDraft = draftIssues.isEmpty()
    fun fieldError(key: String): String? = when (draftIssues[key] ?: remoteIssues[key]) {
        InfluxFieldIssue.REQUIRED -> t("Required", "Champ obligatoire")
        InfluxFieldIssue.INVALID_URL -> t("Invalid HTTPS URL", "URL HTTPS incorrecte")
        InfluxFieldIssue.SAME_BUCKET -> t("Use different buckets", "Les buckets doivent être différents")
        InfluxFieldIssue.UNREACHABLE -> t("Server unreachable from watch", "Serveur inaccessible depuis la montre")
        InfluxFieldIssue.TLS -> t("HTTPS certificate error", "Certificat HTTPS invalide")
        InfluxFieldIssue.ENDPOINT -> t("Check InfluxDB URL", "Vérifiez l’URL InfluxDB")
        InfluxFieldIssue.SERVER -> t("Server unavailable", "Serveur indisponible")
        InfluxFieldIssue.CHECK_ORG -> t("Check organization", "Vérifiez l’organisation")
        InfluxFieldIssue.CHECK_TOKEN -> t("Check API token and permissions", "Vérifiez le jeton et les droits")
        InfluxFieldIssue.CHECK_BUCKET -> t("Check bucket name", "Vérifiez le nom du bucket")
        InfluxFieldIssue.BUCKET_DENIED -> t("Write access denied", "Écriture refusée")
        null -> null
    }
    fun clearFieldIssues() { remoteIssues = emptyMap(); notice = "" }
    val confirmed = !busy && !editing && custom && current?.result == "CONFIRMED"
    suspend fun reloadDraft() {
        custom = prefs.custom
        savedCredential = withContext(Dispatchers.IO) { prefs.activeTokenForSettings().orEmpty() }
        savedToken = savedCredential.isNotBlank()
        savedTarget = ServerTarget(prefs.url, prefs.organization, prefs.activity, prefs.wearable)
        url = if (custom) prefs.url else BuildConfig.PEMESA_INFLUX_URL
        org = if (custom) prefs.organization else BuildConfig.PEMESA_INFLUX_ORG
        activity = prefs.activity; wearable = prefs.wearable
        token = if (custom) savedCredential else defaultToken(url, org)
        tokenVisible = false
    }
    fun destinationChanged() {
        clearFieldIssues()
        tokenVisible = false
        val destination = ServerTarget(url.trim(), org.trim(), activity.trim(), wearable.trim())
        token = if (savedToken && destination == savedTarget) savedCredential else defaultToken(url, org)
    }
    suspend fun refreshConfirmation() {
        current = try { ConfigurationSync.inspectLocal(context, ConfigSection.SERVER) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { null }
    }
    LaunchedEffect(Unit) {
        try {
            reloadDraft()
            if (custom && !savedToken) editing = true
            history = withContext(Dispatchers.IO) { prefs.serverHistory() }
            refreshConfirmation()
        } finally { busy = false }
    }
    val status = when {
        busy -> t("Checking / synchronizing…", "Vérification / synchronisation…")
        editing -> t("Configuration to save", "Configuration à enregistrer")
        !custom -> t("Server not configured", "Serveur non configuré")
        confirmed -> t("Watch and InfluxDB confirmed", "Montre et InfluxDB confirmés")
        current?.result == "OFFLINE" -> t("Waiting for the watch", "En attente de la montre")
        current?.result == "NO_WATCH" -> t("No selected watch", "Aucune montre sélectionnée")
        current?.result == "BUSY" -> t("Watch busy — retry after recording", "Montre occupée — réessayez après la collecte")
        else -> t("Configuration not confirmed", "Configuration non confirmée")
    }
    Text(t("Watch configuration", "Configuration de la montre"), style = MaterialTheme.typography.titleLarge)
    Surface(shape = RoundedCornerShape(18.dp),
        color = if (confirmed) Color(0xFFD6EDA5) else Color(0xFFFFE4C2),
        modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(current?.watchName?.takeIf { it.isNotBlank() } ?: t("Selected watch", "Montre sélectionnée"),
                style = MaterialTheme.typography.titleMedium, color = Color(0xFF1E3935))
            Text(status, color = Color(0xFF1E3935))
            if (confirmed) {
                current?.let { value ->
                    if (value.checkedAt > 0) Text(t("Checked at: ", "Vérifié à : ") +
                        java.text.DateFormat.getDateTimeInstance().format(java.util.Date(value.checkedAt)),
                        style = MaterialTheme.typography.bodySmall, color = Color(0xFF1E3935))
                }
            }
        }
    }
    val historyLabel = t("Previous values", "Valeurs précédentes")
    Text("InfluxDB", style = MaterialTheme.typography.titleMedium)
    if (editing) {
        ConfigField(url, { url = it; destinationChanged() }, t("Server HTTPS URL", "URL HTTPS du serveur"), !busy, history.fields["url"].orEmpty(), historyLabel, fieldError("url"))
        ConfigField(org, { org = it; destinationChanged() }, t("Organization", "Organisation"), !busy, history.fields["org"].orEmpty(), historyLabel, fieldError("org"))
        ConfigField(activity, { activity = it; destinationChanged() }, t("Activity bucket", "Bucket activité"), !busy, history.fields["activity"].orEmpty(), historyLabel, fieldError("activity"))
        ConfigField(wearable, { wearable = it; destinationChanged() }, t("Wearable bucket", "Bucket montre"), !busy, history.fields["wearable"].orEmpty(), historyLabel, fieldError("wearable"))
    } else {
        ConfigSummaryLine(t("Server URL", "URL du serveur"), url)
        ConfigSummaryLine(t("Organization", "Organisation"), org)
        ConfigSummaryLine(t("Activity bucket", "Bucket activité"), activity)
        ConfigSummaryLine(t("Wearable bucket", "Bucket montre"), wearable)
    }
    // Always display the actual active token, masked unless the user taps the eye.
    OutlinedTextField(token, { token = it; clearFieldIssues() },
        label = { Text("API Token") }, singleLine = true,
        readOnly = !editing, isError = editing && fieldError("token") != null,
        visualTransformation = if (tokenVisible) VisualTransformation.None else PasswordVisualTransformation(),
        enabled = !busy,
        trailingIcon = {
            IconButton(enabled = !busy, onClick = { tokenVisible = !tokenVisible }) {
                Icon(if (tokenVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                    contentDescription = if (tokenVisible) t("Hide token", "Masquer le jeton") else t("Show token", "Afficher le jeton"))
            }
        },
        supportingText = {
            val error = if (editing) fieldError("token") else null
            if (error != null) Text(error)
            else if (token.isNotBlank()) Text(
                if (token == savedCredential && savedToken) t("Saved token", "Jeton enregistré")
                else if (token == defaultToken(url, org)) t("Default token", "Jeton par défaut")
                else t("API token", "Jeton API"))
        },
        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp))
    val buttonColor = if (confirmed) Color(0xFF287A42) else Color(0xFFC66A16)
    Button(modifier = Modifier.fillMaxWidth(),
        enabled = !busy && (if (editing) validDraft else custom && savedToken && !confirmed),
        colors = ButtonDefaults.buttonColors(containerColor = buttonColor, contentColor = Color.White,
            disabledContainerColor = buttonColor, disabledContentColor = Color.White),
        onClick = {
            val saveDraft = editing
            val draftToken = token.trim()
            busy = true
            current = null
            clearFieldIssues()
            scope.launch {
                try {
                    val ok = !saveDraft || withContext(Dispatchers.IO) {
                        prefs.saveServer(target.url, target.org, target.activity, target.wearable,
                            draftToken)
                    }
                    if (!ok) {
                        notice = t("Could not save. Check settings and re-enter the token.", "Enregistrement impossible. Vérifiez les réglages et ressaisissez le jeton.")
                    } else {
                        reloadDraft()
                        editing = false
                        history = withContext(Dispatchers.IO) { prefs.serverHistory() }
                        var issues = emptyMap<String, InfluxFieldIssue>()
                        val result = ConfigurationSync.saveAndConfirm(context, ConfigSection.SERVER) { issues = it }
                        refreshConfirmation()
                        remoteIssues = issues
                        if (issues.isNotEmpty()) {
                            // Keep the editable form open, and show only field-level hints.
                            editing = true
                            notice = ""
                        } else {
                            notice = if (result == ConfigSyncResult.CONFIRMED) t("Watch and InfluxDB confirmed.", "Montre et InfluxDB confirmés.")
                                else ConfigurationSync.message(result, language == AppLanguage.FRENCH)
                        }
                    }
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { notice = t("Operation failed. Retry.", "Échec de l’opération. Réessayez.") }
                finally { busy = false }
            }
        }) {
        Text(when {
            busy -> t("In progress…", "En cours…")
            else -> t("Save", "Enregistrer")
        })
    }
    if (busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
    if (!editing) {
        OutlinedButton(modifier = Modifier.fillMaxWidth(), enabled = !busy, onClick = {
            busy = true
            scope.launch {
                try { reloadDraft(); editing = true; clearFieldIssues() }
                finally { busy = false }
            }
        }) { Text(t("Edit configuration", "Modifier la configuration")) }
    } else if (custom) {
        OutlinedButton(modifier = Modifier.fillMaxWidth(), enabled = !busy, onClick = {
            busy = true
            scope.launch {
                try { reloadDraft(); editing = !savedToken; clearFieldIssues() }
                finally { busy = false }
            }
        }) { Text(t("Cancel changes", "Annuler les modifications")) }
    }
    if (notice.isNotBlank()) Text(notice)
    Text(t("Save tests both InfluxDB buckets from the watch. Start checks them again.",
        "Save teste les deux buckets InfluxDB depuis la montre. Start les revérifie."),
        style = MaterialTheme.typography.bodySmall)
    OutlinedButton(modifier = Modifier.fillMaxWidth(), enabled = !busy, onClick = {
        url = BuildConfig.PEMESA_INFLUX_URL
        org = BuildConfig.PEMESA_INFLUX_ORG
        activity = "activity"
        wearable = "wearable"
        token = defaultToken(url, org)
        tokenVisible = false
        editing = true
        clearFieldIssues()
        notice = t("Defaults loaded. Press Save.", "Valeurs par défaut chargées. Appuyez sur Save.")
    }) { Text(t("Restore defaults", "Valeurs par défaut")) }
    if (editing) {
        TextButton(enabled = !busy && custom, onClick = { confirmReset = true }) {
            Text(t("Clear server configuration", "Effacer la configuration du serveur"))
        }
    }
    if (confirmReset) AlertDialog(onDismissRequest = { confirmReset = false },
        title = { Text(t("Clear server configuration?", "Effacer la configuration du serveur ?")) },
        text = { Text(t("The saved server and token will be removed.", "Le serveur et le jeton enregistrés seront supprimés.")) },
        confirmButton = { TextButton(onClick = {
            confirmReset = false; busy = true; current = null; clearFieldIssues()
            scope.launch {
                try {
                    val ok = withContext(Dispatchers.IO) { prefs.resetServer() }
                    if (ok) {
                        reloadDraft()
                        editing = true
                        notice = t("Server settings cleared on phone. Press Save after entering new settings.", "Paramètres effacés sur le téléphone. Appuyez sur Enregistrer après avoir saisi les nouveaux réglages.")
                        refreshConfirmation()
                    } else notice = t("Reset failed", "Échec de la réinitialisation")
                } finally { busy = false }
            }
        }) { Text(t("Clear", "Effacer")) } },
        dismissButton = { TextButton(onClick = { confirmReset = false }) { Text(t("Cancel", "Annuler")) } })

}

@Composable
private fun ConfigSummaryLine(label: String, value: String) {
    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
internal fun SensorSettings(language: String) {
    val context = LocalContext.current
    val prefs = remember(context) { CollectionPreferences(context) }
    fun t(en: String, fr: String) = if (language == AppLanguage.FRENCH) fr else en
    var selected by remember { mutableStateOf(prefs.sensors) }
    var notice by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var confirmed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        val view = ConfigurationSync.inspectLocal(context, ConfigSection.SENSORS)
        confirmed = selected == view.sensors && view.result == "CONFIRMED"
    }
    val names = listOf(t("Accelerometer","Accéléromètre"), t("Gyroscope","Gyroscope"), t("Gravity","Gravité"),
        t("Linear acceleration","Accélération linéaire"), t("Rotation vector","Vecteur de rotation"),
        t("Heart rate","Fréquence cardiaque"), t("Steps","Nombre de pas"), t("Light","Luminosité"),
        t("Pressure","Pression"), t("Subjective fatigue","Fatigue subjective"), t("Magnetometer","Magnétomètre"))
    Text(t("Choose signals for the next session. Inertial sampling: ${prefs.hz} Hz.",
        "Choisissez les signaux de la prochaine session. Fréquence inertielle : ${prefs.hz} Hz."))
    val availability = remember(context) { SensorAvailabilityState(context) }
    SensorSelectionControls(language, prefs.hz, names, selected, {
        selected = it
        confirmed = false
        notice = ""
    }, availability, !busy)
    if (selected.isEmpty()) {
        Text(t("Select at least one signal before starting a collection.", "Sélectionnez au moins un signal avant de démarrer une collecte."),
            color = Color(0xFF9A5310), style = MaterialTheme.typography.bodySmall)
    }
    val color = if (confirmed && !busy) Color(0xFF287A42) else Color(0xFFC66A16)
    Button(modifier = Modifier.fillMaxWidth(), enabled = !busy && !confirmed && !availability.checking && validSensorConfiguration(selected),
        colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = Color.White,
            disabledContainerColor = color, disabledContentColor = Color.White), onClick = {
        busy = true
        val snapshot = selected
        scope.launch {
            try {
                val ok = withContext(Dispatchers.IO) { prefs.saveSensors(snapshot) }
                if (ok) {
                    val result = ConfigurationSync.saveAndConfirm(context, ConfigSection.SENSORS)
                    confirmed = result == ConfigSyncResult.CONFIRMED
                    notice = ConfigurationSync.message(result, language == AppLanguage.FRENCH)
                } else notice = t("Save failed","Échec de l’enregistrement")
            } finally { busy = false }
        }
    }) { Text(if (busy) t("In progress…", "En cours…") else t("Save","Enregistrer")) }
    if (notice.isNotEmpty()) Text(notice)
}

/** A sensor capability check is read-only: it neither starts acquisition nor writes to InfluxDB. */
private class SensorAvailabilityState(private val context: Context) {
    var checking by mutableStateOf(false)
    var available by mutableStateOf<Set<String>?>(null)
        private set

    suspend fun refresh(): Set<String>? {
        val target = WatchRegistry(context).target
        available = null
        if (target == null) return null
        val report = runDiagnostics(context, capabilitiesOnly = true)
        val result = report.detail
        val array = result?.optJSONArray("sensors")
        val verified = if (report.code == "OK" && result != null &&
            result.optString("error").isBlank() && array != null &&
            WatchRegistry(context).target == target) {
            (0 until array.length()).map { array.optString(it) }.filter { it in SENSOR_KEYS }.toSet()
        } else null
        available = verified
        return verified
    }
}

@Composable
private fun SensorSelectionControls(language: String, hz: Int, names: List<String>, selected: Set<String>,
                                    onChange: (Set<String>) -> Unit, availability: SensorAvailabilityState,
                                    enabled: Boolean) {
    fun t(en: String, fr: String) = if (language == AppLanguage.FRENCH) fr else en
    val scope = rememberCoroutineScope()
    var warning by remember { mutableStateOf("") }
    val canEdit = enabled && !availability.checking

    fun checkAndEnable(keys: Set<String>) {
        if (!canEdit) return
        val snapshot = selected
        availability.checking = true
        warning = ""
        scope.launch {
            try {
                val available = availability.refresh()
                val allowed = keys.intersect(allSelectableSensors(available))
                val missing = keys - allowed
                onChange(snapshot + allowed)
                warning = when {
                    available == null -> t("Watch unavailable. Selection saved as a draft; sensor availability is not verified.",
                        "Montre indisponible. Sélection provisoire : disponibilité des capteurs non vérifiée.")
                    missing.isNotEmpty() -> t("Not activated (absent or permission missing): ", "Non activés (absents ou autorisation manquante) : ") +
                        SENSOR_KEYS.mapIndexedNotNull { i, key -> names[i].takeIf { key in missing } }.joinToString(", ")
                    else -> ""
                }
            } finally { availability.checking = false }
        }
    }

    LaunchedEffect(availability) {
        availability.checking = true
        try { availability.refresh() } finally { availability.checking = false }
    }
    if (availability.checking) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        Text(t("Checking sensors on the watch…", "Vérification des capteurs sur la montre…"), style = MaterialTheme.typography.bodySmall)
    } else if (availability.available == null) {
        Text(t("Sensor availability not verified. Connect and open PEMESA on the watch.",
            "Disponibilité non vérifiée. Connectez la montre et ouvrez PEMESA."),
            color = Color(0xFF9A5310), style = MaterialTheme.typography.bodySmall)
    }
    val available = availability.available
    val selectable = allSelectableSensors(available)
    val allEnabled = selectable.isNotEmpty() && selected.containsAll(selectable)
    Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surface) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(t("All sensors", "Tous les capteurs"), modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium)
            Switch(checked = allEnabled, enabled = canEdit, onCheckedChange = { checked ->
                warning = ""
                if (checked) checkAndEnable(SENSOR_KEYS.toSet()) else onChange(emptySet())
            })
        }
    }
    HorizontalDivider()
    SENSOR_KEYS.forEachIndexed { index, key ->
        val verified = key == "fatigue" || available?.contains(key) == true
        val unavailable = key != "fatigue" && available != null && key !in available
        Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surface) {
            Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(names[index], style = MaterialTheme.typography.bodyLarge)
                    Text(if (index < 5 || key == "magnetometer") "$hz Hz" else if (key == "fatigue") t("Manual", "Manuel") else t("Sensor events", "Événements du capteur"),
                        style = MaterialTheme.typography.bodySmall)
                    if (key != "fatigue") Text(when {
                        availability.checking -> t("Checking…", "Vérification…")
                        unavailable -> t("Unavailable or permission missing", "Indisponible ou autorisation manquante")
                        verified -> t("Available", "Disponible")
                        else -> t("Not verified", "Non vérifié")
                    }, color = when {
                        unavailable -> MaterialTheme.colorScheme.error
                        verified && !availability.checking -> Color(0xFF287A42)
                        else -> Color(0xFF9A5310)
                    }, style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = key in selected, enabled = canEdit, onCheckedChange = { checked ->
                    warning = ""
                    if (!checked) onChange(selected - key)
                    else if (key == "fatigue") onChange(selected + key)
                    else checkAndEnable(setOf(key))
                })
            }
        }
    }
    if (available != null && (selected - available - "fatigue").isNotEmpty()) {
        Text(t("Some previously selected sensors are unavailable. Disable them or check watch permissions before recording.",
            "Certains capteurs déjà sélectionnés sont indisponibles. Désactivez-les ou vérifiez les autorisations de la montre avant la collecte."),
            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    }
    if (warning.isNotBlank()) Text(warning, color = Color(0xFF9A5310))
}
