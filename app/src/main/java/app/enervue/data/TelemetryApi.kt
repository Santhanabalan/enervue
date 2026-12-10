package app.enervue.data

import app.enervue.data.SampleParser.double
import app.enervue.data.SampleParser.string
import app.enervue.domain.DayClose
import app.enervue.domain.GenSummary
import app.enervue.domain.LiveReading
import app.enervue.domain.MonthlyEnergy
import app.enervue.domain.Sample
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

class ApiException(message: String, cause: Throwable? = null) : IOException(message, cause)

/** Raw response of a range query: the parsed samples plus the original items for caching. */
class RangeResult(val samples: List<Sample>, val rawItems: JsonArray)

/** Client for the GeoCon `/api/telemetry` endpoint. All hosts come from the user's [app.enervue.domain.SiteConfig]. */
class TelemetryApi(
    private val client: OkHttpClient = defaultClient(),
    private val json: Json = Json { ignoreUnknownKeys = true; isLenient = true },
) {
    data class Verified(val origin: String, val gen: GenSummary)

    /** Calls `gen` against the origin from the link, following redirects, and returns the origin that actually answered. */
    suspend fun verify(origin: String, sno: String): Verified {
        val (body, finalUrl) = get(origin, mapOf("sno" to sno, "op" to "gen"))
        val gen = parseGen(body)
        if (gen.totalKwh == null && gen.lastPacketAt == null) throw ApiException("No data found for logger $sno")
        val u = finalUrl.toHttpUrlOrNull() ?: throw ApiException("Unexpected redirect target")
        val port = if (u.port == defaultPort(u.scheme)) "" else ":${u.port}"
        return Verified("${u.scheme}://${u.host}$port", gen)
    }

    suspend fun live(origin: String, sno: String): LiveReading {
        val body = get(origin, mapOf("sno" to sno, "op" to "live")).first
        val createdAt = body["createdAt"].string()?.let(::parseInstant) ?: throw ApiException("Live reading missing timestamp")
        val record = SampleParser.record(body["extractedData"]) ?: throw ApiException("Live reading has no data")
        return LiveReading(
            sample = SampleParser.fromRecord(createdAt, record),
            isOnline = body["isOnline"].string()?.toBooleanStrictOrNull() ?: false,
            lastSeenAt = body["lastSeenAt"].string()?.let(::parseInstant) ?: createdAt,
            ratingLabel = record["rat"].string(),
        )
    }

    suspend fun gen(origin: String, sno: String): GenSummary = parseGen(get(origin, mapOf("sno" to sno, "op" to "gen")).first)

    suspend fun range(origin: String, sno: String, start: Instant, end: Instant): RangeResult {
        val body = get(
            origin,
            mapOf("sno" to sno, "op" to "cr", "startingTime" to start.toString(), "endTime" to end.toString(), "interval" to "5", "fields" to "pvp"),
        ).first
        val items = body["items"] as? JsonArray ?: throw ApiException(body["message"].string() ?: "Unexpected range response")
        return RangeResult(parseItems(items), items)
    }

    fun parseItems(items: JsonArray): List<Sample> =
        items.mapNotNull { (it as? JsonObject)?.let(SampleParser::fromItem) }.sortedBy { it.t }

    /** One lifetime-counter reading per day near [timeOfDay]; the cheapest way to get the full daily history. */
    suspend fun dayCloses(origin: String, sno: String, from: LocalDate, to: LocalDate, zone: ZoneId, timeOfDay: String = "23:00"): List<DayClose> {
        val body = get(
            origin,
            mapOf("sno" to sno, "op" to "tod", "startDate" to from.toString(), "endDate" to to.toString(), "timeOfDay" to timeOfDay, "fields" to "tskWh"),
        ).first
        val items = body["items"] as? JsonArray ?: return emptyList()
        return parseItems(items).mapNotNull { s ->
            s.lifetimeKwh?.let { DayClose(Instant.ofEpochMilli(s.t).atZone(zone).toLocalDate(), it) }
        }.distinctBy { it.date }
    }

    suspend fun year(origin: String, sno: String, at: Instant, zone: ZoneId): MonthlyEnergy {
        val body = get(origin, mapOf("sno" to sno, "op" to "yg", "startingTime" to at.toString())).first
        val labels = (body["labels"] as? JsonArray)?.map { it.string().orEmpty() }.orEmpty()
        val kwh = (body["dkWh"] as? JsonArray)?.map { it.double() }.orEmpty()
        return MonthlyEnergy(at.atZone(zone).year, labels, kwh)
    }

    private fun parseGen(body: JsonObject) = GenSummary(
        todayKwh = body["todayGen"].double(),
        monthKwh = body["monthGen"].double(),
        totalKwh = body["totalGen"].double(),
        totalCuf = body["totalCuf"].double(),
        lastPacketAt = body["lastPacketDate"].string()?.let(::parseInstant),
    )

    private suspend fun get(origin: String, params: Map<String, String>): Pair<JsonObject, String> {
        val base = "${origin.trimEnd('/')}/api/telemetry".toHttpUrlOrNull() ?: throw ApiException("Invalid API origin $origin")
        val url = base.newBuilder().apply { params.forEach { (k, v) -> addQueryParameter(k, v) } }.build()
        val request = Request.Builder().url(url).header("Accept", "application/json").build()
        return client.newCall(request).await().use { res ->
            val text = res.body.string()
            if (!res.isSuccessful) throw ApiException("Server returned ${res.code}")
            val obj = runCatching { json.parseToJsonElement(text).jsonObject }.getOrElse { throw ApiException("Server returned an unexpected response", it) }
            val message = obj["message"].string()
            if (message != null && obj.size <= 2) throw ApiException(message)
            obj to res.request.url.toString()
        }
    }

    private fun parseInstant(s: String): Long? = runCatching { Instant.parse(s).toEpochMilli() }.getOrNull()

    private fun defaultPort(scheme: String) = if (scheme == "https") 443 else 80

    companion object {
        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }
}

private suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
    enqueue(object : Callback {
        override fun onResponse(call: Call, response: Response) = cont.resume(response) { _, r, _ -> r.close() }
        override fun onFailure(call: Call, e: IOException) {
            if (!cont.isCancelled) cont.resumeWithException(ApiException(e.message ?: "Network error", e))
        }
    })
    cont.invokeOnCancellation { runCatching { cancel() } }
}
