package app.enervue.domain

enum class SiteStatus { Loading, Generating, Online, Sleeping, Offline, GridOutage, Fault }

object SiteHealth {
    /** A logger that has not reported for this long is considered silent. */
    const val STALE_MS = 45 * 60_000L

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

    val SiteStatus.isProblem: Boolean get() = this == SiteStatus.Offline || this == SiteStatus.GridOutage || this == SiteStatus.Fault
}

sealed interface Alert {
    data class Problem(val status: SiteStatus) : Alert
    data class Recovered(val from: SiteStatus) : Alert
}

/** Decides when a status change deserves a notification, so users hear about transitions, not every poll. */
object AlertPolicy {
    fun decide(previous: SiteStatus?, current: SiteStatus): Alert? = with(SiteHealth) {
        when {
            current == SiteStatus.Loading -> null
            current.isProblem && current != previous -> Alert.Problem(current)
            previous != null && previous.isProblem && !current.isProblem && current != SiteStatus.Sleeping -> Alert.Recovered(previous)
            else -> null
        }
    }
}
