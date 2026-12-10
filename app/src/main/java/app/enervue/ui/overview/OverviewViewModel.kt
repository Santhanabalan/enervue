package app.enervue.ui.overview

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.enervue.AppContainer
import app.enervue.domain.Analytics
import app.enervue.domain.DayClose
import app.enervue.domain.DaySummary
import app.enervue.domain.GenSummary
import app.enervue.domain.LiveReading
import app.enervue.domain.Sample
import app.enervue.domain.SiteConfig
import app.enervue.domain.SolarModel
import app.enervue.domain.SolarSite
import app.enervue.domain.UserPrefs
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class SiteStatus { Loading, Generating, Online, Sleeping, Offline, GridOutage, Fault }

@Immutable
data class OverviewUi(
    val site: SiteConfig,
    val prefs: UserPrefs,
    val live: LiveReading? = null,
    val gen: GenSummary? = null,
    val status: SiteStatus = SiteStatus.Loading,
    val date: LocalDate,
    val today: LocalDate,
    val day: List<Sample> = emptyList(),
    val summary: DaySummary? = null,
    val curve: List<Pair<Int, Double>> = emptyList(),
    val dayKwh: Double? = null,
    val firstDate: LocalDate? = null,
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val error: String? = null,
    val updatedAt: Long? = null,
) {
    val isToday: Boolean get() = date == today
    val solar: SolarSite get() = SolarSite.of(site, prefs)
}

class OverviewViewModel(private val c: AppContainer, site: SiteConfig, prefs: UserPrefs) : ViewModel() {
    private val today = Instant.now().atZone(site.zone).toLocalDate()
    private val _ui = MutableStateFlow(OverviewUi(site = site, prefs = prefs, date = today, today = today))
    val ui: StateFlow<OverviewUi> = _ui.asStateFlow()

    private var closes: List<DayClose>? = null
    private var dayJob: Job? = null

    init {
        viewModelScope.launch {
            c.siteStore.state.collect { s ->
                val updated = s.sites.firstOrNull { it.sno == site.sno } ?: return@collect
                if (updated != _ui.value.site || s.prefs != _ui.value.prefs) {
                    _ui.update { it.copy(site = updated, prefs = s.prefs) }
                    loadDay(_ui.value.date, force = false)
                }
            }
        }
    }

    /** Runs while the screen is visible: refresh now, then every minute. */
    suspend fun autoRefresh() {
        while (true) {
            refresh(manual = false)
            delay(REFRESH_MS)
        }
    }

    fun refreshNow() = viewModelScope.launch { refresh(manual = true) }

    fun selectDate(date: LocalDate) {
        val now = Instant.now().atZone(_ui.value.site.zone).toLocalDate()
        val first = _ui.value.firstDate
        val target = date.coerceAtMost(now).let { if (first != null && it.isBefore(first)) first else it }
        if (target == _ui.value.date) return
        _ui.update { it.copy(date = target, today = now) }
        dayJob?.cancel()
        dayJob = viewModelScope.launch { loadDay(target, force = false) }
    }

    private suspend fun refresh(manual: Boolean) {
        val site = _ui.value.site
        _ui.update { it.copy(refreshing = manual, today = Instant.now().atZone(site.zone).toLocalDate()) }
        runCatching {
            coroutineScope {
                val live = async { c.telemetry.live(site) }
                val gen = async { c.telemetry.gen(site) }
                val day = async { if (_ui.value.isToday || manual) loadDay(_ui.value.date, force = manual) }
                val closesJob = async { ensureCloses(site) }
                val l = live.await()
                val g = gen.await()
                _ui.update { it.copy(live = l, gen = g, status = statusOf(l, it.solar), error = null, updatedAt = System.currentTimeMillis()) }
                day.await()
                closesJob.await()
            }
        }.onFailure { e ->
            _ui.update { it.copy(error = e.message ?: "Couldn't refresh", status = if (it.live == null) SiteStatus.Offline else it.status) }
        }
        _ui.update { it.copy(refreshing = false, loading = false) }
    }

    private suspend fun ensureCloses(site: SiteConfig) {
        if (closes != null) return
        val today = Instant.now().atZone(site.zone).toLocalDate()
        closes = runCatching { c.telemetry.dayCloses(site, today.minusYears(2), today.plusDays(1)) }.getOrNull()
        closes?.firstOrNull()?.let { first -> _ui.update { it.copy(firstDate = first.date) } }
        if (!_ui.value.isToday) loadDay(_ui.value.date, force = false)
    }

    private suspend fun loadDay(date: LocalDate, force: Boolean) {
        val state = _ui.value
        val site = state.site
        val samples = runCatching { c.telemetry.day(site, date, forceRefresh = force) }.getOrElse { e ->
            _ui.update { it.copy(error = e.message) }
            return
        }
        val solar = state.solar
        val computed = withContext(Dispatchers.Default) {
            val summary = if (samples.isEmpty()) null else Analytics.summarizeDay(date, samples, solar)
            val curve = if (solar.canModel) SolarModel.curve(date, solar, 10) else emptyList()
            val prevClose = closes?.lastOrNull { it.date.isBefore(date) }?.lifetimeKwh
            val meter = Analytics.dailyEnergy(samples, site.zone, prevClose).lastOrNull()?.kwh
            Triple(summary, curve, meter)
        }
        if (_ui.value.date != date) return
        _ui.update {
            it.copy(
                day = samples,
                summary = computed.first,
                curve = computed.second,
                dayKwh = if (it.isToday) it.gen?.todayKwh ?: computed.third else computed.third,
                loading = false,
            )
        }
    }

    companion object {
        private const val REFRESH_MS = 60_000L
        private const val STALE_MS = 45 * 60_000L

        fun statusOf(live: LiveReading, solar: SolarSite, now: Long = System.currentTimeMillis()): SiteStatus {
            val s = live.sample
            val daylight = solar.lat == null || SolarModel.isDaylight(now, solar, 5.0)
            val stale = now - live.lastSeenAt > STALE_MS
            return when {
                stale && daylight -> SiteStatus.Offline
                stale -> SiteStatus.Sleeping
                s.gv != null && s.gv < 50 && daylight -> SiteStatus.GridOutage
                s.faults.any { it != "pvuv" } && daylight -> SiteStatus.Fault
                (s.acPower ?: 0.0) > 20 -> SiteStatus.Generating
                !daylight -> SiteStatus.Sleeping
                else -> SiteStatus.Online
            }
        }
    }
}
