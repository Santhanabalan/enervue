package app.enervue.ui.history

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.enervue.AppContainer
import app.enervue.domain.Analytics
import app.enervue.domain.DataQuality
import app.enervue.domain.DayClose
import app.enervue.domain.DaySummary
import app.enervue.domain.GridQuality
import app.enervue.domain.Heatmap
import app.enervue.domain.HourBucket
import app.enervue.domain.Incident
import app.enervue.domain.IncidentType
import app.enervue.domain.MonthlyEnergy
import app.enervue.domain.Sample
import app.enervue.domain.Severity
import app.enervue.domain.SiteConfig
import app.enervue.domain.SolarModel
import app.enervue.domain.SolarSite
import app.enervue.domain.Trend
import app.enervue.domain.UserPrefs
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class RangePreset(val label: String, val days: Int?) { Week("7D", 7), Month("30D", 30), Quarter("90D", 90), Year("1Y", 365), All("All", null), Custom("Custom", null) }

/** Energy-only results, available from the single day-close request before per-sample data arrives. */
@Immutable
data class EnergyResult(
    val days: List<LocalDate>,
    val kwh: List<Double?>,
    val expected: List<Double?>,
    val total: Double,
    val generatingDays: Int,
    val best: Pair<LocalDate, Double>?,
    val worst: Pair<LocalDate, Double>?,
    val expectedTotal: Double?,
    val cuf: Double?,
    val cufDays: Double,
    val trend: Trend?,
)

/** Results that need per-sample telemetry. */
@Immutable
data class SampleResult(
    val sampleCount: Int,
    val summaries: Map<LocalDate, DaySummary>,
    val heatmap: Heatmap,
    val hourly: List<HourBucket>,
    val efficiency: List<Pair<Float, Float>>,
    val thermal: List<Pair<Float, Float>>,
    val grid: GridQuality,
    val gridSeries: Pair<FloatArray, FloatArray>,
    val pvVoltage: Pair<FloatArray, FloatArray>,
    val incidents: List<Incident>,
    val dataQuality: List<DataQuality>,
    val peak: DaySummary?,
    val avgEfficiency: Double?,
    val uptimePct: Double?,
    val outages: Int,
    val faultTrips: Int,
    val offlineMinutes: Int,
    val lostKwh: Double,
    val seriesOriginMs: Long,
)

@Immutable
data class HistoryUi(
    val site: SiteConfig,
    val prefs: UserPrefs,
    val preset: RangePreset = RangePreset.Month,
    val from: LocalDate,
    val to: LocalDate,
    val firstDate: LocalDate? = null,
    val energy: EnergyResult? = null,
    val samples: SampleResult? = null,
    val year: MonthlyEnergy? = null,
    val yearExpected: List<Double?> = emptyList(),
    /** Day shown in the day view; defaults to the last day of the range. */
    val selectedDay: LocalDate? = null,
    val progress: Float? = null,
    val error: String? = null,
)

/** Shared by the Analytics and Events tabs so both look at the same date range. */
class HistoryViewModel(private val c: AppContainer, site: SiteConfig, prefs: UserPrefs) : ViewModel() {
    private val _ui = MutableStateFlow(
        HistoryUi(site, prefs, from = LocalDate.now(site.zone).minusDays(29), to = LocalDate.now(site.zone)),
    )
    val ui: StateFlow<HistoryUi> = _ui.asStateFlow()

    private val today: LocalDate get() = Instant.now().atZone(_ui.value.site.zone).toLocalDate()
    private var closes: List<DayClose> = emptyList()
    private var raw: List<Sample> = emptyList()
    private var loadJob: Job? = null
    private var started = false

    init {
        viewModelScope.launch {
            c.siteStore.state.collect { s ->
                val updated = s.sites.firstOrNull { it.sno == site.sno } ?: return@collect
                val changed = updated != _ui.value.site || s.prefs != _ui.value.prefs
                _ui.update { it.copy(site = updated, prefs = s.prefs) }
                if (changed && _ui.value.energy != null) recompute()
            }
        }
    }

    /** Starts loading on first use so an unopened tab doesn't compete with the overview for bandwidth. */
    fun start() {
        if (started) return
        started = true
        viewModelScope.launch {
            closes = runCatching { c.telemetry.dayCloses(_ui.value.site, today.minusYears(3), today.plusDays(1)) }.getOrDefault(emptyList())
            _ui.update { it.copy(firstDate = closes.firstOrNull()?.date) }
            load(_ui.value.preset)
            loadYear(today.year)
        }
    }

    fun selectPreset(preset: RangePreset) {
        if (preset != RangePreset.Custom) load(preset)
    }

    fun selectDay(day: LocalDate) = _ui.update { it.copy(selectedDay = day.coerceIn(it.from, it.to)) }

    fun selectCustom(from: LocalDate, to: LocalDate) = load(RangePreset.Custom, from, to)

    fun refresh() = load(_ui.value.preset, _ui.value.from, _ui.value.to, force = true)

    fun loadYear(year: Int) {
        viewModelScope.launch {
            val s = _ui.value
            val data = runCatching { c.telemetry.year(s.site, year) }.getOrNull() ?: return@launch
            val solar = SolarSite.of(s.site, s.prefs)
            val expected = withContext(Dispatchers.Default) {
                (1..12).map { m ->
                    val start = LocalDate.of(year, m, 1)
                    if (!solar.canModel) null else (0 until start.lengthOfMonth()).sumOf { d -> SolarModel.expectedKwh(start.plusDays(d.toLong()), solar, 15) ?: 0.0 }
                }
            }
            _ui.update { it.copy(year = data, yearExpected = expected) }
        }
    }

    /** Raw samples of the loaded range, for export. */
    fun samples(): List<Sample> = raw

    private fun load(preset: RangePreset, customFrom: LocalDate? = null, customTo: LocalDate? = null, force: Boolean = false) {
        val now = today
        val first = _ui.value.firstDate
        var to = (customTo ?: now).coerceAtMost(now)
        var from = customFrom ?: preset.days?.let { now.minusDays(it - 1L) } ?: first ?: now.minusDays(29)
        if (first != null && from.isBefore(first)) from = first
        if (from.isAfter(to)) from = to.also { to = from }

        loadJob?.cancel()
        _ui.update { it.copy(preset = preset, from = from, to = to, selectedDay = to, progress = 0f, error = null) }
        loadJob = viewModelScope.launch {
            val s = _ui.value
            val energy = withContext(Dispatchers.Default) { energyResult(s.site, s.prefs, from, to, emptyList()) }
            _ui.update { it.copy(energy = energy) }
            runCatching {
                c.telemetry.range(s.site, from, to, forceRefresh = force) { done, total ->
                    _ui.update { it.copy(progress = done.toFloat() / total) }
                }
            }.onSuccess { samples ->
                raw = samples
                val result = withContext(Dispatchers.Default) { sampleResult(s.site, s.prefs, from, samples) }
                val withSamples = withContext(Dispatchers.Default) { energyResult(s.site, s.prefs, from, to, samples) }
                _ui.update { it.copy(samples = result, energy = withSamples, progress = null) }
            }.onFailure { e ->
                _ui.update { it.copy(progress = null, error = e.message ?: "Couldn't load history") }
            }
        }
    }

    private suspend fun recompute() {
        val s = _ui.value
        val energy = withContext(Dispatchers.Default) { energyResult(s.site, s.prefs, s.from, s.to, raw) }
        val samples = if (raw.isEmpty()) null else withContext(Dispatchers.Default) { sampleResult(s.site, s.prefs, s.from, raw) }
        _ui.update { it.copy(energy = energy, samples = samples ?: it.samples) }
        loadYear(s.year?.year ?: today.year)
    }

    private fun energyResult(site: SiteConfig, prefs: UserPrefs, from: LocalDate, to: LocalDate, samples: List<Sample>): EnergyResult {
        val solar = SolarSite.of(site, prefs)
        val first = closes.firstOrNull()?.date
        val days = generateSequence(from) { it.plusDays(1) }.takeWhile { !it.isAfter(to) }.filter { first == null || !it.isBefore(first) }.toList()
        val byDate = HashMap<LocalDate, Double>()
        // Day-close counters are authoritative; samples fill days the close query missed (e.g. today).
        val prevClose = closes.lastOrNull { it.date.isBefore(from) }?.lifetimeKwh
        Analytics.dailyEnergy(samples, site.zone, prevClose).forEach { byDate[it.date] = it.kwh }
        Analytics.dailyEnergyFromCloses(closes).forEach { byDate[it.date] = it.kwh }
        // The very first day has no previous close; use the first reading as its own baseline.
        closes.firstOrNull()?.let { firstClose ->
            if (firstClose.date !in byDate) {
                Analytics.dailyEnergy(samples.filter { Analytics.dateOf(it.t, site.zone) == firstClose.date }, site.zone).firstOrNull()?.let { byDate[it.date] = it.kwh }
            }
        }
        val kwh = days.map { byDate[it] }
        val expected = days.map { SolarModel.expectedKwh(it, solar) }
        val generating = days.zip(kwh).mapNotNull { (d, v) -> if (v != null && v > 0) d to v else null }
        val now = Instant.now().atZone(site.zone).toLocalDate()
        val total = kwh.sumOf { it ?: 0.0 }
        // The commissioning day only counts from its first packet.
        val firstPacket = samples.firstOrNull()?.t?.takeIf { first != null && Analytics.dateOf(it, site.zone) == first }
        val cufDays = if (days.isEmpty()) 0.0 else Analytics.elapsedDays(days.first(), days.last(), site.zone, firstPacket, System.currentTimeMillis())
        return EnergyResult(
            days = days,
            kwh = kwh,
            expected = expected,
            total = total,
            generatingDays = generating.size,
            best = generating.maxByOrNull { it.second },
            worst = generating.filter { it.first != now }.minByOrNull { it.second },
            expectedTotal = if (solar.canModel) expected.sumOf { it ?: 0.0 } else null,
            cuf = Analytics.cuf(total, site.capacityKw, cufDays),
            cufDays = cufDays,
            trend = Analytics.trend(kwh),
        )
    }

    private fun sampleResult(site: SiteConfig, prefs: UserPrefs, from: LocalDate, samples: List<Sample>): SampleResult {
        val solar = SolarSite.of(site, prefs)
        val zone = site.zone
        val summaries = Analytics.groupByDay(samples, zone).mapValues { (d, list) -> Analytics.summarizeDay(d, list, solar) }
        val incidents = Analytics.incidents(samples, solar)
        val dq = Analytics.dataQuality(samples, solar)
        val origin = from.atStartOfDay(zone).toInstant().toEpochMilli()
        val warnings = incidents.filter { it.severity == Severity.Warning }
        val eff = summaries.values.mapNotNull { it.efficiencyPct }
        return SampleResult(
            sampleCount = samples.size,
            summaries = summaries,
            heatmap = Analytics.heatmap(samples, zone),
            hourly = Analytics.hourlyProfile(samples, zone),
            efficiency = Analytics.efficiencyPoints(samples).thin(2500),
            thermal = samples.mapNotNull { s -> s.temp?.let { t -> s.acPower?.let { it.toFloat() to t.toFloat() } } }.thin(2500),
            grid = Analytics.gridQuality(samples, site.voltageBand),
            gridSeries = timeSeries(samples, origin) { s -> s.gv?.takeIf { it > 50 } },
            pvVoltage = timeSeries(samples, origin) { it.pvv },
            incidents = incidents,
            dataQuality = dq,
            peak = summaries.values.maxByOrNull { it.peakW ?: 0.0 },
            avgEfficiency = eff.takeIf { it.isNotEmpty() }?.average(),
            uptimePct = dq.takeIf { it.isNotEmpty() }?.map { it.completenessPct }?.average(),
            outages = warnings.count { it.type == IncidentType.GridOutage },
            faultTrips = warnings.count { it.type == IncidentType.FaultTrip },
            offlineMinutes = warnings.sumOf { it.durationMin },
            lostKwh = warnings.sumOf { it.lostKwh },
            seriesOriginMs = origin,
        )
    }

    /** X in hours since [originMs]; inserts NaN across overnight gaps so lines break. */
    private fun timeSeries(samples: List<Sample>, originMs: Long, value: (Sample) -> Double?): Pair<FloatArray, FloatArray> {
        val xs = ArrayList<Float>(samples.size + 64)
        val ys = ArrayList<Float>(samples.size + 64)
        var prev: Long? = null
        for (s in samples) {
            if (prev != null && s.t - prev > 60 * 60_000L) {
                xs += (prev + 60_000L - originMs) / 3_600_000f
                ys += Float.NaN
            }
            xs += (s.t - originMs) / 3_600_000f
            ys += value(s)?.toFloat() ?: Float.NaN
            prev = s.t
        }
        return xs.toFloatArray() to ys.toFloatArray()
    }

    private fun <T> List<T>.thin(max: Int): List<T> = if (size <= max) this else (indices step (size / max + 1)).map { this[it] }
}
