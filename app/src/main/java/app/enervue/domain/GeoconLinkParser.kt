package app.enervue.domain

import java.net.URI
import java.net.URLDecoder

/** Turns a GeoCon public-dashboard link (or any text containing one) into a [SiteConfig] draft. */
object GeoconLinkParser {

    sealed interface Result {
        data class Success(val draft: SiteConfig) : Result
        data class Failure(val reason: String) : Result
    }

    private val urlInText = Regex("""https?://[^\s"'<>]+""", RegexOption.IGNORE_CASE)
    private val snoPattern = Regex("^[A-Za-z0-9_-]{4,40}$")

    fun parse(input: String, now: Long = System.currentTimeMillis()): Result {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return Result.Failure("Paste your GeoCon dashboard link")
        val raw = urlInText.find(trimmed)?.value?.trimEnd('.', ',', ')', ']')
            ?: return Result.Failure("That doesn't look like a link. It should start with https://")

        val uri = runCatching { URI(raw.replace(" ", "%20")) }.getOrNull()
        val host = uri?.host
        if (uri == null || host.isNullOrBlank()) return Result.Failure("The link is not a valid URL")

        val params = parseQuery(uri.rawQuery)
        val sno = params["sno"]?.trim().orEmpty()
        if (sno.isEmpty()) return Result.Failure("The link has no logger serial number (sno=…). Copy the full dashboard link.")
        if (!snoPattern.matches(sno)) return Result.Failure("Serial number \"$sno\" looks invalid")

        val port = if (uri.port == -1) "" else ":${uri.port}"
        val origin = "${uri.scheme.lowercase()}://${host.lowercase()}$port"

        return Result.Success(
            SiteConfig(
                sno = sno,
                name = params["nn"]?.takeIf { it.isNotBlank() } ?: sno,
                model = params["dt"]?.takeIf { it.isNotBlank() },
                rating = (params["rating"] ?: params["rat"])?.takeIf { it.isNotBlank() },
                acKw = params["ac"].toPositiveDouble() ?: (params["rating"] ?: params["rat"]).kwFromLabel(),
                dcKw = params["dc"].toPositiveDouble(),
                address = params["adr"]?.takeIf { it.isNotBlank() },
                lat = params["lat"]?.toDoubleOrNull()?.takeIf { it in -90.0..90.0 },
                lon = params["lon"]?.toDoubleOrNull()?.takeIf { it in -180.0..180.0 },
                sourceUrl = raw,
                apiOrigin = origin,
                addedAt = now,
            ),
        )
    }

    private fun parseQuery(raw: String?): Map<String, String> {
        if (raw.isNullOrEmpty()) return emptyMap()
        return raw.split('&').mapNotNull { part ->
            if (part.isEmpty()) return@mapNotNull null
            val i = part.indexOf('=')
            val key = decode(if (i < 0) part else part.substring(0, i))
            val value = if (i < 0) "" else decode(part.substring(i + 1))
            key to value
        }.toMap()
    }

    private fun decode(s: String): String = runCatching { URLDecoder.decode(s, Charsets.UTF_8) }.getOrDefault(s)

    private fun String?.toPositiveDouble(): Double? = this?.trim()?.toDoubleOrNull()?.takeIf { it > 0 }

    /** "5kW" → 5.0, "5.5kVA" → 5.5. */
    private fun String?.kwFromLabel(): Double? =
        this?.let { Regex("""([0-9]+(?:\.[0-9]+)?)\s*k""", RegexOption.IGNORE_CASE).find(it)?.groupValues?.get(1)?.toDoubleOrNull() }
}
