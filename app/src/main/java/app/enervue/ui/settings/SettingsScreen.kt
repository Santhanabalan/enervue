package app.enervue.ui.settings

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.enervue.BuildConfig
import app.enervue.data.AppState
import app.enervue.domain.SiteConfig
import app.enervue.monitor.MonitorWorker
import app.enervue.monitor.Notifier
import app.enervue.ui.appContainer
import app.enervue.ui.components.Fmt
import app.enervue.ui.components.SectionCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SettingsScreen(appState: AppState, onAddSite: () -> Unit, onAllSitesRemoved: () -> Unit) {
    val c = appContainer()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var editing by remember { mutableStateOf<SiteConfig?>(null) }
    var removing by remember { mutableStateOf<SiteConfig?>(null) }
    var prefDialog by remember { mutableStateOf<PrefField?>(null) }
    var cacheBytes by remember { mutableLongStateOf(-1L) }
    LaunchedEffect(Unit) { cacheBytes = withContext(Dispatchers.IO) { c.telemetry.cachedBytes() } }
    val prefs = appState.prefs

    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(key = "title") { Text("Settings", style = MaterialTheme.typography.headlineSmall) }

        item(key = "sites") {
            SectionCard(title = "Sites") {
                appState.sites.forEachIndexed { i, site ->
                    if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    SiteRow(
                        site = site,
                        active = site.sno == appState.activeSite?.sno,
                        onSelect = { scope.launch { c.siteStore.setActive(site.sno) } },
                        onEdit = { editing = site },
                        onOpen = { context.startActivity(Intent(Intent.ACTION_VIEW, site.sourceUrl.toUri())) },
                        onRemove = { removing = site },
                    )
                }
                Spacer(Modifier.height(8.dp))
                FilledTonalButton(onClick = onAddSite, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Rounded.Add, contentDescription = null)
                    Text("  Add another site")
                }
            }
        }

        item(key = "money") {
            SectionCard(title = "Savings & impact") {
                PrefRow("Electricity tariff", "${prefs.currency}${Fmt.num(prefs.tariffPerKwh, 2)} per kWh") { prefDialog = PrefField.Tariff }
                PrefRow("Currency symbol", prefs.currency) { prefDialog = PrefField.Currency }
                PrefRow("Grid CO₂ intensity", "${Fmt.num(prefs.co2KgPerKwh, 3)} kg/kWh") { prefDialog = PrefField.Co2 }
            }
        }

        item(key = "model") {
            SectionCard(title = "Expected-yield model") {
                val pr = rememberSliderState(value = prefs.performanceRatio.toFloat(), steps = 9, trackRange = 0.5f..1f)
                Text("Performance ratio ${Fmt.num(pr.value.toDouble(), 2)}", style = MaterialTheme.typography.bodyLarge)
                Text(
                    "Share of clear-sky irradiance the array turns into AC power after temperature, wiring, soiling and inverter losses. 0.75–0.85 is typical.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Slider(
                    state = pr,
                    onValueChange = { pr.value = it },
                    onValueChangeFinished = { scope.launch { c.siteStore.updatePrefs { p -> p.copy(performanceRatio = pr.value.toDouble()) } } },
                )
            }
        }

        item(key = "notifications") { NotificationSettings(appState) }

        item(key = "storage") {
            SectionCard(title = "Storage") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Telemetry cache", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            if (cacheBytes < 0) "Calculating…" else "${Fmt.num(cacheBytes / 1024.0 / 1024.0, 1)} MB of finished days kept offline",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = {
                        scope.launch {
                            withContext(Dispatchers.IO) { c.telemetry.clearCache() }
                            cacheBytes = 0
                        }
                    }) { Text("Clear") }
                }
            }
        }

        item(key = "about") {
            Text(
                "EnerVue ${BuildConfig.VERSION_NAME} · Data comes straight from the telemetry API behind your GeoCon dashboard link.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
            )
        }
    }

    editing?.let { site -> EditSiteSheet(site, onDismiss = { editing = null }) { updated -> scope.launch { c.siteStore.upsert(updated); editing = null } } }

    removing?.let { site ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove ${site.name}?") },
            text = { Text("EnerVue will stop monitoring this logger. You can add it again later with its dashboard link.") },
            confirmButton = {
                TextButton(onClick = {
                    val last = appState.sites.size == 1
                    removing = null
                    scope.launch {
                        c.siteStore.remove(site.sno)
                        if (last) onAllSitesRemoved()
                    }
                }) { Text("Remove", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } },
        )
    }

    prefDialog?.let { field ->
        PrefDialog(field, appState, onDismiss = { prefDialog = null }) { value ->
            prefDialog = null
            scope.launch {
                c.siteStore.updatePrefs { p ->
                    when (field) {
                        PrefField.Tariff -> value.toDoubleOrNull()?.takeIf { it >= 0 }?.let { p.copy(tariffPerKwh = it) } ?: p
                        PrefField.Co2 -> value.toDoubleOrNull()?.takeIf { it >= 0 }?.let { p.copy(co2KgPerKwh = it) } ?: p
                        PrefField.Currency -> value.trim().take(4).takeIf { it.isNotEmpty() }?.let { p.copy(currency = it) } ?: p
                    }
                }
            }
        }
    }
}

private enum class PrefField(val title: String, val numeric: Boolean) { Tariff("Tariff per kWh", true), Currency("Currency symbol", false), Co2("kg CO₂ per kWh", true) }

@Composable
private fun SiteRow(site: SiteConfig, active: Boolean, onSelect: () -> Unit, onEdit: () -> Unit, onOpen: () -> Unit, onRemove: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onSelect).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = active, onClick = onSelect)
        Column(Modifier.weight(1f)) {
            Text(site.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(site.sno, site.dcKw?.let { "${Fmt.num(it)} kWp" }, site.apiOrigin.substringAfter("://")).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = onOpen) { Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = "Open GeoCon dashboard") }
        IconButton(onClick = onEdit) { Icon(Icons.Rounded.Edit, contentDescription = "Edit site") }
        IconButton(onClick = onRemove) { Icon(Icons.Rounded.Delete, contentDescription = "Remove site") }
    }
}

@Composable
private fun PrefRow(title: String, value: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun PrefDialog(field: PrefField, appState: AppState, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    val p = appState.prefs
    val initial = when (field) {
        PrefField.Tariff -> p.tariffPerKwh.toString()
        PrefField.Currency -> p.currency
        PrefField.Co2 -> p.co2KgPerKwh.toString()
    }
    // Start with the value selected so typing replaces it.
    var text by remember { mutableStateOf(TextFieldValue(initial, TextRange(0, initial.length))) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(field.title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                modifier = Modifier.focusRequester(focus),
                keyboardOptions = KeyboardOptions(keyboardType = if (field.numeric) KeyboardType.Decimal else KeyboardType.Text, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onSave(text.text) }),
            )
        },
        confirmButton = { TextButton(onClick = { onSave(text.text) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditSiteSheet(site: SiteConfig, onDismiss: () -> Unit, onSave: (SiteConfig) -> Unit) {
    val sheet = rememberBottomSheetState(initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded))
    var name by remember { mutableStateOf(site.name) }
    var dc by remember { mutableStateOf(site.dcKw?.toString().orEmpty()) }
    var ac by remember { mutableStateOf(site.acKw?.toString().orEmpty()) }
    var lat by remember { mutableStateOf(site.lat?.toString().orEmpty()) }
    var lon by remember { mutableStateOf(site.lon?.toString().orEmpty()) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Column(Modifier.padding(horizontal = 20.dp).navigationBarsPadding().padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Edit ${site.name}", style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Display name") }, singleLine = true)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                DecimalField(dc, { dc = it }, "PV array (kWp)", Modifier.weight(1f))
                DecimalField(ac, { ac = it }, "Inverter AC (kW)", Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                DecimalField(lat, { lat = it }, "Latitude", Modifier.weight(1f))
                DecimalField(lon, { lon = it }, "Longitude", Modifier.weight(1f))
            }
            Button(
                onClick = {
                    onSave(
                        site.copy(
                            name = name.trim().ifEmpty { site.sno },
                            dcKw = dc.toDoubleOrNull()?.takeIf { it > 0 },
                            acKw = ac.toDoubleOrNull()?.takeIf { it > 0 },
                            lat = lat.toDoubleOrNull()?.takeIf { it in -90.0..90.0 },
                            lon = lon.toDoubleOrNull()?.takeIf { it in -180.0..180.0 },
                        ),
                    )
                },
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) { Text("Save") }
        }
    }
}

@Composable
private fun DecimalField(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier) {
    OutlinedTextField(
        value = value,
        onValueChange = { v -> onChange(v.filter { it.isDigit() || it == '.' || it == '-' }) },
        modifier = modifier,
        label = { Text(label, maxLines = 1) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
    )
}

@Composable
private fun NotificationSettings(appState: AppState) {
    val c = appContainer()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var granted by remember { mutableStateOf(Notifier.canNotify(context)) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        granted = it
        if (it) MonitorWorker.checkNow(context)
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { granted = Notifier.canNotify(context) }
    }
    val p = appState.prefs
    fun ensurePermission() {
        if (!granted && Build.VERSION.SDK_INT >= 33) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    SectionCard(title = "Notifications") {
        SwitchRow("Outage & fault alerts", "Grid outages, inverter faults and loggers that go silent in daylight", p.alertsEnabled) { on ->
            if (on) ensurePermission()
            scope.launch {
                c.siteStore.updatePrefs { it.copy(alertsEnabled = on) }
                if (on && granted) MonitorWorker.checkNow(context)
            }
        }
        SwitchRow("Daily summary", "Today's generation and savings after sunset", p.dailySummaryEnabled) { on ->
            if (on) ensurePermission()
            scope.launch {
                c.siteStore.updatePrefs { it.copy(dailySummaryEnabled = on) }
                if (on && granted) MonitorWorker.checkNow(context)
            }
        }
        Text(
            "EnerVue checks your sites about every 15 minutes in the background.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
        if (!granted && (p.alertsEnabled || p.dailySummaryEnabled)) {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Notifications are blocked for EnerVue.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
                TextButton(onClick = {
                    context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                }) { Text("Allow") }
            }
        } else if (granted) {
            TextButton(
                onClick = { appState.activeSite?.let { site -> Notifier.test(context, site) } },
                modifier = Modifier.padding(top = 4.dp),
            ) { Text("Send a test notification") }
        }
    }
}

@Composable
private fun SwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
