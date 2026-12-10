package app.enervue.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GeoconLinkParserTest {

    private val link = "https://www.geocon-iot.com/public/dashWebkitEx?sno=S4EXG1330000288&nn=Vasu%20T&dt=G1&rat=5kW" +
        "&rating=5kW&ac=5&dc=3.3&adr=CP2J%2BGQ4%2C%20Maruthur%20south%2C%20Tamil%20Nadu%20614714&lat=10.4012674&lon=79.731991"

    @Test
    fun `parses every field from a full dashboard link`() {
        val site = (GeoconLinkParser.parse(link, now = 42) as GeoconLinkParser.Result.Success).draft
        assertEquals("S4EXG1330000288", site.sno)
        assertEquals("Vasu T", site.name)
        assertEquals("G1", site.model)
        assertEquals("5kW", site.rating)
        assertEquals(5.0, site.acKw!!, 0.0)
        assertEquals(3.3, site.dcKw!!, 0.0)
        assertEquals("CP2J+GQ4, Maruthur south, Tamil Nadu 614714", site.address)
        assertEquals(10.4012674, site.lat!!, 1e-9)
        assertEquals(79.731991, site.lon!!, 1e-9)
        assertEquals("https://www.geocon-iot.com", site.apiOrigin)
        assertEquals(42L, site.addedAt)
    }

    @Test
    fun `extracts the link from shared text and falls back for missing optional fields`() {
        val shared = "Check my solar: https://solar.example.org:8443/public/dash?sno=ABC123&rat=5.5kVA."
        val site = (GeoconLinkParser.parse(shared) as GeoconLinkParser.Result.Success).draft
        assertEquals("ABC123", site.name)
        assertEquals(5.5, site.acKw!!, 0.0)
        assertNull(site.dcKw)
        assertNull(site.lat)
        assertEquals("https://solar.example.org:8443", site.apiOrigin)
        assertEquals("https://solar.example.org:8443/public/dash?sno=ABC123&rat=5.5kVA", site.sourceUrl)
    }

    @Test
    fun `rejects input without a usable serial number`() {
        assertTrue(GeoconLinkParser.parse("") is GeoconLinkParser.Result.Failure)
        assertTrue(GeoconLinkParser.parse("hello world") is GeoconLinkParser.Result.Failure)
        assertTrue(GeoconLinkParser.parse("https://www.geocon-iot.com/public/dashWebkitEx?nn=x") is GeoconLinkParser.Result.Failure)
        assertTrue(GeoconLinkParser.parse("https://h.com/p?sno=../../etc") is GeoconLinkParser.Result.Failure)
    }

    @Test
    fun `ignores out-of-range coordinates`() {
        val site = (GeoconLinkParser.parse("https://h.com/p?sno=ABCD&lat=200&lon=79") as GeoconLinkParser.Result.Success).draft
        assertNull(site.lat)
        assertEquals(79.0, site.lon!!, 0.0)
    }
}
