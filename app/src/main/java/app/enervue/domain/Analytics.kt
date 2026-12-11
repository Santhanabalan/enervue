package app.enervue.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** Physical parameters the analytics need. Built from a [SiteConfig] plus user preferences. */
data class SolarSite(
    val lat: Double?,
    val lon: Double?,
    val dcKw: Double?,
    val acKw: Double?,
    val zone: ZoneId,
    val performanceRatio: Double = 0.8,
) {
    val canModel: Boolean get() = lat != null && lon != null && (dcKw ?: acKw) != null

    companion object {
        fun of(site: SiteConfig, prefs: UserPrefs) =
            SolarSite(site.lat, site.lon, site.dcKw, site.acKw, site.zone, prefs.performanceRatio)
    }
}

/** NOAA simplified solar position plus Haurwitz clear-sky irradiance. */
object SolarModel {
    private const val DAY_MS = 86_400_000.0
    private const val DEG = PI / 180

    fun elevation(t: Long, lat: Double, lon: Double): Double {
        val n = t / DAY_MS + 2440587.5 - 2451545.0
        val l = (280.46 + 0.9856474 * n) % 360
        val g = ((357.528 + 0.9856003 * n) % 360) * DEG
        val lambda = (l + 1.915 * sin(g) + 0.02 * sin(2 * g)) * DEG
        val eps = (23.439 - 0.0000004 * n) * DEG
        val dec = asin(sin(eps) * sin(lambda))
        val ra = atan2(cos(eps) * sin(lambda), cos(lambda))
        val gmst = (18.697374558 + 24.06570982441908 * n) % 24
        val ha = (gmst * 15 + lon) * DEG - ra
        val latR = lat * DEG
        val sinEl = sin(latR) * sin(dec) + cos(latR) * cos(dec) * cos(ha)
        return asin(sinEl.coerceIn(-1.0, 1.0)) / DEG
    }

    fun isDaylight(t: Long, site: SolarSite, minElevation: Double = 0.0): Boolean =
        site.lat != null && site.lon != null && elevation(t, site.lat, site.lon) > minElevation

    /** Expected AC watts on a cloudless day; an upper bound because tilt, cloud and shading are ignored. */
    fun clearSkyWatts(t: Long, site: SolarSite): Double {
        val lat = site.lat ?: return 0.0
        val lon = site.lon ?: return 0.0
        val kw = site.dcKw ?: site.acKw ?: return 0.0
        val el = elevation(t, lat, lon)
        if (el <= 0) return 0.0
        val s = sin(el * DEG)
        val ghi = 1098 * s * exp(-0.057 / s)
        val w = ghi / 1000 * kw * 1000 * site.performanceRatio
        return min(w, (site.acKw ?: Double.MAX_VALUE / 1000) * 1000)
    }

    fun curve(date: LocalDate, site: SolarSite, stepMin: Int = 10): List<Pair<Int, Double>> {
        val start = date.atStartOfDay(site.zone).toInstant().toEpochMilli()
        return (0..1440 step stepMin).map { m -> m to clearSkyWatts(start + m * 60_000L, site) }
    }

    fun expectedKwh(date: LocalDate, site: SolarSite, stepMin: Int = 5): Double? {
        if (!site.canModel) return null
        val start = date.atStartOfDay(site.zone).toInstant().toEpochMilli()
        var wh = 0.0
        var m = 0
        while (m < 1440) {
            wh += clearSkyWatts(start + ((m + stepMin / 2.0) * 60_000).toLong(), site) * stepMin / 60.0
            m += stepMin
        }
        return wh / 1000
    }
}

data class Stats(val min: Double?, val max: Double?, val avg: Double?, val count: Int) {
    companion object {
        fun of(values: Sequence<Double?>): Stats {
            var mn = Double.POSITIVE_INFINITY
            var mx = Double.NEGATIVE_INFINITY
            var sum = 0.0
            var n = 0
            for (v in values) {
                if (v == null || v.isNaN()) continue
                mn = min(mn, v); mx = max(mx, v); sum += v; n++
            }
            return if (n == 0) Stats(null, null, null, 0) else Stats(mn, mx, sum / n, n)
        }
    }
}

data class DailyEnergy(val date: LocalDate, val kwh: Double, val closingCounter: Double)

data class DaySummary(
    val date: LocalDate,
    val samples: Int,
    val integratedKwh: Double,
    val expectedKwh: Double?,
    val peakW: Double?,
    val peakAt: Long?,
    val firstGenAt: Long?,
    val lastGenAt: Long?,
    val temp: Stats,
    val gridV: Stats,
    val efficiencyPct: Double?,
)

data class HourBucket(val hour: Int, val avgW: Double?, val maxW: Double?)

data class Heatmap(val days: List<LocalDate>, val slotMinutes: Int, val cells: List<FloatArray>)

data class GridQuality(val voltage: Stats, val voltageInBandPct: Double?, val frequency: Stats, val frequencyInBandPct: Double?)

enum class Severity { Warning, Info }

enum class IncidentType(val label: String) { GridOutage("Grid outage"), FaultTrip("Fault trip"), DuskShutdown("Dawn/dusk PV shutdown") }

data class Incident(
    val severity: Severity,
    val type: IncidentType,
    val start: Long,
    val end: Long,
    val durationMin: Int,
    val samples: Int,
    val flags: List<String>,
    val lostKwh: Double,
    val ongoing: Boolean,
)

data class DataQuality(val date: LocalDate, val samples: Int, val expected: Int, val completenessPct: Double, val maxGapMin: Int, val first: Long, val last: Long)

data class Impact(val savings: Double, val co2Kg: Double, val trees: Double)

data class Trend(val slope: Double, val intercept: Double)

object Analytics {
    // TNERC Standards of Performance reg. 14 (2013 amendment): 240 V single phase, +6% / -10%.
    const val GRID_V_LOW = 216.0
    const val GRID_V_HIGH = 254.4
    const val GRID_V_BAND_LABEL = "TNEB 216–254.4 V"
    const val GRID_HZ_LOW = 49.5
    const val GRID_HZ_HIGH = 50.5
    private const val PRODUCING_W = 20.0
    private const val NIGHT_GAP_MS = 60 * 60_000L

    fun dateOf(t: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(t).atZone(zone).toLocalDate()

    fun minuteOfDay(t: Long, zone: ZoneId): Int = Instant.ofEpochMilli(t).atZone(zone).let { it.hour * 60 + it.minute }

    fun groupByDay(samples: List<Sample>, zone: ZoneId): Map<LocalDate, List<Sample>> =
        samples.groupByTo(sortedMapOf()) { dateOf(it.t, zone) }

    /** Trapezoidal integral of AC power in kWh, ignoring gaps longer than [maxGapMin]. */
    fun integrateKwh(samples: List<Sample>, maxGapMin: Int = 40, power: (Sample) -> Double? = Sample::acPower): Double {
        var wh = 0.0
        for (i in 1 until samples.size) {
            val a = samples[i - 1]
            val b = samples[i]
            val hours = (b.t - a.t) / 3_600_000.0
            if (hours <= 0 || hours * 60 > maxGapMin) continue
            val pa = power(a) ?: continue
            val pb = power(b) ?: continue
            wh += (pa + pb) / 2 * hours
        }
        return wh / 1000
    }

    /** Daily energy from the lifetime counter: each day's closing reading minus the previous close. */
    fun dailyEnergy(samples: List<Sample>, zone: ZoneId, previousClose: Double? = null): List<DailyEnergy> {
        var prev = previousClose
        return groupByDay(samples, zone).mapNotNull { (date, list) ->
            val counters = list.mapNotNull { it.lifetimeKwh }
            if (counters.isEmpty()) return@mapNotNull null
            val close = counters.max()
            val base = prev ?: counters.min()
            prev = close
            DailyEnergy(date, max(0.0, close - base), close)
        }
    }

    fun dailyEnergyFromCloses(closes: List<DayClose>): List<DailyEnergy> =
        closes.sortedBy { it.date }.zipWithNext { a, b -> DailyEnergy(b.date, max(0.0, b.lifetimeKwh - a.lifetimeKwh), b.lifetimeKwh) }

    fun summarizeDay(date: LocalDate, samples: List<Sample>, site: SolarSite): DaySummary {
        var peak: Sample? = null
        var first: Long? = null
        var last: Long? = null
        var pvSum = 0.0
        var acSum = 0.0
        for (s in samples) {
            val ac = s.acPower
            if (ac != null && (peak == null || ac > (peak.acPower ?: 0.0))) peak = s
            if ((ac ?: 0.0) > PRODUCING_W) {
                if (first == null) first = s.t
                last = s.t
            }
            val pv = s.pvPower
            if (pv != null && pv > 200 && ac != null) {
                pvSum += pv; acSum += ac
            }
        }
        return DaySummary(
            date = date,
            samples = samples.size,
            integratedKwh = integrateKwh(samples),
            expectedKwh = SolarModel.expectedKwh(date, site),
            peakW = peak?.acPower,
            peakAt = peak?.t,
            firstGenAt = first,
            lastGenAt = last,
            temp = Stats.of(samples.asSequence().map { it.temp }),
            gridV = Stats.of(samples.asSequence().map { it.gv }.filter { (it ?: 0.0) > 50 }),
            efficiencyPct = if (pvSum > 0) acSum / pvSum * 100 else null,
        )
    }

    fun efficiencyPoints(samples: List<Sample>, minPv: Double = 100.0): List<Pair<Float, Float>> =
        samples.mapNotNull { s ->
            val pv = s.pvPower ?: return@mapNotNull null
            val ac = s.acPower ?: return@mapNotNull null
            if (pv < minPv) null else pv.toFloat() to min(100.0, ac / pv * 100).toFloat()
        }

    fun hourlyProfile(samples: List<Sample>, zone: ZoneId): List<HourBucket> {
        val sum = DoubleArray(24)
        val max = DoubleArray(24)
        val n = IntArray(24)
        for (s in samples) {
            val p = s.acPower ?: continue
            val h = minuteOfDay(s.t, zone) / 60
            sum[h] += p; n[h]++; max[h] = max(max[h], p)
        }
        return (0 until 24).map { h -> HourBucket(h, if (n[h] > 0) sum[h] / n[h] else null, if (n[h] > 0) max[h] else null) }
    }

    /** Days × time slots with the max AC power seen in each slot; NaN where no sample exists. */
    fun heatmap(samples: List<Sample>, zone: ZoneId, slotMinutes: Int = 30): Heatmap {
        val byDay = groupByDay(samples, zone)
        val slots = 1440 / slotMinutes
        val cells = byDay.values.map { list ->
            FloatArray(slots) { Float.NaN }.also { row ->
                for (s in list) {
                    val p = s.acPower ?: continue
                    val i = minuteOfDay(s.t, zone) / slotMinutes
                    row[i] = if (row[i].isNaN()) p.toFloat() else max(row[i], p.toFloat())
                }
            }
        }
        return Heatmap(byDay.keys.toList(), slotMinutes, cells)
    }

    fun gridQuality(samples: List<Sample>): GridQuality {
        val v = samples.mapNotNull { it.gv }.filter { it > 50 }
        val f = samples.mapNotNull { it.gHz }.filter { it > 40 }
        return GridQuality(
            voltage = Stats.of(v.asSequence()),
            voltageInBandPct = if (v.isEmpty()) null else v.count { it in GRID_V_LOW..GRID_V_HIGH } * 100.0 / v.size,
            frequency = Stats.of(f.asSequence()),
            frequencyInBandPct = if (f.isEmpty()) null else f.count { it in GRID_HZ_LOW..GRID_HZ_HIGH } * 100.0 / f.size,
        )
    }

    /**
     * Groups consecutive abnormal daylight samples into incidents. A ~0 V grid reading means a utility outage
     * (the inverter disconnects for anti-islanding); otherwise it is a fault trip. Low-sun PV under-voltage is the
     * normal dawn/dusk shutdown and is informational. Lost energy scales the clear-sky curve by the clear-sky ratio
     * observed just before the incident.
     */
    fun incidents(samples: List<Sample>, site: SolarSite): List<Incident> {
        class Open(val severity: Severity, val start: Long, val ratio: Double?) {
            var count = 0
            val flags = LinkedHashSet<String>()
            var gridDown = false
        }

        val out = ArrayList<Incident>()
        val open = HashMap<Severity, Open>()
        var lastProducing: Sample? = null

        fun close(sev: Severity, end: Long, ongoing: Boolean = false) {
            val o = open.remove(sev) ?: return
            val type = when {
                sev == Severity.Info -> IncidentType.DuskShutdown
                o.gridDown -> IncidentType.GridOutage
                else -> IncidentType.FaultTrip
            }
            var lost = 0.0
            if (sev == Severity.Warning && o.ratio != null) {
                var t = o.start
                while (t < end) {
                    lost += SolarModel.clearSkyWatts(t, site) * o.ratio * (5.0 / 60)
                    t += 300_000
                }
            }
            out += Incident(sev, type, o.start, end, ((end - o.start) / 60_000).toInt(), o.count, o.flags.toList(), lost / 1000, ongoing)
        }

        var prev: Sample? = null
        for (s in samples) {
            if (prev != null && s.t - prev.t > NIGHT_GAP_MS) {
                for (sev in open.keys.toList()) close(sev, prev.t + 15 * 60_000)
                lastProducing = null
            }
            prev = s

            val el = if (site.lat != null && site.lon != null) SolarModel.elevation(s.t, site.lat, site.lon) else 45.0
            val warn = ArrayList<String>()
            val info = ArrayList<String>()
            for (f in s.faults) (if (f == "pvuv" && el < 15) info else warn) += Faults.labels.getValue(f)
            if (el > 15 && !s.gridRelay) warn += "Grid relay open"
            if (el > 15 && !s.systemOn) warn += "Inverter off"
            val gridDown = el > 0 && s.gv != null && s.gv < 50
            if (gridDown) warn += "Grid voltage 0 V"

            for ((sev, flags) in listOf(Severity.Warning to warn, Severity.Info to info)) {
                if (flags.isEmpty()) {
                    close(sev, s.t)
                    continue
                }
                val o = open.getOrPut(sev) {
                    val lp = lastProducing
                    val cs = lp?.let { SolarModel.clearSkyWatts(it.t, site) } ?: 0.0
                    val ratio = if (lp != null && cs > 100 && lp.t > s.t - 3 * 3_600_000) min(1.2, (lp.acPower ?: 0.0) / cs) else null
                    Open(sev, s.t, ratio)
                }
                o.count++
                o.flags += flags
                o.gridDown = o.gridDown || gridDown
            }
            if (warn.isEmpty() && (s.acPower ?: 0.0) > PRODUCING_W) lastProducing = s
        }
        samples.lastOrNull()?.let { last -> for (sev in open.keys.toList()) close(sev, last.t, ongoing = true) }
        return out.sortedByDescending { it.start }
    }

    fun dataQuality(samples: List<Sample>, site: SolarSite, intervalMin: Int = 15): List<DataQuality> =
        groupByDay(samples, site.zone).map { (date, list) ->
            val start = date.atStartOfDay(site.zone).toInstant().toEpochMilli()
            val daylightMin = if (site.lat != null && site.lon != null) {
                (0 until 1440 step 5).count { SolarModel.elevation(start + it * 60_000L, site.lat, site.lon) > 5 } * 5
            } else {
                12 * 60
            }
            val maxGap = list.zipWithNext { a, b -> b.t - a.t }.maxOrNull()?.let { (it / 60_000).toInt() } ?: 0
            val expected = max(1, (daylightMin.toDouble() / intervalMin).roundToInt())
            DataQuality(date, list.size, expected, min(100.0, list.size * 100.0 / expected), maxGap, list.first().t, list.last().t)
        }

    fun impact(kwh: Double, prefs: UserPrefs): Impact {
        val co2 = kwh * prefs.co2KgPerKwh
        return Impact(kwh * prefs.tariffPerKwh, co2, co2 / CO2_PER_TREE_YEAR)
    }

    fun cuf(kwh: Double, kw: Double?, days: Double): Double? = if (kw == null || kw <= 0 || days <= 0) null else kwh / (kw * 24 * days) * 100

    /**
     * Days of the range that have actually elapsed, so CUF isn't understated by the unfinished current day or a
     * commissioning day that started mid-morning: from the later of the range start and the first packet, to the
     * earlier of the range end and now.
     */
    fun elapsedDays(from: LocalDate, to: LocalDate, zone: ZoneId, firstPacketAt: Long?, now: Long): Double {
        val start = maxOf(from.atStartOfDay(zone).toInstant().toEpochMilli(), firstPacketAt ?: Long.MIN_VALUE)
        val end = minOf(to.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(), now)
        return maxOf(0L, end - start) / 86_400_000.0
    }

    fun trend(values: List<Double?>): Trend? {
        val pts = values.mapIndexedNotNull { i, v -> v?.let { i.toDouble() to it } }
        if (pts.size < 2) return null
        val mx = pts.sumOf { it.first } / pts.size
        val my = pts.sumOf { it.second } / pts.size
        var num = 0.0
        var den = 0.0
        for ((x, y) in pts) {
            num += (x - mx) * (y - my); den += (x - mx) * (x - mx)
        }
        val slope = if (abs(den) < 1e-12) 0.0 else num / den
        return Trend(slope, my - slope * mx)
    }

    fun toCsv(samples: List<Sample>, zone: ZoneId): String = buildString {
        val extraKeys = samples.flatMapTo(sortedSetOf()) { it.extra.keys }
        append("timestamp_utc,local_date,local_time,pvv,pvi,pvp,ep,iv,ii,iHz,gv,gHz,dcv,temp,lifetime_kwh,inverter_relay,grid_relay,system_on,faults")
        extraKeys.forEach { append(',').append(it) }
        append('\n')
        for (s in samples) {
            val z = Instant.ofEpochMilli(s.t).atZone(zone)
            append(Instant.ofEpochMilli(s.t)).append(',').append(z.toLocalDate()).append(',')
            append("%02d:%02d".format(z.hour, z.minute))
            listOf(s.pvv, s.pvi, s.pvp, s.ep, s.iv, s.ii, s.iHz, s.gv, s.gHz, s.dcv, s.temp, s.lifetimeKwh).forEach { append(',').append(it ?: "") }
            append(',').append(s.inverterRelay).append(',').append(s.gridRelay).append(',').append(s.systemOn)
            append(',').append(s.faults.joinToString(" "))
            extraKeys.forEach { append(',').append(s.extra[it] ?: "") }
            append('\n')
        }
    }

    private const val CO2_PER_TREE_YEAR = 21.77
}
