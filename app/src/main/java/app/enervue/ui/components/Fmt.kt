package app.enervue.ui.components

import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

object Fmt {
    private val locale: Locale = Locale.getDefault()
    private val time = DateTimeFormatter.ofPattern("HH:mm", locale)
    private val day = DateTimeFormatter.ofPattern("d MMM", locale)
    private val dayLong = DateTimeFormatter.ofPattern("EEE, d MMM", locale)
    private val dayTime = DateTimeFormatter.ofPattern("d MMM, HH:mm", locale)

    fun num(v: Double?, decimals: Int = 1): String {
        if (v == null || v.isNaN()) return "–"
        val nf = NumberFormat.getNumberInstance(locale)
        nf.minimumFractionDigits = decimals
        nf.maximumFractionDigits = decimals
        return nf.format(v)
    }

    /** Value and unit for a power reading in watts, switching to kW above 1 kW. */
    fun power(w: Double?): Pair<String, String> = when {
        w == null -> "–" to "W"
        abs(w) >= 1000 -> num(w / 1000, 2) to "kW"
        else -> num(w, 0) to "W"
    }

    fun powerText(w: Double?): String = power(w).let { "${it.first} ${it.second}" }

    fun kwh(v: Double?, decimals: Int = 1) = "${num(v, decimals)} kWh"

    fun money(v: Double?, symbol: String) = if (v == null) "–" else "$symbol${num(v, 0)}"

    fun time(t: Long?, zone: ZoneId): String = t?.let { Instant.ofEpochMilli(it).atZone(zone).format(time) } ?: "–"

    fun day(d: LocalDate): String = d.format(day)

    fun dayLong(d: LocalDate): String = d.format(dayLong)

    fun dayTime(t: Long?, zone: ZoneId): String = t?.let { Instant.ofEpochMilli(it).atZone(zone).format(dayTime) } ?: "–"

    fun minutes(min: Int): String = String.format(locale, "%02d:%02d", min / 60, min % 60)

    fun duration(min: Int): String = when {
        min < 60 -> "$min min"
        min % 60 == 0 -> "${min / 60} h"
        else -> "${min / 60} h ${min % 60} min"
    }

    fun ago(t: Long, now: Long = System.currentTimeMillis()): String {
        val m = ((now - t) / 60_000).toInt()
        return when {
            m < 1 -> "just now"
            m < 60 -> "$m min ago"
            m < 24 * 60 -> "${m / 60} h ago"
            else -> "${m / 1440} d ago"
        }
    }
}
