package app.enervue.domain

import java.time.LocalDate
import kotlin.math.min

/** Derived figures for the overview: how today compares, what is still to come, and where the month will land. */
object Insights {

    /** Last minute of the day with the sun above the horizon, or null without a location. */
    fun sunset(date: LocalDate, site: SolarSite): Long? {
        val lat = site.lat ?: return null
        val lon = site.lon ?: return null
        val start = date.atStartOfDay(site.zone).toInstant().toEpochMilli()
        return (1439 downTo 720).firstOrNull { SolarModel.elevation(start + it * 60_000L, lat, lon) > 0 }?.let { start + it * 60_000L }
    }

    fun clearSkyKwh(from: Long, to: Long, site: SolarSite, stepMs: Long = 5 * 60_000L): Double {
        var wh = 0.0
        var t = from
        while (t < to) {
            wh += SolarModel.clearSkyWatts(t + stepMs / 2, site) * (min(stepMs, to - t) / 3_600_000.0)
            t += stepMs
        }
        return wh / 1000
    }

    /**
     * Energy still expected before sunset: the remaining clear-sky energy scaled by how today has tracked clear sky so far.
     * Returns null without a location or before there is enough of today to judge.
     */
    fun remainingToday(now: Long, date: LocalDate, site: SolarSite, actualSoFarKwh: Double?): Double? {
        if (!site.canModel || actualSoFarKwh == null) return null
        val start = date.atStartOfDay(site.zone).toInstant().toEpochMilli()
        val end = date.plusDays(1).atStartOfDay(site.zone).toInstant().toEpochMilli()
        val soFar = clearSkyKwh(start, now.coerceIn(start, end), site)
        if (soFar < 0.5) return null
        val ratio = (actualSoFarKwh / soFar).coerceIn(0.0, 1.2)
        return clearSkyKwh(now.coerceIn(start, end), end, site) * ratio
    }

    /** Percentage change of [value] against [reference]; null when there is nothing to compare with. */
    fun change(value: Double?, reference: Double?): Double? =
        if (value == null || reference == null || reference <= 0) null else (value - reference) / reference * 100

    /**
     * Month-end estimate: energy so far, plus what is still expected today, plus the average of this month's finished
     * days for every day left. Null until at least one day of the month has finished.
     */
    fun monthProjection(today: LocalDate, monthToDateKwh: Double?, finishedDays: Map<LocalDate, Double>, remainingTodayKwh: Double?): Double? {
        monthToDateKwh ?: return null
        val thisMonth = finishedDays.filterKeys { it.year == today.year && it.month == today.month && it.isBefore(today) }.values
        if (thisMonth.isEmpty()) return null
        val daysLeft = today.lengthOfMonth() - today.dayOfMonth
        return monthToDateKwh + (remainingTodayKwh ?: 0.0) + thisMonth.average() * daysLeft
    }
}
