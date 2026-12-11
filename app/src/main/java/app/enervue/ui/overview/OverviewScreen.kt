package app.enervue.ui.overview

import androidx.compose.animation.AnimatedVisibility
import kotlinx.coroutines.launch
import app.enervue.ui.appContainer
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material.icons.rounded.Close
import app.enervue.ui.components.ProgressLine
import app.enervue.domain.Insights
import app.enervue.domain.IncidentType
import androidx.compose.material3.Surface
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.expandVertically
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import app.enervue.domain.Analytics
import app.enervue.domain.Faults
import app.enervue.domain.SiteConfig
import app.enervue.domain.SiteStatus
import app.enervue.domain.SolarModel
import app.enervue.ui.components.Fmt
import app.enervue.ui.components.LineChart
import app.enervue.ui.components.LineSeries
import app.enervue.ui.components.MetricTile
import app.enervue.ui.components.Pill
import app.enervue.ui.components.PowerGauge
import app.enervue.ui.components.SectionCard
import app.enervue.ui.components.SkeletonBlock
import app.enervue.ui.theme.EnerVueTheme
import app.enervue.ui.theme.NumberStyle
import kotlin.math.max
import kotlin.math.min

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OverviewScreen(vm: OverviewViewModel, sites: List<SiteConfig>, onSwitchSite: (String) -> Unit) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val c = appContainer()
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(vm) { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { vm.autoRefresh() } }

    PullToRefreshBox(isRefreshing = ui.refreshing, onRefresh = vm::refreshNow, modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().statusBarsPadding(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "header") { Header(ui, sites, onSwitchSite) }
            item(key = "alerts") {
                AlertCard(ui) { keys -> scope.launch { c.siteStore.updatePrefs { it.copy(dismissedAlerts = keys) } } }
            }
            item(key = "hero") { Hero(ui) }
            item(key = "today") { TodayCard(ui) }
            item(key = "chart") { TodayChart(ui) }
            item(key = "month") { MonthCard(ui) }
            item(key = "lifetime") { LifetimeCard(ui) }
        }
    }
}

@Composable
private fun Header(ui: OverviewUi, sites: List<SiteConfig>, onSwitchSite: (String) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(ui.site.name, style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (sites.size > 1) {
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.ExpandMore, contentDescription = "Switch site") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            sites.forEach { s ->
                                DropdownMenuItem(text = { Text(s.name) }, onClick = { menu = false; onSwitchSite(s.sno) })
                            }
                        }
                    }
                }
            }
            Text(
                listOfNotNull(ui.site.model, ui.site.rating, ui.site.dcKw?.let { "${Fmt.num(it)} kWp" }).joinToString(" · ").ifEmpty { ui.site.sno },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            StatusPill(ui.status)
            ui.live?.let {
                Text(
                    "Last packet ${Fmt.ago(it.lastSeenAt)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
    AnimatedVisibility(ui.error != null && ui.live != null, enter = fadeIn(), exit = fadeOut()) {
        Text("⚠ ${ui.error}", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
fun StatusPill(status: SiteStatus) {
    val e = EnerVueTheme.energy
    val (text, color) = when (status) {
        SiteStatus.Loading -> "Connecting" to MaterialTheme.colorScheme.onSurfaceVariant
        SiteStatus.Generating -> "Generating" to e.good
        SiteStatus.Online -> "Online" to e.good
        SiteStatus.Sleeping -> "Sleeping" to MaterialTheme.colorScheme.onSurfaceVariant
        SiteStatus.Offline -> "Offline" to e.critical
        SiteStatus.GridOutage -> "Grid outage" to e.critical
        SiteStatus.Fault -> "Fault" to e.warning
    }
    val animated by animateColorAsState(color, label = "status")
    Pill(text, animated)
}

@Composable
private fun Hero(ui: OverviewUi) {
    val e = EnerVueTheme.energy
    val sample = ui.live?.sample
    val sleeping = ui.status == SiteStatus.Sleeping || ui.status == SiteStatus.Offline
    val ac = if (sleeping) 0.0 else sample?.acPower ?: 0.0
    // Measure against the array size: a 3.3 kWp array on a 5 kW inverter could never fill an inverter-scaled gauge.
    val capacityKw = ui.site.dcKw ?: ui.site.acKw ?: 5.0
    val ratedW = capacityKw * 1000
    val fraction by animateFloatAsState((ac / ratedW).toFloat(), spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessVeryLow), label = "gauge")
    val shown by animateFloatAsState(ac.toFloat(), spring(stiffness = Spring.StiffnessVeryLow), label = "value")

    SectionCard {
        if (ui.live == null) {
            SkeletonBlock(Modifier.fillMaxWidth().height(260.dp))
            return@SectionCard
        }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            PowerGauge(fraction, e.solar, Modifier.size(230.dp))
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val (v, unit) = Fmt.power(shown.toDouble())
                Text(v, style = NumberStyle.copy(fontSize = 48.sp))
                Text(unit, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    "${Fmt.num(ac / ratedW * 100, 0)}% of ${Fmt.num(capacityKw, 1)} ${if (ui.site.dcKw != null) "kWp" else "kW"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        EnergyFlow(ui, ac)
    }
}

@Composable
private fun EnergyFlow(ui: OverviewUi, acW: Double) {
    val e = EnerVueTheme.energy
    val s = ui.live?.sample
    val ratedW = (ui.site.dcKw ?: ui.site.acKw ?: 5.0) * 1000
    val active = acW > 20
    val pv = if (active) s?.pvPower else 0.0
    val efficiency = if (active && pv != null && pv > 100) "${Fmt.num(acW / pv * 100, 0)}%" else "–"
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        FlowNode(Icons.Rounded.WbSunny, e.solar, Fmt.powerText(pv), "Solar")
        FlowLine(active, (acW / ratedW).toFloat(), e.solar, Modifier.weight(1f))
        FlowNode(Icons.Rounded.Bolt, e.ac, efficiency, "Inverter")
        FlowLine(active, (acW / ratedW).toFloat(), e.ac, Modifier.weight(1f))
        FlowNode(Icons.Rounded.Home, e.grid, Fmt.powerText(acW), "To grid")
    }
}

@Composable
private fun FlowNode(icon: ImageVector, color: Color, value: String, caption: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(88.dp)) {
        Box(
            Modifier.size(44.dp),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(44.dp)) { drawCircle(color.copy(alpha = 0.16f)) }
            Icon(icon, contentDescription = null, tint = color)
        }
        Text(value, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.padding(top = 4.dp))
        Text(caption, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

/** Dashed connector whose dashes travel faster as power rises. */
@Composable
private fun FlowLine(active: Boolean, intensity: Float, color: Color, modifier: Modifier) {
    val track = MaterialTheme.colorScheme.outlineVariant
    val period = (2600 - 2000 * intensity.coerceIn(0f, 1f)).toInt()
    val phase by rememberInfiniteTransition(label = "flow").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(max(500, period), easing = LinearEasing)),
        label = "phase",
    )
    Canvas(modifier.height(20.dp).padding(bottom = 30.dp)) {
        val y = size.height / 2
        drawLine(track, Offset(0f, y), Offset(size.width, y), strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
        if (active) {
            val dash = 10.dp.toPx()
            drawLine(
                color,
                Offset(0f, y),
                Offset(size.width, y),
                strokeWidth = 3.dp.toPx(),
                cap = StrokeCap.Round,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, dash), -phase * dash * 2),
            )
        }
    }
}

@Composable
private fun AlertCard(ui: OverviewUi, onDismiss: (Set<String>) -> Unit) {
    val e = EnerVueTheme.energy
    val zone = ui.site.zone
    val s = ui.live?.sample
    val alerts = buildList {
        when (ui.status) {
            SiteStatus.GridOutage -> add(Triple("outage", e.critical, "Grid outage now. The inverter has disconnected until supply returns."))
            SiteStatus.Fault -> add(Triple("fault", e.warning, "Inverter fault: ${s?.faults?.filter { it != "pvuv" }?.joinToString(", ") { Faults.labels.getValue(it) }}"))
            SiteStatus.Offline -> add(Triple("offline", e.critical, "Logger silent since ${ui.live?.let { Fmt.time(it.lastSeenAt, zone) } ?: "–"} (${ui.live?.let { Fmt.ago(it.lastSeenAt) } ?: ""})."))
            else -> Unit
        }
        val gv = s?.gv
        if (gv != null && ui.status in setOf(SiteStatus.Generating, SiteStatus.Online)) {
            val band = ui.site.voltageBand
            if (gv > band.high) add(Triple("volt-high", e.warning, "Grid at ${Fmt.num(gv)} V, above the ${band.name} limit of ${Fmt.num(band.high)} V."))
            if (gv in 50.0..band.low) add(Triple("volt-low", e.warning, "Grid at ${Fmt.num(gv)} V, below the ${band.name} limit of ${Fmt.num(band.low)} V."))
        }
        val temp = s?.temp
        if (temp != null && temp >= ui.site.tempLimitC && ui.status != SiteStatus.Sleeping) {
            add(Triple("temp", e.warning, "Inverter at ${Fmt.num(temp)} °C, above the ${Fmt.num(ui.site.tempLimitC, 0)} °C limit set for this site."))
        }
        val incidents = ui.todayIncidents
        if (incidents.isNotEmpty()) {
            val outages = incidents.count { it.type == IncidentType.GridOutage }
            val trips = incidents.count { it.type == IncidentType.FaultTrip }
            val parts = listOfNotNull(
                outages.takeIf { it > 0 }?.let { "$it grid outage${if (it > 1) "s" else ""}" },
                trips.takeIf { it > 0 }?.let { "$it fault trip${if (it > 1) "s" else ""}" },
            )
            val lost = incidents.sumOf { it.lostKwh }
            add(Triple("incidents-${incidents.size}", e.info, "${parts.joinToString(" and ")} today, ${Fmt.duration(incidents.sumOf { it.durationMin })} offline" + if (lost > 0.05) ", ≈ ${Fmt.num(lost)} kWh lost." else "."))
        }
    }
    val keys = alerts.map { "${ui.today}:${it.first}" }.toSet()
    val dismissible = ui.prefs.alertCardDismissible
    val hidden = dismissible && keys.isNotEmpty() && ui.prefs.dismissedAlerts.containsAll(keys)
    AnimatedVisibility(alerts.isNotEmpty() && !hidden, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
        val tone = alerts.firstOrNull()?.second ?: e.info
        Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = tone.copy(alpha = 0.12f)) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    alerts.forEach { (_, color, text) ->
                        Row(verticalAlignment = Alignment.Top) {
                            Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = color, modifier = Modifier.size(20.dp))
                            Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 10.dp))
                        }
                    }
                }
                if (dismissible) {
                    IconButton(onClick = { onDismiss(keys) }) { Icon(Icons.Rounded.Close, contentDescription = "Dismiss alerts") }
                }
            }
        }
    }
}

@Composable
private fun TodayCard(ui: OverviewUi) {
    val e = EnerVueTheme.energy
    val zone = ui.site.zone
    val today = ui.gen?.todayKwh
    val expected = SolarModel.expectedKwh(ui.today, ui.solar)
    val yesterday = ui.dailyKwh[ui.today.minusDays(1)]
    val week = (1L..7L).mapNotNull { ui.dailyKwh[ui.today.minusDays(it)] }.takeIf { it.isNotEmpty() }?.average()
    val now = System.currentTimeMillis()
    val sunset = Insights.sunset(ui.today, ui.solar)
    val remaining = if (sunset != null && now < sunset) Insights.remainingToday(now, ui.today, ui.solar, today) else null
    fun change(v: Double?) = v?.let { "${if (it >= 0) "+" else "−"}${Fmt.num(kotlin.math.abs(it), 0)}%" } ?: "–"

    SectionCard(title = "Today") {
        if (ui.gen == null) {
            SkeletonBlock(Modifier.fillMaxWidth().height(120.dp)); return@SectionCard
        }
        Row(verticalAlignment = Alignment.Bottom) {
            Text(Fmt.num(today), style = NumberStyle.copy(fontSize = 40.sp))
            Text(" kWh", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 6.dp))
            Spacer(Modifier.weight(1f))
            if (expected != null && today != null) {
                Text(
                    "${Fmt.num(today / expected * 100, 0)}% of clear-sky ${Fmt.num(expected)} kWh",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
        }
        if (expected != null && today != null) ProgressLine((today / expected).toFloat().coerceIn(0f, 1f), e.solar, Modifier.padding(top = 6.dp))
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MiniStat("vs yesterday", change(Insights.change(today, yesterday)), Modifier.weight(1f))
            MiniStat("vs 7-day avg", change(Insights.change(today, week)), Modifier.weight(1f))
            MiniStat("Yield kWh/kWp", ui.site.capacityKw?.let { Fmt.num(today?.div(it), 2) } ?: "–", Modifier.weight(1f))
        }
        if (sunset != null) {
            Text(
                when {
                    remaining != null -> "≈ ${Fmt.num(remaining)} kWh more expected before sunset at ${Fmt.time(sunset, zone)}"
                    now < sunset -> "Sunset at ${Fmt.time(sunset, zone)}"
                    else -> "Sun set at ${Fmt.time(sunset, zone)}"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 12.dp),
            )
        }
    }
}

@Composable
private fun TodayChart(ui: OverviewUi) {
    SectionCard(title = "Power today") {
        if (ui.loading && ui.day.isEmpty()) {
            SkeletonBlock(Modifier.fillMaxWidth().height(220.dp))
        } else if (ui.day.isEmpty()) {
            Text("No telemetry yet today.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            DayPowerChart(ui.day, ui.curve, ui.site.zone)
        }
    }
}

@Composable
private fun MonthCard(ui: OverviewUi) {
    val p = ui.prefs
    val month = ui.gen?.monthKwh
    val finished = ui.dailyKwh.filterKeys { it.year == ui.today.year && it.month == ui.today.month && it.isBefore(ui.today) }.values
    val now = System.currentTimeMillis()
    val remaining = Insights.sunset(ui.today, ui.solar)?.takeIf { now < it }?.let { Insights.remainingToday(now, ui.today, ui.solar, ui.gen?.todayKwh) }
    val projection = Insights.monthProjection(ui.today, month, ui.dailyKwh, remaining)
    SectionCard(title = "This month") {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(Fmt.num(month, 0), style = NumberStyle.copy(fontSize = 32.sp))
            Text(" kWh", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 4.dp))
            Spacer(Modifier.weight(1f))
            Text(
                "≈ ${Fmt.money(month?.times(p.tariffPerKwh), p.currency)} saved",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 6.dp),
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MiniStat("Daily average", if (finished.isEmpty()) "–" else Fmt.kwh(finished.average()), Modifier.weight(1f))
            MiniStat("Month-end estimate", projection?.let { "≈ ${Fmt.num(it, 0)} kWh" } ?: "–", Modifier.weight(1f))
            MiniStat("Est. savings", Fmt.money(projection?.times(p.tariffPerKwh), p.currency), Modifier.weight(1f))
        }
    }
}

@Composable
private fun LifetimeCard(ui: OverviewUi) {
    val lifetime = ui.gen?.totalKwh ?: ui.live?.sample?.lifetimeKwh
    val impact = Analytics.impact(lifetime ?: 0.0, ui.prefs)
    SectionCard(title = "Lifetime", action = {
        ui.firstDate?.let { Text("since ${Fmt.day(it)}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MiniStat("Energy", Fmt.kwh(lifetime, 0), Modifier.weight(1f))
            MiniStat("Saved", Fmt.money(impact.savings, ui.prefs.currency), Modifier.weight(1f))
            MiniStat("CO₂ avoided", "${Fmt.num(impact.co2Kg, 0)} kg", Modifier.weight(1f))
        }
        Text(
            "≈ ${Fmt.num(impact.trees, 1)} tree-years of CO₂ at ${ui.prefs.currency}${Fmt.num(ui.prefs.tariffPerKwh)}/kWh",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 10.dp),
        )
    }
}

@Composable
fun Legend(items: List<Pair<String, Color>>) {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        items.forEach { (label, color) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Canvas(Modifier.size(10.dp)) { drawCircle(color) }
                Text(" $label", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun MiniStat(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
