package app.enervue.domain

import kotlinx.serialization.Serializable

/**
 * A monitored site, built entirely from the GeoCon dashboard link the user supplied during setup.
 * Optional fields stay null when the link does not carry them; features that need them degrade gracefully.
 */
@Serializable
data class SiteConfig(
    val sno: String,
    val name: String,
    val model: String? = null,
    val rating: String? = null,
    val acKw: Double? = null,
    val dcKw: Double? = null,
    val address: String? = null,
    val lat: Double? = null,
    val lon: Double? = null,
    /** The link exactly as the user provided it. */
    val sourceUrl: String,
    /** Scheme + host of the telemetry API after following redirects at setup, e.g. `https://solar.example.com`. */
    val apiOrigin: String,
    /** Time zone the logger's day boundaries use. GeoCon buckets days in IST. */
    val zoneId: String = "Asia/Kolkata",
    val addedAt: Long = 0L,
    /** Supply standard the grid voltage is judged against. */
    val gridStandard: GridStandard = GridStandard.TNEB,
    val customGridLow: Double? = null,
    val customGridHigh: Double? = null,
    /** Inverter temperature above which EnerVue warns. */
    val tempLimitC: Double = DEFAULT_TEMP_LIMIT_C,
) {
    /** The active voltage band; an invalid custom band falls back to TNEB. */
    val voltageBand: VoltageBand
        get() = if (gridStandard == GridStandard.CUSTOM && customGridLow != null && customGridHigh != null && customGridLow < customGridHigh) {
            VoltageBand("Custom", customGridLow, customGridHigh, "your limits")
        } else {
            (if (gridStandard == GridStandard.CUSTOM) GridStandard.TNEB else gridStandard).band!!
        }

    val zone: java.time.ZoneId get() = runCatching { java.time.ZoneId.of(zoneId) }.getOrDefault(java.time.ZoneId.systemDefault())
    val hasLocation: Boolean get() = lat != null && lon != null
    val capacityKw: Double? get() = dcKw ?: acKw

    companion object {
        const val DEFAULT_TEMP_LIMIT_C = 70.0
    }
}

@Serializable
enum class GridStandard(val title: String, val band: VoltageBand?) {
    // TNERC Standards of Performance reg. 14 (2013 amendment): 240 V single phase, +6% / -10%.
    TNEB("TNEB", VoltageBand("TNEB", 216.0, 254.4, "240 V +6% / −10%")),
    // IEC 60038: 230 V ±10%.
    IEC("IEC", VoltageBand("IEC", 207.0, 253.0, "230 V ±10%")),
    CUSTOM("Custom", null),
}

data class VoltageBand(val name: String, val low: Double, val high: Double, val basis: String) {
    val label: String get() = "$name ${low.plain()}–${high.plain()} V"
    operator fun contains(v: Double) = v in low..high
    private fun Double.plain() = toBigDecimal().stripTrailingZeros().toPlainString()
}

@Serializable
data class UserPrefs(
    val tariffPerKwh: Double = 6.0,
    val currency: String = "₹",
    val co2KgPerKwh: Double = 0.716,
    val performanceRatio: Double = 0.8,
    val alertsEnabled: Boolean = true,
    val dailySummaryEnabled: Boolean = true,
    /** Minutes between background checks; 0 turns background monitoring off. */
    val checkIntervalMinutes: Int = 15,
    /** Minutes without a packet in daylight before the logger counts as offline. */
    val silentAlertMinutes: Int = 45,
    /** Whether EnerVue has already asked for the notification permission, so it never nags. */
    val notificationsPrompted: Boolean = false,
    /** Whether the overview alert card can be dismissed; otherwise it stays while alerts are active. */
    val alertCardDismissible: Boolean = false,
    /** Alert keys (date-prefixed) the user dismissed; a new kind of alert or a new day shows the card again. */
    val dismissedAlerts: Set<String> = emptySet(),
)
