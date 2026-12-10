package app.enervue.data

import app.enervue.domain.Faults
import app.enervue.domain.Sample
import java.time.Instant
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Lenient decoding of the GeoCon `ed` / `extractedData` record into a [Sample]. */
internal object SampleParser {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val typed = setOf("pvv", "pvi", "pvp", "ep", "iv", "ii", "iHz", "gv", "gHz", "dcv", "it", "tskWh")
    private val ignoredNumeric = setOf("tkWh", "s1", "s2", "s3")

    fun fromItem(item: JsonObject): Sample? {
        val t = item["createdAt"].string()?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() } ?: return null
        val record = record(item["ed"]) ?: record(item["extractedData"]) ?: return null
        return fromRecord(t, record)
    }

    fun record(element: JsonElement?): JsonObject? = when (element) {
        is JsonObject -> element
        is JsonPrimitive -> element.contentOrNull?.let { runCatching { json.parseToJsonElement(it).jsonObject }.getOrNull() }
        else -> null
    }

    fun fromRecord(t: Long, r: JsonObject): Sample {
        fun d(k: String) = r[k].double()
        fun b(k: String) = r[k].bool() == true
        val extra = buildMap {
            for ((k, v) in r) {
                if (k in typed || k in ignoredNumeric) continue
                val p = v as? JsonPrimitive ?: continue
                if (p.isString) continue
                p.doubleOrNull?.let { put(k, it) }
            }
        }
        return Sample(
            t = t,
            pvv = d("pvv"), pvi = d("pvi"), pvp = d("pvp"), ep = d("ep"),
            iv = d("iv"), ii = d("ii"), iHz = d("iHz"), gv = d("gv"), gHz = d("gHz"),
            dcv = d("dcv"), temp = d("it"), lifetimeKwh = d("tskWh"),
            faults = Faults.labels.keys.filterTo(LinkedHashSet()) { b(it) },
            inverterRelay = b("irs"), gridRelay = b("grs"), systemOn = b("is"),
            extra = extra,
        )
    }

    fun JsonElement?.string(): String? = (this as? JsonPrimitive)?.contentOrNull
    fun JsonElement?.double(): Double? = (this as? JsonPrimitive)?.let { if (it.isString) it.content.toDoubleOrNull() else it.doubleOrNull }
    private fun JsonElement?.bool(): Boolean? = (this as? JsonPrimitive)?.booleanOrNull
}
