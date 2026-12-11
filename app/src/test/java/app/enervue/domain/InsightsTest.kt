package app.enervue.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InsightsTest {
    private val ist = ZoneId.of("Asia/Kolkata")
    private val site = SolarSite(10.4012674, 79.731991, 3.3, 5.0, ist)
    private val day = LocalDate.parse("2026-12-10")

    @Test
    fun `sunset is around 17-50 IST in December at the site and needs a location`() {
        val t = Insights.sunset(day, site)!!
        val local = Instant.ofEpochMilli(t).atZone(ist).toLocalTime()
        assertTrue("sunset $local", local.hour == 17 && local.minute in 40..59)
        assertNull(Insights.sunset(day, site.copy(lat = null)))
    }

    @Test
    fun `remaining today scales the rest of the clear-sky curve by today's ratio`() {
        val noon = Instant.parse("2026-12-10T06:40:00Z").toEpochMilli() // 12:10 IST, roughly half the day's energy done
        val fullDay = SolarModel.expectedKwh(day, site)!!
        val onTrack = Insights.remainingToday(noon, day, site, actualSoFarKwh = fullDay / 2)!!
        assertTrue("onTrack $onTrack", onTrack in fullDay * 0.4..fullDay * 0.6)
        val cloudy = Insights.remainingToday(noon, day, site, actualSoFarKwh = fullDay / 4)!!
        assertEquals(onTrack / 2, cloudy, onTrack * 0.05)
        assertNull("too early to judge", Insights.remainingToday(Instant.parse("2026-12-10T01:10:00Z").toEpochMilli(), day, site, 0.1))
        assertEquals(0.0, Insights.remainingToday(Instant.parse("2026-12-10T14:00:00Z").toEpochMilli(), day, site, 14.0)!!, 1e-9)
    }

    @Test
    fun `month projection adds the finished-day average for each day left`() {
        val finished = mapOf(
            LocalDate.parse("2026-11-30") to 99.0, // previous month is ignored
            LocalDate.parse("2026-12-08") to 14.0,
            LocalDate.parse("2026-12-09") to 16.0,
            day to 50.0, // today is not a finished day
        )
        // 21 days left after 10 Dec at 15 kWh/day, plus 120 so far and 2 still to come today.
        assertEquals(120.0 + 2.0 + 21 * 15.0, Insights.monthProjection(day, 120.0, finished, 2.0)!!, 1e-9)
        assertNull(Insights.monthProjection(LocalDate.parse("2026-12-01"), 5.0, finished, null))
    }

    @Test
    fun `change is relative to the reference`() {
        assertEquals(25.0, Insights.change(15.0, 12.0)!!, 1e-9)
        assertNull(Insights.change(15.0, 0.0))
    }
}
