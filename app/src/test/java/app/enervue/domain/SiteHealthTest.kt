package app.enervue.domain

import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SiteHealthTest {
    private val site = SolarSite(10.4, 79.73, 3.3, 5.0, ZoneId.of("Asia/Kolkata"))
    private val noonUtc = Instant.parse("2026-12-10T06:40:00Z").toEpochMilli()
    private val nightUtc = Instant.parse("2026-12-10T18:40:00Z").toEpochMilli()

    private fun live(at: Long, ep: Double = 2500.0, gv: Double = 240.0, faults: Set<String> = emptySet()) =
        LiveReading(Sample(t = at, ep = ep, gv = gv, faults = faults), isOnline = true, lastSeenAt = at, ratingLabel = null)

    @Test
    fun `classifies generating, outage, fault, offline and night sleep`() {
        assertEquals(SiteStatus.Generating, SiteHealth.statusOf(live(noonUtc), site, noonUtc))
        assertEquals(SiteStatus.GridOutage, SiteHealth.statusOf(live(noonUtc, ep = 0.0, gv = 0.0, faults = setOf("guv")), site, noonUtc))
        assertEquals(SiteStatus.Fault, SiteHealth.statusOf(live(noonUtc, ep = 0.0, faults = setOf("gov")), site, noonUtc))
        assertEquals(SiteStatus.Offline, SiteHealth.statusOf(live(noonUtc - 2 * 3_600_000), site, noonUtc))
        assertEquals(SiteStatus.Sleeping, SiteHealth.statusOf(live(nightUtc - 5 * 3_600_000, ep = 0.0), site, nightUtc))
        // Dusk PV under-voltage alone is not a fault.
        assertEquals(SiteStatus.Online, SiteHealth.statusOf(live(noonUtc, ep = 0.0, faults = setOf("pvuv")), site, noonUtc))
    }

    @Test
    fun `alerts only on transitions into and out of problems`() {
        assertEquals(Alert.Problem(SiteStatus.GridOutage), AlertPolicy.decide(SiteStatus.Generating, SiteStatus.GridOutage))
        assertNull(AlertPolicy.decide(SiteStatus.GridOutage, SiteStatus.GridOutage))
        assertEquals(Alert.Problem(SiteStatus.Offline), AlertPolicy.decide(SiteStatus.GridOutage, SiteStatus.Offline))
        assertEquals(Alert.Recovered(SiteStatus.GridOutage), AlertPolicy.decide(SiteStatus.GridOutage, SiteStatus.Generating))
        assertNull(AlertPolicy.decide(SiteStatus.Offline, SiteStatus.Sleeping))
        assertNull(AlertPolicy.decide(null, SiteStatus.Generating))
        assertNull(AlertPolicy.decide(SiteStatus.Generating, SiteStatus.Sleeping))
    }
}
