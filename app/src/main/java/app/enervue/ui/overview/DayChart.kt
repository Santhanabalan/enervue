package app.enervue.ui.overview

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.enervue.domain.Analytics
import app.enervue.domain.DaySummary
import app.enervue.domain.Sample
import app.enervue.ui.components.Fmt
import app.enervue.ui.components.LineChart
import app.enervue.ui.components.LineSeries
import app.enervue.ui.theme.EnerVueTheme
import java.time.ZoneId
import kotlin.math.min

/** PV, AC and clear-sky power across one day, with press-and-drag scrubbing. */
@Composable
fun DayPowerChart(samples: List<Sample>, curve: List<Pair<Int, Double>>, zone: ZoneId) {
    val e = EnerVueTheme.energy
    val series = remember(samples, curve) {
        val xs = FloatArray(samples.size) { Analytics.minuteOfDay(samples[it].t, zone).toFloat() }
        buildList {
            add(LineSeries("PV", e.solar, xs, FloatArray(samples.size) { samples[it].pvPower?.toFloat() ?: Float.NaN }, fill = true))
            add(LineSeries("AC", e.ac, xs, FloatArray(samples.size) { samples[it].acPower?.toFloat() ?: Float.NaN }))
            if (curve.isNotEmpty()) {
                add(LineSeries("Clear-sky", e.expected, FloatArray(curve.size) { curve[it].first.toFloat() }, FloatArray(curve.size) { curve[it].second.toFloat() }, dashed = true, width = 1.5.dp))
            }
        }
    }
    val (xMin, xMax) = remember(samples, curve) {
        val daylight = curve.filter { it.second > 0 }.map { it.first }
        val sampleMins = samples.map { Analytics.minuteOfDay(it.t, zone) }
        val lo = listOfNotNull(daylight.minOrNull(), sampleMins.minOrNull()).minOrNull() ?: 360
        val hi = listOfNotNull(daylight.maxOrNull(), sampleMins.maxOrNull()).maxOrNull() ?: 1110
        ((lo - 30) / 60 * 60).toFloat() to min(1440, (hi + 89) / 60 * 60).toFloat()
    }
    LineChart(
        series = series,
        xMin = xMin,
        xMax = xMax,
        xTicks = (xMin.toInt()..xMax.toInt() step 180).map { it.toFloat() },
        xLabel = { Fmt.minutes(it.toInt()) },
        yLabel = { if (it >= 1000) "${Fmt.num(it / 1000.0, 1)}k" else Fmt.num(it.toDouble(), 0) },
        valueLabel = { _, v -> Fmt.powerText(v.toDouble()) },
    )
    Spacer(Modifier.height(10.dp))
    Legend(listOf("PV (DC)" to e.solar, "AC output" to e.ac) + if (curve.isNotEmpty()) listOf("Clear-sky (upper bound)" to e.expected) else emptyList())
}

@Composable
fun DayStats(summary: DaySummary, kwh: Double?, zone: ZoneId) {
    val energy = kwh ?: summary.integratedKwh
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MiniStat("Energy", Fmt.kwh(energy), Modifier.weight(1f))
            MiniStat("Peak", "${Fmt.powerText(summary.peakW)} · ${Fmt.time(summary.peakAt, zone)}", Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MiniStat("Generating", "${Fmt.time(summary.firstGenAt, zone)}–${Fmt.time(summary.lastGenAt, zone)}", Modifier.weight(1f))
            MiniStat("vs clear-sky", summary.expectedKwh?.let { "${Fmt.num(energy / it * 100, 0)}%" } ?: "–", Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MiniStat("Max temp", "${Fmt.num(summary.temp.max)} °C", Modifier.weight(1f))
            MiniStat("DC→AC", "${Fmt.num(summary.efficiencyPct)}%", Modifier.weight(1f))
        }
    }
}
