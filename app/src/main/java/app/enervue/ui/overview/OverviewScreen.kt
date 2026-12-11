package app.enervue.ui.overview

import androidx.compose.animation.AnimatedVisibility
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
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(vm) { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { vm.autoRefresh() } }

    PullToRefreshBox(isRefreshing = ui.refreshing, onRefresh = vm::refreshNow, modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().statusBarsPadding(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "header") { Header(ui, sites, onSwitchSite) }
            item(key = "hero") { Hero(ui) }
            item(key = "kpis") { Kpis(ui) }
            item(key = "intraday") { Intraday(ui, vm::selectDate) }
            item(key = "live") { LiveDetails(ui) }
            item(key = "footer") {
                Text(
                    "Expected values use a clear-sky model for the site location. Treat them as an upper bound.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                )
            }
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
    val ratedW = (ui.site.acKw ?: ui.site.dcKw ?: 5.0) * 1000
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
                    "${Fmt.num(fraction * 100.0, 0)}% of ${Fmt.num(ratedW / 1000, 1)} kW",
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
    val ratedW = (ui.site.acKw ?: 5.0) * 1000
    val active = acW > 20
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        FlowNode(Icons.Rounded.WbSunny, e.solar, Fmt.powerText(if (active) s?.pvPower else 0.0), "PV ${Fmt.num(s?.pvv, 0)} V")
        FlowLine(active, (acW / ratedW).toFloat(), e.solar, Modifier.weight(1f))
        FlowNode(Icons.Rounded.Bolt, e.ac, "${Fmt.num(s?.temp, 1)} °C", "Inverter")
        FlowLine(active, (acW / ratedW).toFloat(), e.ac, Modifier.weight(1f))
        FlowNode(Icons.Rounded.Home, e.grid, Fmt.powerText(acW), "Grid ${Fmt.num(s?.gv, 0)} V")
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
private fun Kpis(ui: OverviewUi) {
    val e = EnerVueTheme.energy
    val g = ui.gen
    val p = ui.prefs
    val todayExpected = SolarModel.expectedKwh(ui.today, ui.solar)
    val lifetime = g?.totalKwh ?: ui.live?.sample?.lifetimeKwh
    val impact = Analytics.impact(lifetime ?: 0.0, p)
    val kwp = ui.site.capacityKw
    val tiles = listOf(
        Triple("Today", Fmt.num(g?.todayKwh), "kWh") to Pair(
            todayExpected?.let { "${Fmt.num(g?.todayKwh?.div(it)?.times(100), 0)}% of clear-sky ${Fmt.num(it)} kWh" } ?: "",
            todayExpected?.let { (g?.todayKwh ?: 0.0) / it },
        ),
        Triple("Yield today", Fmt.num(kwp?.let { g?.todayKwh?.div(it) }, 2), "kWh/kWp") to Pair("Good day in India: 4–5", null),
        Triple("This month", Fmt.num(g?.monthKwh, 0), "kWh") to Pair("≈ ${Fmt.money(g?.monthKwh?.times(p.tariffPerKwh), p.currency)} saved", null),
        Triple("Lifetime", Fmt.num(lifetime, 0), "kWh") to Pair(ui.firstDate?.let { "since ${Fmt.day(it)}" } ?: "", null),
        Triple("Savings", Fmt.money(impact.savings, p.currency), "") to Pair("at ${p.currency}${Fmt.num(p.tariffPerKwh)}/kWh", null),
        Triple("CO₂ avoided", Fmt.num(impact.co2Kg, 0), "kg") to Pair("≈ ${Fmt.num(impact.trees, 1)} tree-years", null),
    )
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        tiles.chunked(2).forEach { row ->
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { (t, extra) ->
                    MetricTile(
                        label = t.first,
                        value = if (g == null) "…" else t.second,
                        unit = t.third,
                        caption = extra.first.ifEmpty { null },
                        progress = extra.second?.toFloat(),
                        accent = e.solar,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                }
            }
        }
    }
}

@Composable
private fun Intraday(ui: OverviewUi, onDate: (java.time.LocalDate) -> Unit) {
    val e = EnerVueTheme.energy
    val zone = ui.site.zone
    val series = remember(ui.day, ui.curve) {
        val xs = FloatArray(ui.day.size) { Analytics.minuteOfDay(ui.day[it].t, zone).toFloat() }
        buildList {
            add(LineSeries("PV", e.solar, xs, FloatArray(ui.day.size) { ui.day[it].pvPower?.toFloat() ?: Float.NaN }, fill = true))
            add(LineSeries("AC", e.ac, xs, FloatArray(ui.day.size) { ui.day[it].acPower?.toFloat() ?: Float.NaN }))
            if (ui.curve.isNotEmpty()) {
                add(LineSeries("Clear-sky", e.expected, FloatArray(ui.curve.size) { ui.curve[it].first.toFloat() }, FloatArray(ui.curve.size) { ui.curve[it].second.toFloat() }, dashed = true, width = 1.5.dp))
            }
        }
    }
    val (xMin, xMax) = remember(ui.day, ui.curve) {
        val daylight = ui.curve.filter { it.second > 0 }.map { it.first }
        val sampleMins = ui.day.map { Analytics.minuteOfDay(it.t, zone) }
        val lo = listOfNotNull(daylight.minOrNull(), sampleMins.minOrNull()).minOrNull() ?: 360
        val hi = listOfNotNull(daylight.maxOrNull(), sampleMins.maxOrNull()).maxOrNull() ?: 1110
        ((lo - 30) / 60 * 60).toFloat() to min(1440, (hi + 89) / 60 * 60).toFloat()
    }
    SectionCard(
        title = if (ui.isToday) "Today" else Fmt.dayLong(ui.date),
        action = {
            IconButton(onClick = { onDate(ui.date.minusDays(1)) }, enabled = ui.firstDate == null || ui.date.isAfter(ui.firstDate)) {
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, contentDescription = "Previous day")
            }
            TextButton(onClick = { onDate(ui.today) }, enabled = !ui.isToday, modifier = Modifier.alpha(if (ui.isToday) 0f else 1f)) { Text("Today") }
            IconButton(onClick = { onDate(ui.date.plusDays(1)) }, enabled = !ui.isToday) {
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = "Next day")
            }
        },
    ) {
        if (ui.loading && ui.day.isEmpty()) {
            SkeletonBlock(Modifier.fillMaxWidth().height(220.dp))
        } else {
            LineChart(
                series = series,
                xMin = xMin,
                xMax = xMax,
                xTicks = (xMin.toInt()..xMax.toInt() step 180).map { it.toFloat() },
                xLabel = { Fmt.minutes(it.toInt()) },
                yLabel = { if (it >= 1000) "${Fmt.num(it / 1000.0, 1)}k" else Fmt.num(it.toDouble(), 0) },
                valueLabel = { _, v -> Fmt.powerText(v.toDouble()) },
            )
        }
        Spacer(Modifier.height(10.dp))
        Legend(listOf("PV (DC)" to e.solar, "AC output" to e.ac) + if (ui.curve.isNotEmpty()) listOf("Clear-sky" to e.expected) else emptyList())
        ui.summary?.let { s ->
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MiniStat("Energy", Fmt.kwh(ui.dayKwh ?: s.integratedKwh), Modifier.weight(1f))
                MiniStat("Peak", "${Fmt.powerText(s.peakW)} · ${Fmt.time(s.peakAt, zone)}", Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MiniStat("Generating", "${Fmt.time(s.firstGenAt, zone)}–${Fmt.time(s.lastGenAt, zone)}", Modifier.weight(1f))
                MiniStat("vs clear-sky", s.expectedKwh?.let { "${Fmt.num((ui.dayKwh ?: s.integratedKwh) / it * 100, 0)}%" } ?: "–", Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MiniStat("Max temp", "${Fmt.num(s.temp.max)} °C", Modifier.weight(1f))
                MiniStat("DC→AC", "${Fmt.num(s.efficiencyPct)}%", Modifier.weight(1f))
            }
        }
        if (!ui.loading && ui.day.isEmpty()) {
            Text("No telemetry for this day.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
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

@Composable
private fun LiveDetails(ui: OverviewUi) {
    val s = ui.live?.sample ?: return
    val e = EnerVueTheme.energy
    SectionCard(title = "Live readings") {
        DetailGroup("PV / DC", listOf("PV voltage" to "${Fmt.num(s.pvv)} V", "PV current" to "${Fmt.num(s.pvi, 2)} A", "PV power" to Fmt.powerText(s.pvPower), "DC bus" to "${Fmt.num(s.dcv)} V"))
        DetailGroup("AC / Grid", listOf("Inverter voltage" to "${Fmt.num(s.iv)} V", "Grid voltage" to "${Fmt.num(s.gv)} V", "Current" to "${Fmt.num(s.ii, 2)} A", "Frequency" to "${Fmt.num(s.gHz, 2)} Hz", "Export" to Fmt.powerText(s.acPower)))
        val faults = s.faults.map { Faults.labels.getValue(it) }
        DetailGroup(
            "Status",
            listOf(
                "Inverter relay" to if (s.inverterRelay) "Closed" else "Open",
                "Grid relay" to if (s.gridRelay) "Closed" else "Open",
                "System" to if (s.systemOn) "On" else "Off",
                "Temperature" to "${Fmt.num(s.temp)} °C",
                "Faults" to faults.ifEmpty { listOf("None") }.joinToString(", "),
            ),
            highlight = { k, _ -> if (k == "Faults" && faults.isNotEmpty()) e.warning else null },
        )
        if (s.extra.isNotEmpty()) {
            DetailGroup("Other channels", s.extra.entries.sortedBy { it.key }.map { it.key to Fmt.num(it.value, 2) })
        }
    }
}

@Composable
private fun DetailGroup(title: String, rows: List<Pair<String, String>>, highlight: (String, String) -> Color? = { _, _ -> null }) {
    Text(title.uppercase(), style = MaterialTheme.typography.labelSmall, color = EnerVueTheme.energy.solar, modifier = Modifier.padding(top = 6.dp, bottom = 4.dp))
    rows.forEach { (k, v) ->
        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
            Text(k, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            Text(v, style = MaterialTheme.typography.bodyMedium, color = highlight(k, v) ?: MaterialTheme.colorScheme.onSurface)
        }
    }
    Spacer(Modifier.height(6.dp))
}
