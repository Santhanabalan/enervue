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
) {
    val zone: java.time.ZoneId get() = runCatching { java.time.ZoneId.of(zoneId) }.getOrDefault(java.time.ZoneId.systemDefault())
    val hasLocation: Boolean get() = lat != null && lon != null
    val capacityKw: Double? get() = dcKw ?: acKw
}

@Serializable
data class UserPrefs(
    val tariffPerKwh: Double = 6.0,
    val currency: String = "₹",
    val co2KgPerKwh: Double = 0.716,
    val performanceRatio: Double = 0.8,
    val alertsEnabled: Boolean = true,
    val dailySummaryEnabled: Boolean = true,
    /** Whether EnerVue has already asked for the notification permission, so it never nags. */
    val notificationsPrompted: Boolean = false,
)
