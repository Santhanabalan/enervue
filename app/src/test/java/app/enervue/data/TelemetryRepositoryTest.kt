package app.enervue.data

import app.enervue.domain.SiteConfig
import java.io.File
import java.nio.file.Files
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class TelemetryRepositoryTest {
    private val server = MockWebServer()
    private lateinit var cacheDir: File
    private val api = TelemetryApi()

    @Before fun setUp() {
        server.start()
        cacheDir = Files.createTempDirectory("ev").toFile()
    }

    @After fun tearDown() {
        server.close()
        cacheDir.deleteRecursively()
    }

    private fun site() = SiteConfig(sno = "S4EXG1330000288", name = "Test", sourceUrl = "x", apiOrigin = server.url("/").toString().trimEnd('/'))

    private fun json(body: String) = MockResponse.Builder().body(body).addHeader("Content-Type", "application/json").build()

    private val dayBody = """{"items":[{"createdAt":"2026-12-09T06:00:00.000Z","ed":{"pvp":3200,"ep":3000,"gv":240.5,"it":51,"tskWh":120,
        "gov":false,"guv":true,"irs":true,"grs":true,"is":true,"rat":"5.5kVA","vac_r":231.2}}]}"""

    @Test
    fun `fetches an IST day window and caches finalised days on disk`() = runTest {
        server.enqueue(json(dayBody))
        val now = Instant.parse("2026-12-10T10:00:00Z").toEpochMilli()
        val repo = TelemetryRepository(api, cacheDir, clock = { now })

        val samples = repo.day(site(), LocalDate.parse("2026-12-09"))
        assertEquals(1, samples.size)
        val s = samples.single()
        assertEquals(3000.0, s.ep!!, 0.0)
        assertEquals(setOf("guv"), s.faults)
        assertEquals(231.2, s.extra["vac_r"]!!, 0.0)
        assertFalse("rat label is not numeric extra", "rat" in s.extra)

        val req = server.takeRequest().url
        assertEquals("cr", req.queryParameter("op"))
        assertEquals("2026-12-08T18:30:00Z", req.queryParameter("startingTime"))
        assertEquals("2026-12-09T18:29:59.999Z", req.queryParameter("endTime"))
        assertTrue(File(cacheDir, "S4EXG1330000288/2026-12-09.json").exists())

        // A fresh repository reads the finished day from disk without touching the network.
        val again = TelemetryRepository(api, cacheDir, clock = { now }).day(site(), LocalDate.parse("2026-12-09"))
        assertEquals(samples, again)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `does not persist the current day and skips future days`() = runTest {
        server.enqueue(json(dayBody))
        val now = Instant.parse("2026-12-10T10:00:00Z").toEpochMilli()
        val repo = TelemetryRepository(api, cacheDir, clock = { now })
        repo.day(site(), LocalDate.parse("2026-12-10"))
        assertFalse(File(cacheDir, "S4EXG1330000288/2026-12-10.json").exists())
        assertTrue(repo.day(site(), LocalDate.parse("2026-12-11")).isEmpty())
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `verify follows redirects and reports the answering origin`() = runTest {
        val target = MockWebServer().apply { start() }
        target.enqueue(json("""{"sno":"S4EXG1330000288","todayGen":14,"monthGen":115,"totalGen":137,"totalCuf":19.4,"lastPacketDate":"2026-12-10T12:31:03.001Z"}"""))
        server.enqueue(MockResponse.Builder().code(301).addHeader("Location", target.url("/api/telemetry?sno=S4EXG1330000288&op=gen")).build())

        val verified = api.verify(site().apiOrigin, "S4EXG1330000288")
        assertEquals(target.url("/").toString().trimEnd('/'), verified.origin)
        assertEquals(137.0, verified.gen.totalKwh!!, 0.0)
        target.close()
    }

    @Test(expected = ApiException::class)
    fun `surfaces API error messages`() = runTest {
        server.enqueue(json("""{"message":"Invalid or unsupported operation: undefined"}"""))
        api.gen(site().apiOrigin, "S4EXG1330000288")
    }
}
