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
    fun `silence threshold is configurable`() {
        val reading = live(noonUtc - 40 * 60_000L)
        assertEquals(SiteStatus.Generating, SiteHealth.statusOf(reading, site, noonUtc))
        assertEquals(SiteStatus.Offline, SiteHealth.statusOf(reading, site, noonUtc, staleMs = 30 * 60_000L))
    }

    @Test
    fun `voltage band follows the site's grid standard and rejects an invalid custom band`() {
        val base = SiteConfig(sno = "S1", name = "S", sourceUrl = "x", apiOrigin = "https://h")
        assertEquals(216.0 to 254.4, base.voltageBand.let { it.low to it.high })
        assertEquals("IEC 207–253 V", base.copy(gridStandard = GridStandard.IEC).voltageBand.label)
        assertEquals(220.0 to 250.0, base.copy(gridStandard = GridStandard.CUSTOM, customGridLow = 220.0, customGridHigh = 250.0).voltageBand.let { it.low to it.high })
        assertEquals("TNEB", base.copy(gridStandard = GridStandard.CUSTOM, customGridLow = 260.0, customGridHigh = 250.0).voltageBand.name)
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
