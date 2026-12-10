package app.enervue.ui.setup

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.enervue.ui.components.Fmt
import app.enervue.ui.components.SectionCard
import app.enervue.ui.components.SunMark
import app.enervue.ui.theme.EnerVueTheme
import kotlinx.coroutines.launch

@Composable
fun SetupScreen(viewModel: SetupViewModel, onDone: () -> Unit, onBack: (() -> Unit)?) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var showHelp by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
                if (onBack != null) {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") }
                }
            }
            SunMark(size = 96.dp)
            Spacer(Modifier.height(12.dp))
            Text(
                if (onBack == null) "Welcome to EnerVue" else "Add a site",
                style = MaterialTheme.typography.headlineMedium,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Paste the GeoCon dashboard link for your solar inverter. EnerVue reads the site details from it and starts monitoring.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(24.dp))

            OutlinedTextField(
                value = state.input,
                onValueChange = viewModel::onInput,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("GeoCon dashboard link") },
                placeholder = { Text("https://…/public/dashWebkitEx?sno=…") },
                leadingIcon = { Icon(Icons.Rounded.Link, contentDescription = null) },
                trailingIcon = {
                    IconButton(onClick = {
                        scope.launch {
                            val text = clipboard.getClipEntry()?.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()
                            if (!text.isNullOrBlank()) viewModel.onInput(text)
                        }
                    }) { Icon(Icons.Rounded.ContentPaste, contentDescription = "Paste link") }
                },
                isError = state.inputError != null,
                supportingText = state.inputError?.let { { Text(it) } },
                maxLines = 4,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                shape = MaterialTheme.shapes.medium,
            )

            TextButton(onClick = { showHelp = !showHelp }, modifier = Modifier.align(Alignment.Start)) {
                Icon(Icons.AutoMirrored.Rounded.HelpOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                Text("  Where do I find this link?")
            }
            AnimatedVisibility(showHelp, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                Text(
                    "Open your inverter's GeoCon dashboard in a browser or the installer's message, then copy the full address. " +
                        "It contains your logger serial (sno) and site details. You can also share the link to EnerVue from any app.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 12.dp),
                )
            }

            AnimatedVisibility(
                visible = state.draft != null,
                enter = fadeIn() + expandVertically(expandFrom = Alignment.Top),
                exit = fadeOut() + shrinkVertically(),
            ) {
                SitePreview(state, viewModel)
            }

            Spacer(Modifier.height(20.dp))
            VerifyArea(state, onVerify = { viewModel.verifyAndSave(onDone) })
            Spacer(Modifier.height(32.dp))
        }
    }
}

@Composable
private fun SitePreview(state: SetupViewModel.UiState, vm: SetupViewModel) {
    val draft = state.draft ?: return
    SectionCard(title = "Site details", modifier = Modifier.animateContentSize()) {
        PreviewRow("Logger serial", draft.sno)
        draft.model?.let { PreviewRow("Inverter", listOfNotNull(it, draft.rating).joinToString(" · ")) }
        draft.address?.let { PreviewRow("Address", it) }
        PreviewRow("API host", draft.apiOrigin.removePrefix("https://").removePrefix("http://"))
        HorizontalDivider(Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
        OutlinedTextField(state.name, vm::onName, Modifier.fillMaxWidth(), label = { Text("Display name") }, singleLine = true)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            NumberField(state.dcKw, vm::onDc, "PV array (kWp)", Modifier.weight(1f))
            NumberField(state.acKw, vm::onAc, "Inverter AC (kW)", Modifier.weight(1f))
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            NumberField(state.lat, vm::onLat, "Latitude", Modifier.weight(1f))
            NumberField(state.lon, vm::onLon, "Longitude", Modifier.weight(1f))
        }
        if (state.lat.isBlank() || state.lon.isBlank() || (state.dcKw.isBlank() && state.acKw.isBlank())) {
            Spacer(Modifier.height(8.dp))
            Text(
                "Capacity and location power the expected-yield and lost-energy analytics. You can add them later.",
                style = MaterialTheme.typography.bodySmall,
                color = EnerVueTheme.energy.warning,
            )
        }
    }
}

@Composable
private fun PreviewRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(0.4f))
        Text(value, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(0.6f), textAlign = TextAlign.End)
    }
}

@Composable
private fun NumberField(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = modifier,
        label = { Text(label, maxLines = 1) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
    )
}

@Composable
private fun VerifyArea(state: SetupViewModel.UiState, onVerify: () -> Unit) {
    AnimatedContent(
        targetState = state.phase,
        transitionSpec = { (fadeIn() + scaleIn(initialScale = 0.92f)) togetherWith fadeOut() },
        contentKey = { it::class },
        label = "verify",
    ) { phase ->
        when (phase) {
            is SetupViewModel.Phase.Verified -> {
                Surface(shape = MaterialTheme.shapes.large, color = EnerVueTheme.energy.good.copy(alpha = 0.12f), modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = EnerVueTheme.energy.good, modifier = Modifier.size(32.dp))
                        Column(Modifier.padding(start = 14.dp)) {
                            Text("Connected to ${phase.site.name}", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Lifetime ${Fmt.kwh(phase.gen.totalKwh, 0)} · last packet ${phase.gen.lastPacketAt?.let { Fmt.ago(it) } ?: "unknown"}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            else -> Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                if (phase is SetupViewModel.Phase.Failed) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 12.dp)) {
                        Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                        Text("  ${phase.message}", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                Button(
                    onClick = onVerify,
                    enabled = state.canVerify,
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                    shape = MaterialTheme.shapes.medium,
                ) {
                    if (phase is SetupViewModel.Phase.Verifying) {
                        CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp, color = MaterialTheme.colorScheme.onPrimary)
                        Text("  Connecting…")
                    } else {
                        Text(if (phase is SetupViewModel.Phase.Failed) "Try again" else "Connect & start monitoring")
                    }
                }
            }
        }
    }
}
