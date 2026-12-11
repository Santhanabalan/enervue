package app.enervue.ui.live

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import app.enervue.domain.Analytics
import app.enervue.domain.Faults
import app.enervue.ui.components.Fmt
import app.enervue.ui.components.SectionCard
import app.enervue.ui.components.SkeletonBlock
import app.enervue.ui.overview.OverviewViewModel
import app.enervue.ui.overview.StatusPill
import app.enervue.ui.theme.EnerVueTheme

private data class Reading(val label: String, val value: String, val color: Color? = null)

/** Every live channel from the latest packet, grouped, with out-of-range values highlighted. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LiveScreen(vm: OverviewViewModel) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(vm) { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { vm.autoRefresh() } }
    val e = EnerVueTheme.energy
    val warn = e.warning
    val live = ui.live
    val s = live?.sample
    val zone = ui.site.zone

    PullToRefreshBox(isRefreshing = ui.refreshing, onRefresh = vm::refreshNow, modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize().statusBarsPadding(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "title") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Live", style = MaterialTheme.typography.headlineSmall)
                        Text(
                            live?.let { "Packet at ${Fmt.dayTime(it.sample.t, zone)} · ${Fmt.ago(it.lastSeenAt)}" } ?: "Waiting for the logger…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    StatusPill(ui.status)
                }
            }
            if (s == null) {
                item(key = "skeleton") { SkeletonBlock(Modifier.fillMaxWidth().height(320.dp)) }
                return@LazyColumn
            }

            val ratedW = ui.site.acKw?.times(1000)
            val pv = s.pvPower
            val ac = s.acPower
            val band = ui.site.voltageBand
            val gvBad = s.gv != null && s.gv !in band
            val hot = (s.temp ?: 0.0) >= ui.site.tempLimitC
            val hzBad = s.gHz != null && s.gHz > 40 && s.gHz !in Analytics.GRID_HZ_LOW..Analytics.GRID_HZ_HIGH
            val faults = s.faults.map { Faults.labels.getValue(it) }

            item(key = "power") {
                Group(
                    "Power",
                    listOf(
                        Reading("PV (DC) power", Fmt.powerText(pv)),
                        Reading("AC output", Fmt.powerText(ac)),
                        Reading("Conversion efficiency", if (pv != null && ac != null && pv > 100) "${Fmt.num(ac / pv * 100)}%" else "–"),
                        Reading("Load on inverter", if (ratedW != null && ac != null) "${Fmt.num(ac / ratedW * 100, 0)}% of ${Fmt.num(ratedW / 1000)} kW" else "–"),
                    ),
                )
            }
            item(key = "pv") {
                Group(
                    "Solar array",
                    listOf(
                        Reading("PV voltage", "${Fmt.num(s.pvv)} V"),
                        Reading("PV current", "${Fmt.num(s.pvi, 2)} A"),
                        Reading("DC bus voltage", "${Fmt.num(s.dcv)} V"),
                    ),
                )
            }
            item(key = "grid") {
                Group(
                    "Grid",
                    listOf(
                        Reading("Grid voltage", "${Fmt.num(s.gv)} V", if (gvBad) warn else null),
                        Reading("Grid frequency", "${Fmt.num(s.gHz, 2)} Hz", if (hzBad) warn else null),
                        Reading("Inverter output voltage", "${Fmt.num(s.iv)} V"),
                        Reading("Inverter output frequency", "${Fmt.num(s.iHz, 2)} Hz"),
                        Reading("Output current", "${Fmt.num(s.ii, 2)} A"),
                    ),
                    note = when {
                        s.gv != null && s.gv < 50 -> "Grid voltage is 0 V: the utility supply is down."
                        s.gv != null && s.gv > band.high -> "Above the ${band.name} limit of ${Fmt.num(band.high)} V (${band.basis})."
                        gvBad -> "Below the ${band.name} limit of ${Fmt.num(band.low)} V (${band.basis})."
                        else -> null
                    },
                )
            }
            item(key = "inverter") {
                Group(
                    "Inverter",
                    listOf(
                        Reading("Temperature", "${Fmt.num(s.temp)} °C", if (hot) warn else null),
                        Reading("System", if (s.systemOn) "On" else "Off", if (!s.systemOn) warn else null),
                        Reading("Inverter relay", if (s.inverterRelay) "Closed" else "Open"),
                        Reading("Grid relay", if (s.gridRelay) "Closed" else "Open"),
                        Reading("Faults", faults.ifEmpty { listOf("None") }.joinToString(", "), if (faults.isNotEmpty()) warn else e.good),
                    ),
                    note = if (hot) "Above the ${Fmt.num(ui.site.tempLimitC, 0)} °C limit set for this site." else null,
                )
            }
            item(key = "energy") {
                Group(
                    "Energy",
                    listOf(
                        Reading("Today", Fmt.kwh(ui.gen?.todayKwh)),
                        Reading("This month", Fmt.kwh(ui.gen?.monthKwh, 0)),
                        Reading("Lifetime counter", Fmt.kwh(s.lifetimeKwh, 0)),
                        Reading("Inverter rating", live.ratingLabel ?: ui.site.rating ?: "–"),
                    ),
                )
            }
            if (s.extra.isNotEmpty()) {
                item(key = "extra") {
                    Group("Other channels", s.extra.entries.sortedBy { it.key }.map { Reading(it.key, Fmt.num(it.value, 2)) })
                }
            }
        }
    }
}

@Composable
private fun Group(title: String, rows: List<Reading>, note: String? = null) {
    SectionCard(title = title) {
        rows.forEach { r ->
            Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(r.label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                Text(r.value, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, color = r.color ?: MaterialTheme.colorScheme.onSurface)
            }
        }
        if (note != null) {
            Spacer(Modifier.height(6.dp))
            Text(note, style = MaterialTheme.typography.bodySmall, color = EnerVueTheme.energy.warning)
        }
    }
}
