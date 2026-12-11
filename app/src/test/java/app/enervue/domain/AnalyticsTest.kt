package app.enervue.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AnalyticsTest {
    private val ist = ZoneId.of("Asia/Kolkata")
    private val site = SolarSite(lat = 10.4012674, lon = 79.731991, dcKw = 3.3, acKw = 5.0, zone = ist)

    private fun at(iso: String, ep: Double = 0.0, gv: Double = 240.0, lifetime: Double? = null, faults: Set<String> = emptySet(), relays: Boolean = true) =
        Sample(t = Instant.parse(iso).toEpochMilli(), ep = ep, gv = gv, lifetimeKwh = lifetime, faults = faults, gridRelay = relays, inverterRelay = relays, systemOn = relays)

    @Test
    fun `solar elevation peaks near local noon in December`() {
        val noon = SolarModel.elevation(Instant.parse("2026-12-10T06:40:00Z").toEpochMilli(), 10.4, 79.73)
        val midnight = SolarModel.elevation(Instant.parse("2026-12-10T18:40:00Z").toEpochMilli(), 10.4, 79.73)
        assertTrue("noon $noon", noon in 54.0..59.0)
        assertTrue(midnight < -50)
    }

    @Test
    fun `clear-sky expectation is plausible, capped by AC rating, and absent without a location`() {
        val kwh = SolarModel.expectedKwh(LocalDate.parse("2026-12-10"), site)!!
        assertTrue("expected $kwh", kwh in 14.0..20.0)
        assertEquals(5000.0, SolarModel.clearSkyWatts(Instant.parse("2026-12-10T06:40:00Z").toEpochMilli(), site.copy(dcKw = 50.0)), 0.0)
        assertNull(SolarModel.expectedKwh(LocalDate.parse("2026-12-10"), site.copy(lat = null)))
    }

    @Test
    fun `integrates power with trapezoids and skips long gaps`() {
        val s = listOf(
            at("2026-12-10T05:00:00Z", ep = 1000.0),
            at("2026-12-10T06:00:00Z", ep = 3000.0),
            at("2026-12-10T06:15:00Z", ep = 3000.0),
            at("2026-12-10T06:30:00Z", ep = 1000.0),
        )
        assertEquals(1.25, Analytics.integrateKwh(s), 1e-9)
    }

    @Test
    fun `daily energy diffs IST day closes and honours a baseline`() {
        val s = listOf(
            at("2026-12-08T03:00:00Z", lifetime = 100.0), at("2026-12-08T12:00:00Z", lifetime = 110.0),
            at("2026-12-08T19:00:00Z", lifetime = 110.0), // 00:30 IST on 9 Dec
            at("2026-12-09T12:00:00Z", lifetime = 123.0),
        )
        assertEquals(listOf(10.0, 13.0), Analytics.dailyEnergy(s, ist).map { it.kwh })
        assertEquals(listOf(16.0, 13.0), Analytics.dailyEnergy(s, ist, previousClose = 94.0).map { it.kwh })
        assertEquals(LocalDate.parse("2026-12-09"), Analytics.dailyEnergy(s, ist).last().date)
    }

    @Test
    fun `merges co-occurring flags into one grid outage and estimates lost energy`() {
        val s = listOf(
            at("2026-12-10T05:00:00Z", ep = 3000.0),
            at("2026-12-10T05:15:00Z", gv = 0.0, faults = setOf("guv", "guf"), relays = false),
            at("2026-12-10T05:30:00Z", faults = setOf("guv", "ioc"), relays = false),
            at("2026-12-10T05:45:00Z", ep = 2900.0),
            at("2026-12-10T12:25:00Z", faults = setOf("pvuv"), relays = false), // 17:55 IST, dusk
            at("2026-12-11T01:00:00Z", ep = 500.0),
        )
        val incidents = Analytics.incidents(s, site)
        assertEquals(2, incidents.size)
        val outage = incidents.single { it.severity == Severity.Warning }
        assertEquals(IncidentType.GridOutage, outage.type)
        assertEquals(30, outage.durationMin)
        assertEquals(2, outage.samples)
        assertTrue(outage.flags.containsAll(listOf("Grid Under Voltage", "Inverter Over Current")))
        assertTrue("lost ${outage.lostKwh}", outage.lostKwh in 1.2..1.8)
        val dusk = incidents.single { it.severity == Severity.Info }
        assertEquals(IncidentType.DuskShutdown, dusk.type)
        assertEquals(15, dusk.durationMin)
        assertFalse(dusk.ongoing)
        assertFalse("relay open at dusk is expected", "Grid relay open" in dusk.flags)
    }

    @Test
    fun `cuf counts only elapsed time, from the first packet to now`() {
        val from = LocalDate.parse("2026-12-02")
        val to = LocalDate.parse("2026-12-11")
        val firstPacket = Instant.parse("2026-12-02T04:30:00Z").toEpochMilli() // 10:00 IST
        val now = Instant.parse("2026-12-11T10:30:00Z").toEpochMilli() // 16:00 IST
        val days = Analytics.elapsedDays(from, to, ist, firstPacket, now)
        assertEquals(9.0 - 10.0 / 24 + 16.0 / 24, days, 1e-9)
        assertEquals(10.0, Analytics.elapsedDays(from, to, ist, null, Instant.parse("2026-12-20T00:00:00Z").toEpochMilli()), 1e-9)
        assertEquals(132.0 / (3.3 * 24 * 10) * 100, Analytics.cuf(132.0, 3.3, 10.0)!!, 1e-9)
        assertNull(Analytics.cuf(132.0, 3.3, 0.0))
    }

    @Test
    fun `grid quality reports in-band share and ignores outage zeros`() {
        val q = Analytics.gridQuality(
            listOf(at("2026-12-10T05:00:00Z", gv = 240.0), at("2026-12-10T05:15:00Z", gv = 260.0), at("2026-12-10T05:30:00Z", gv = 0.0)),
        )
        assertEquals(50.0, q.voltageInBandPct!!, 0.0)
        assertEquals(260.0, q.voltage.max!!, 0.0)
    }

    @Test
    fun `heatmap keeps the max power per slot and marks empty slots`() {
        val hm = Analytics.heatmap(
            listOf(at("2026-12-10T05:00:00Z", ep = 1000.0), at("2026-12-10T05:10:00Z", ep = 1500.0)),
            ist,
        )
        assertEquals(1, hm.days.size)
        assertEquals(1500f, hm.cells[0][21], 0f) // 10:30–10:59 IST
        assertTrue(hm.cells[0][0].isNaN())
    }
}
