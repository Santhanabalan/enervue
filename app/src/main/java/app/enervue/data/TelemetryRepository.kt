package app.enervue.data

import app.enervue.domain.DayClose
import app.enervue.domain.GenSummary
import app.enervue.domain.LiveReading
import app.enervue.domain.MonthlyEnergy
import app.enervue.domain.Sample
import app.enervue.domain.SiteConfig
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonArray

/**
 * Fetches telemetry with stale-while-revalidate friendly caching:
 * finished days are immutable and kept on disk forever; the current day is cached in memory for [todayTtlMs].
 */
class TelemetryRepository(
    private val api: TelemetryApi,
    private val cacheDir: File,
    private val clock: () -> Long = System::currentTimeMillis,
    private val todayTtlMs: Long = 60_000,
) {
    private data class Entry(val samples: List<Sample>, val final: Boolean, val at: Long)

    private val memory = ConcurrentHashMap<String, Entry>()
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun live(site: SiteConfig): LiveReading = api.live(site.apiOrigin, site.sno)

    suspend fun gen(site: SiteConfig): GenSummary = api.gen(site.apiOrigin, site.sno)

    suspend fun year(site: SiteConfig, year: Int): MonthlyEnergy {
        val at = LocalDate.of(year, 6, 15).atStartOfDay(site.zone).toInstant()
        return api.year(site.apiOrigin, site.sno, at, site.zone)
    }

    /** Day-close lifetime counter readings, used as baselines and to find the commissioning date. */
    suspend fun dayCloses(site: SiteConfig, from: LocalDate, to: LocalDate): List<DayClose> =
        api.dayCloses(site.apiOrigin, site.sno, from, to, site.zone)

    suspend fun day(site: SiteConfig, date: LocalDate, forceRefresh: Boolean = false): List<Sample> {
        val zone = site.zone
        val start = date.atStartOfDay(zone).toInstant()
        val end = date.plusDays(1).atStartOfDay(zone).toInstant()
        val now = clock()
        if (start.toEpochMilli() > now) return emptyList()
        // Allow late uploads for a couple of hours after midnight before treating a day as final.
        val isFinal = now >= end.toEpochMilli() + FINAL_GRACE_MS
        val key = "${site.sno}/$date"

        if (!forceRefresh) {
            memory[key]?.let { if (it.final || now - it.at < todayTtlMs) return it.samples }
        }
        val file = File(cacheDir, "${site.sno}/$date.json")
        if (isFinal && !forceRefresh) {
            readCache(file)?.let { memory[key] = Entry(it, true, now); return it }
        }
        val result = api.range(site.apiOrigin, site.sno, start, end.minusMillis(1))
        memory[key] = Entry(result.samples, isFinal, now)
        if (isFinal) writeCache(file, result.rawItems)
        return result.samples
    }

    /** Samples for an inclusive date range, fetched with bounded parallelism and returned in time order. */
    suspend fun range(
        site: SiteConfig,
        from: LocalDate,
        to: LocalDate,
        forceRefresh: Boolean = false,
        onProgress: ((done: Int, total: Int) -> Unit)? = null,
    ): List<Sample> = coroutineScope {
        val gate = Semaphore(PARALLELISM)
        val days = generateSequence(from) { it.plusDays(1) }.takeWhile { !it.isAfter(to) }.toList()
        val done = java.util.concurrent.atomic.AtomicInteger(0)
        days.map { d ->
            async {
                gate.withPermit { day(site, d, forceRefresh = forceRefresh && isRecent(site, d)) }
                    .also { onProgress?.invoke(done.incrementAndGet(), days.size) }
            }
        }
            .awaitAll()
            .flatten()
    }

    fun cachedBytes(): Long = cacheDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    fun clearCache() {
        memory.clear()
        cacheDir.deleteRecursively()
    }

    private fun isRecent(site: SiteConfig, d: LocalDate): Boolean =
        !d.isBefore(Instant.ofEpochMilli(clock()).atZone(site.zone).toLocalDate().minusDays(1))

    private suspend fun readCache(file: File): List<Sample>? = withContext(Dispatchers.IO) {
        if (!file.exists()) return@withContext null
        runCatching { api.parseItems(json.parseToJsonElement(file.readText()).jsonArray) }.getOrNull()
    }

    private suspend fun writeCache(file: File, items: JsonArray) = withContext(Dispatchers.IO) {
        runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(items.toString())
            tmp.renameTo(file)
        }
    }

    companion object {
        const val FINAL_GRACE_MS = 2 * 3_600_000L
        private const val PARALLELISM = 4
    }
}
