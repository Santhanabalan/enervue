package app.enervue.ui.events

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.PowerOff
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.enervue.domain.Analytics
import app.enervue.domain.Incident
import app.enervue.domain.IncidentType
import app.enervue.ui.components.Fmt
import app.enervue.ui.components.MetricTile
import app.enervue.ui.components.ProgressLine
import app.enervue.ui.components.SectionCard
import app.enervue.ui.components.SkeletonBlock
import app.enervue.ui.history.HistoryViewModel
import app.enervue.ui.history.RangeBar
import app.enervue.ui.theme.EnerVueTheme

private enum class EventFilter(val label: String) { All("All"), Outages("Grid outages"), Faults("Fault trips"), Info("Info") }

@Composable
fun EventsScreen(vm: HistoryViewModel) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    LaunchedEffect(vm) { vm.start() }
    var filter by rememberSaveable { mutableStateOf(EventFilter.All) }
    val s = ui.samples
    val zone = ui.site.zone
    val incidents = remember(s, filter) {
        s?.incidents.orEmpty().filter {
            when (filter) {
                EventFilter.All -> true
                EventFilter.Outages -> it.type == IncidentType.GridOutage
                EventFilter.Faults -> it.type == IncidentType.FaultTrip
                EventFilter.Info -> it.type == IncidentType.DuskShutdown
            }
        }.groupBy { Analytics.dateOf(it.start, zone) }
    }

    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "title") { Text("Events", style = MaterialTheme.typography.headlineSmall) }
        item(key = "range") { RangeBar(ui, vm) }
        if (s == null) {
            item(key = "skeleton") { SkeletonBlock(Modifier.fillMaxWidth().height(240.dp)) }
            return@LazyColumn
        }
        item(key = "summary") {
            val p = ui.prefs
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MetricTile("Grid outages", s.outages.toString(), "", Modifier.weight(1f).fillMaxHeight(), caption = "utility supply lost")
                    MetricTile("Fault trips", s.faultTrips.toString(), "", Modifier.weight(1f).fillMaxHeight(), caption = "inverter protection")
                }
                Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MetricTile("Offline", Fmt.num(s.offlineMinutes / 60.0, 1), "h", Modifier.weight(1f).fillMaxHeight(), caption = "in daylight")
                    MetricTile("Energy lost", Fmt.num(s.lostKwh, 1), "kWh", Modifier.weight(1f).fillMaxHeight(), caption = "≈ ${Fmt.money(s.lostKwh * p.tariffPerKwh, p.currency)}")
                }
            }
        }
        item(key = "filters") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                EventFilter.entries.forEach { f -> FilterChip(selected = filter == f, onClick = { filter = f }, label = { Text(f.label) }) }
            }
        }
        if (incidents.isEmpty()) {
            item(key = "empty") {
                SectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = EnerVueTheme.energy.good)
                        Text("  No events in this range.", style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        }
        incidents.forEach { (date, list) ->
            stickyHeader(key = "h-$date") {
                Text(
                    Fmt.dayLong(date),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).padding(vertical = 6.dp),
                )
            }
            items(list, key = { "i-${it.type}-${it.start}" }) { IncidentCard(it, zone, Modifier.animateItem()) }
        }
        item(key = "dq") {
            SectionCard(title = "Logger uptime", modifier = Modifier.padding(top = 8.dp)) {
                Text(
                    "Packets received vs expected during daylight (one every 15 minutes).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 10.dp),
                )
                s.dataQuality.reversed().forEach { d ->
                    val color = when {
                        d.completenessPct >= 90 -> EnerVueTheme.energy.good
                        d.completenessPct >= 70 -> EnerVueTheme.energy.warning
                        else -> EnerVueTheme.energy.critical
                    }
                    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(Fmt.day(d.date), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(64.dp))
                        ProgressLine((d.completenessPct / 100).toFloat(), color, Modifier.weight(1f))
                        Text(
                            "${Fmt.num(d.completenessPct, 0)}% · gap ${d.maxGapMin}m",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 10.dp).width(96.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun IncidentCard(i: Incident, zone: java.time.ZoneId, modifier: Modifier = Modifier) {
    val e = EnerVueTheme.energy
    val (icon, color) = when (i.type) {
        IncidentType.GridOutage -> Icons.Rounded.PowerOff to e.critical
        IncidentType.FaultTrip -> Icons.Rounded.Warning to e.warning
        IncidentType.DuskShutdown -> Icons.Rounded.NightsStay to e.info
    }
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.padding(14.dp)) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(color.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(i.type.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Text(if (i.ongoing) "ongoing" else Fmt.duration(i.durationMin), style = MaterialTheme.typography.labelLarge, color = color)
                }
                Text(
                    "${Fmt.time(i.start, zone)} – ${if (i.ongoing) "now" else Fmt.time(i.end, zone)}" + if (i.lostKwh > 0.005) " · ≈ ${Fmt.num(i.lostKwh, 2)} kWh lost" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val flags = i.flags.filterNot { i.type == IncidentType.GridOutage && it in setOf("Grid relay open", "Inverter off") }
                if (flags.isNotEmpty()) {
                    Text(flags.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f), modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
    }
}
