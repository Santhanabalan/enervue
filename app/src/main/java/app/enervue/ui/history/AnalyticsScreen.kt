package app.enervue.ui.history

import android.content.Context
import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.enervue.domain.Analytics
import app.enervue.domain.GridStandard
import app.enervue.ui.overview.DayStats
import app.enervue.ui.overview.DayPowerChart
import app.enervue.domain.SolarSite
import app.enervue.domain.SolarModel
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import app.enervue.domain.SiteConfig
import app.enervue.ui.components.BarChart
import app.enervue.ui.components.BarDatum
import app.enervue.ui.components.Fmt
import app.enervue.ui.components.HeatmapChart
import app.enervue.ui.components.LineChart
import app.enervue.ui.components.LineSeries
import app.enervue.ui.components.MetricTile
import app.enervue.ui.components.ScatterChart
import app.enervue.ui.components.SectionCard
import app.enervue.ui.components.SkeletonBlock
import app.enervue.ui.overview.Legend
import app.enervue.ui.overview.MiniStat
import app.enervue.ui.theme.EnerVueTheme
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun RangeBar(ui: HistoryUi, vm: HistoryViewModel, extraActions: @Composable () -> Unit = {}) {
    var picker by remember { mutableStateOf(false) }
    Column {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            RangePreset.entries.filter { it != RangePreset.Custom }.forEach { p ->
                FilterChip(selected = ui.preset == p, onClick = { vm.selectPreset(p) }, label = { Text(p.label) })
            }
            FilterChip(
                selected = ui.preset == RangePreset.Custom,
                onClick = { picker = true },
                label = { Text(if (ui.preset == RangePreset.Custom) "${Fmt.day(ui.from)} – ${Fmt.day(ui.to)}" else "Custom") },
                leadingIcon = { Icon(Icons.Rounded.DateRange, contentDescription = null) },
            )
            extraActions()
        }
        Text(
            "${Fmt.dayLong(ui.from)} – ${Fmt.dayLong(ui.to)}" + (ui.samples?.let { " · ${Fmt.num(it.sampleCount.toDouble(), 0)} samples" } ?: ""),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
        AnimatedVisibility(ui.progress != null, enter = fadeIn(), exit = fadeOut()) {
            LinearProgressIndicator(
                progress = { ui.progress ?: 0f },
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                gapSize = 0.dp,
                drawStopIndicator = {},
            )
        }
        ui.error?.let { Text("⚠ $it", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp)) }
    }
    if (picker) RangePickerDialog(ui, onDismiss = { picker = false }) { from, to -> picker = false; vm.selectCustom(from, to) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RangePickerDialog(ui: HistoryUi, onDismiss: () -> Unit, onPick: (LocalDate, LocalDate) -> Unit) {
    val toMillis = { d: LocalDate -> d.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() }
    val state = rememberDateRangePickerState(initialSelectedStartDateMillis = toMillis(ui.from), initialSelectedEndDateMillis = toMillis(ui.to))
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                enabled = state.selectedStartDateMillis != null,
                onClick = {
                    val from = Instant.ofEpochMilli(state.selectedStartDateMillis!!).atZone(ZoneOffset.UTC).toLocalDate()
                    val to = state.selectedEndDateMillis?.let { Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() } ?: from
                    onPick(from, to)
                },
            ) { Text("Apply") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    ) {
        DateRangePicker(state = state, modifier = Modifier.height(520.dp), showModeToggle = false)
    }
}

@Composable
fun AnalyticsScreen(vm: HistoryViewModel) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    LaunchedEffect(vm) { vm.start() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(key = "title") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Analytics", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                IconButton(onClick = vm::refresh) { Icon(Icons.Rounded.Refresh, contentDescription = "Refresh") }
                IconButton(
                    onClick = { scope.launch { shareCsv(context, ui.site, vm) } },
                    enabled = ui.samples != null,
                ) { Icon(Icons.Rounded.Share, contentDescription = "Export CSV") }
            }
        }
        item(key = "range") { RangeBar(ui, vm) }
        item(key = "kpis") { RangeKpis(ui) }
        item(key = "daily") { DailyChart(ui, vm::selectDay) }
        item(key = "day") { DayView(ui, vm) }
        item(key = "year") { YearChart(ui, vm) }
        sampleSections(ui)
    }
}

@Composable
private fun RangeKpis(ui: HistoryUi) {
    val e = ui.energy
    val s = ui.samples
    val p = ui.prefs
    val impact = Analytics.impact(e?.total ?: 0.0, p)
    val tiles = buildList {
        add(KpiSpec("Energy", Fmt.num(e?.total, 0), "kWh", "${e?.generatingDays ?: 0} generating days"))
        val avg = e?.let { if (it.generatingDays > 0) it.total / it.generatingDays else null }
        add(KpiSpec("Avg per day", Fmt.num(avg, 1), "kWh", ui.site.capacityKw?.let { kw -> "${Fmt.num(avg?.div(kw), 2)} kWh/kWp" }))
        add(KpiSpec("Best day", Fmt.num(e?.best?.second, 0), "kWh", e?.best?.first?.let(Fmt::day)))
        add(KpiSpec("Worst day", Fmt.num(e?.worst?.second, 0), "kWh", e?.worst?.first?.let(Fmt::day)))
        val idx = e?.expectedTotal?.takeIf { it > 0 }?.let { e.total / it * 100 }
        add(KpiSpec("Clear-sky index", Fmt.num(idx, 0), "%", e?.expectedTotal?.let { "of ${Fmt.num(it, 0)} kWh potential" }, idx?.div(100)))
        add(KpiSpec("Logger uptime", Fmt.num(s?.uptimePct, 0), "%", "packets vs expected", s?.uptimePct?.div(100)))
        add(KpiSpec("Capacity factor", Fmt.num(e?.cuf, 1), "%", "CUF over ${Fmt.num(e?.cufDays, 1)} days"))
        add(KpiSpec("DC→AC", Fmt.num(s?.avgEfficiency, 1), "%", "average inverter efficiency"))
        add(KpiSpec("Peak output", Fmt.power(s?.peak?.peakW).first, Fmt.power(s?.peak?.peakW).second, s?.peak?.peakAt?.let { Fmt.dayTime(it, ui.site.zone) }))
        add(KpiSpec("Savings", Fmt.money(impact.savings, p.currency), "", "${Fmt.num(impact.co2Kg, 0)} kg CO₂ avoided"))
        add(KpiSpec("Grid outages", s?.outages?.toString() ?: "…", "", s?.let { "${Fmt.duration(it.offlineMinutes)} offline in daylight" }))
        add(KpiSpec("Energy lost", Fmt.num(s?.lostKwh, 1), "kWh", s?.let { "≈ ${Fmt.money(it.lostKwh * p.tariffPerKwh, p.currency)}" }))
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        tiles.chunked(2).forEach { row ->
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { k ->
                    MetricTile(k.label, if (e == null) "…" else k.value, k.unit, Modifier.weight(1f).fillMaxHeight(), caption = k.caption, progress = k.progress?.toFloat(), accent = EnerVueTheme.energy.solar)
                }
            }
        }
    }
}

private data class KpiSpec(val label: String, val value: String, val unit: String, val caption: String?, val progress: Double? = null)

@Composable
private fun DailyChart(ui: HistoryUi, onDay: (LocalDate) -> Unit) {
    val en = EnerVueTheme.energy
    val e = ui.energy
    SectionCard(title = "Daily generation") {
        if (e == null) {
            SkeletonBlock(Modifier.fillMaxWidth().height(220.dp)); return@SectionCard
        }
        val bars = remember(e) {
            e.days.mapIndexed { i, d ->
                val v = e.kwh[i]
                val exp = e.expected[i]
                val idx = if (v != null && exp != null && exp > 0) v / exp * 100 else null
                BarDatum(Fmt.day(d), v?.toFloat(), if (idx != null && idx < 50) en.critical else en.solar, idx?.let { "${Fmt.num(it, 0)}% of clear-sky" } ?: "")
            }
        }
        BarChart(
            bars = bars,
            overlay = if (e.expectedTotal != null) e.expected.map { it?.toFloat() } else null,
            overlayColor = en.expected,
            overlayLabel = "Clear-sky",
            trend = e.trend?.let { it.slope.toFloat() to it.intercept.toFloat() },
            trendColor = en.grid,
            valueLabel = { "${Fmt.num(it.toDouble(), 1)} kWh" },
            highlighted = ui.selectedDay?.let { e.days.indexOf(it) } ?: -1,
            onBarTap = { i -> e.days.getOrNull(i)?.let(onDay) },
        )
        Spacer(Modifier.height(8.dp))
        Legend(listOf("Actual" to en.solar, "< 50% of clear-sky" to en.critical, "Clear-sky" to en.expected, "Trend" to en.grid))
        e.trend?.let {
            Text(
                "Trend ${if (it.slope >= 0) "+" else ""}${Fmt.num(it.slope, 2)} kWh/day. Red bars point to cloudy days or outages. Tap a bar to see that day below.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

@Composable
private fun DayView(ui: HistoryUi, vm: HistoryViewModel) {
    val day = ui.selectedDay ?: return
    val zone = ui.site.zone
    val samples = remember(ui.samples, day) { vm.samples().filter { Analytics.dateOf(it.t, zone) == day } }
    val curve = remember(day, ui.site, ui.prefs) { SolarSite.of(ui.site, ui.prefs).let { if (it.canModel) SolarModel.curve(day, it, 10) else emptyList() } }
    val kwh = ui.energy?.let { e -> e.kwh.getOrNull(e.days.indexOf(day)) }
    val summary = ui.samples?.summaries?.get(day)
    SectionCard(
        title = Fmt.dayLong(day),
        action = {
            IconButton(onClick = { vm.selectDay(day.minusDays(1)) }, enabled = day.isAfter(ui.from)) {
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, contentDescription = "Previous day")
            }
            IconButton(onClick = { vm.selectDay(day.plusDays(1)) }, enabled = day.isBefore(ui.to)) {
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = "Next day")
            }
        },
    ) {
        when {
            ui.samples == null -> SkeletonBlock(Modifier.fillMaxWidth().height(220.dp))
            samples.isEmpty() -> Text("No telemetry for this day.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            else -> {
                DayPowerChart(samples, curve, zone)
                summary?.let {
                    Spacer(Modifier.height(12.dp))
                    DayStats(it, kwh, zone)
                }
            }
        }
    }
}

@Composable
private fun YearChart(ui: HistoryUi, vm: HistoryViewModel) {
    val en = EnerVueTheme.energy
    val y = ui.year
    SectionCard(
        title = "Monthly · ${y?.year ?: ""}",
        action = {
            val first = ui.firstDate?.year ?: y?.year
            TextButton(onClick = { y?.let { vm.loadYear(it.year - 1) } }, enabled = y != null && first != null && y.year > first) { Text("‹") }
            TextButton(onClick = { y?.let { vm.loadYear(it.year + 1) } }, enabled = y != null && y.year < LocalDate.now(ui.site.zone).year) { Text("›") }
        },
    ) {
        if (y == null) {
            SkeletonBlock(Modifier.fillMaxWidth().height(200.dp)); return@SectionCard
        }
        val bars = remember(y) { y.labels.mapIndexed { i, l -> BarDatum(l.take(3), y.kwh.getOrNull(i)?.toFloat(), en.solar) } }
        BarChart(
            bars = bars,
            height = 200.dp,
            overlay = ui.yearExpected.takeIf { l -> l.any { it != null } }?.map { it?.toFloat() },
            overlayColor = en.expected,
            overlayLabel = "Potential",
            valueLabel = { "${Fmt.num(it.toDouble(), 0)} kWh" },
        )
    }
}

private fun LazyListScope.sampleSections(ui: HistoryUi) {
    val s = ui.samples
    if (s == null) {
        item(key = "skeleton") { SkeletonBlock(Modifier.fillMaxWidth().height(260.dp)) }
        return
    }
    item(key = "heatmap") {
        val en = EnerVueTheme.energy
        SectionCard(title = "Power heatmap") {
            HeatmapChart(
                rows = s.heatmap.cells,
                rowLabels = s.heatmap.days.map(Fmt::day),
                slotMinutes = s.heatmap.slotMinutes,
                maxValue = ((ui.site.acKw ?: ui.site.dcKw ?: 5.0) * 1000 * 0.8).toFloat(),
                ramp = en.heat,
            )
            Text("Each cell is the peak output in a 30-minute slot. Gaps show outages or missing packets.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
        }
    }
    item(key = "hourly") {
        val en = EnerVueTheme.energy
        SectionCard(title = "Average hourly profile") {
            val hours = s.hourly.filter { it.hour in 5..19 }
            BarChart(
                bars = hours.map { BarDatum("%02d".format(it.hour), it.avgW?.toFloat(), en.solar) },
                overlay = hours.map { it.maxW?.toFloat() },
                overlayColor = en.ac,
                overlayLabel = "Max",
                valueLabel = { Fmt.powerText(it.toDouble()) },
                yLabel = { if (it >= 1000) "${Fmt.num(it / 1000.0, 1)}k" else Fmt.num(it.toDouble(), 0) },
            )
            Legend(listOf("Average" to en.solar, "Maximum" to en.ac))
        }
    }
    item(key = "efficiency") {
        SectionCard(title = "Inverter efficiency") {
            ScatterChart(s.efficiency, EnerVueTheme.energy.ac, yMin = 60f, yMax = 100f, yLabel = { "${it.toInt()}%" }, xLabel = { "${Fmt.num(it / 1000.0, 1)}k" })
            Text("DC→AC efficiency against PV power. It should flatten above ~90% once output passes 1–2 kW.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    item(key = "thermal") {
        SectionCard(title = "Temperature vs output") {
            ScatterChart(s.thermal, EnerVueTheme.energy.critical, yMin = 20f, yLabel = { "${it.toInt()}°" }, xLabel = { "${Fmt.num(it / 1000.0, 1)}k" })
            Text("Inverter temperature against AC output. A rising cloud at the same output can mean poor ventilation.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    item(key = "grid") { GridCard(ui) }
    item(key = "pv") {
        val en = EnerVueTheme.energy
        SectionCard(title = "PV string voltage") {
            TimeSeriesChart(ui, listOf(LineSeries("PV", en.solar, s.pvVoltage.first, s.pvVoltage.second, width = 1.2.dp)), unit = "V")
        }
    }
    item(key = "table-title") { Text("Daily breakdown", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 6.dp)) }
    val days = ui.energy?.days.orEmpty().reversed()
    items(days, key = { "row-$it" }) { d -> DayRow(ui, d) }
}

@Composable
private fun GridCard(ui: HistoryUi) {
    val s = ui.samples ?: return
    val en = EnerVueTheme.energy
    val band = ui.site.voltageBand
    SectionCard(title = "Grid quality") {
        TimeSeriesChart(
            ui,
            listOf(
                LineSeries("Grid", en.ac, s.gridSeries.first, s.gridSeries.second, width = 1.2.dp),
                LineSeries("${band.name} limit", en.critical, floatArrayOf(0f, s.gridSeries.first.lastOrNull() ?: 1f), floatArrayOf(band.high.toFloat(), band.high.toFloat()), dashed = true, width = 1.dp),
            ),
            unit = "V",
            yMin = 200f,
            yMax = 280f,
        )
        Spacer(Modifier.height(8.dp))
        val g = s.grid
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MiniStat("Voltage", "${Fmt.num(g.voltage.min, 0)}–${Fmt.num(g.voltage.max, 0)} V", Modifier.weight(1f))
            MiniStat("In ${band.label}", "${Fmt.num(g.voltageInBandPct, 0)}%", Modifier.weight(1f))
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MiniStat("Frequency", "${Fmt.num(g.frequency.min, 2)}–${Fmt.num(g.frequency.max, 2)} Hz", Modifier.weight(1f))
            MiniStat("In 49.5–50.5 Hz", "${Fmt.num(g.frequencyInBandPct, 0)}%", Modifier.weight(1f))
        }
        if ((g.voltageInBandPct ?: 100.0) < 90) {
            Text(
                "Grid voltage is often outside the ${band.name} limits (${band.basis}). Persistent over-voltage makes inverters trip and lose energy; you can raise a voltage complaint with ${if (ui.site.gridStandard == GridStandard.TNEB) "TNEB" else "your utility"}.",
                style = MaterialTheme.typography.bodySmall,
                color = en.warning,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

@Composable
private fun TimeSeriesChart(ui: HistoryUi, series: List<LineSeries>, unit: String, yMin: Float = 0f, yMax: Float? = null) {
    val s = ui.samples ?: return
    val hours = rangeDays(ui) * 24f
    val origin = s.seriesOriginMs
    val zone = ui.site.zone
    val tickStep = maxOf(1, (hours / 24f / 4f).toInt()) * 24
    LineChart(
        series = series,
        xMin = 0f,
        xMax = hours,
        yMin = yMin,
        yMax = yMax,
        xTicks = (0 until hours.toInt() step tickStep).map { it.toFloat() + 12f },
        xLabel = { Fmt.day(Instant.ofEpochMilli(origin + (it * 3_600_000).toLong()).atZone(zone).toLocalDate()) },
        tooltipTitle = { Fmt.dayTime(origin + (it * 3_600_000).toLong(), zone) },
        valueLabel = { _, v -> "${Fmt.num(v.toDouble(), 1)} $unit" },
    )
}

private fun rangeDays(ui: HistoryUi) = (ChronoUnit.DAYS.between(ui.from, ui.to) + 1).toFloat()

@Composable
private fun DayRow(ui: HistoryUi, d: LocalDate) {
    val e = ui.energy ?: return
    val i = e.days.indexOf(d)
    val kwh = e.kwh.getOrNull(i)
    val exp = e.expected.getOrNull(i)
    val sum = ui.samples?.summaries?.get(d)
    val zone = ui.site.zone
    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(Fmt.dayLong(d), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                Text(
                    listOfNotNull(
                        sum?.peakW?.let { "peak ${Fmt.powerText(it)} at ${Fmt.time(sum.peakAt, zone)}" },
                        sum?.temp?.max?.let { "max ${Fmt.num(it, 0)} °C" },
                    ).joinToString(" · ").ifEmpty { "No samples" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(Fmt.kwh(kwh, 0), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                if (kwh != null && exp != null && exp > 0) {
                    val idx = kwh / exp * 100
                    Text("${Fmt.num(idx, 0)}% of clear-sky", style = MaterialTheme.typography.bodySmall, color = if (idx < 50) EnerVueTheme.energy.critical else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        HorizontalDivider(Modifier.padding(top = 10.dp), color = MaterialTheme.colorScheme.outlineVariant)
    }
}

private suspend fun shareCsv(context: Context, site: SiteConfig, vm: HistoryViewModel) {
    val ui = vm.ui.value
    val file = withContext(Dispatchers.Default) {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        File(dir, "${site.sno}_${ui.from}_${ui.to}.csv").apply { writeText(Analytics.toCsv(vm.samples(), site.zone)) }
    }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/csv"
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, "${site.name} telemetry ${ui.from} to ${ui.to}")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(send, "Export telemetry"))
}
