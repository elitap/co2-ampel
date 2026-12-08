package io.github.elitap.co2ampel.data

import io.github.elitap.co2ampel.domain.DayAheadPrices
import io.github.elitap.co2ampel.domain.PricePoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.time.Instant

@Serializable
internal data class PriceDto(
    @SerialName("unix_seconds") val unixSeconds: List<Long> = emptyList(),
    val price: List<Double?> = emptyList(),
)

/** Day-Ahead-Preise direkt von api.energy-charts.info (öffentlich, ohne Schlüssel, nur HTTPS). */
class PriceRepository(private val client: OkHttpClient = Co2Repository.sharedClient) {

    /** Preise von heute (und morgen, sobald veröffentlicht) oder null bei Fehler. */
    suspend fun dayAhead(bzn: String): DayAheadPrices? = withContext(Dispatchers.IO) {
        try {
            val url = BASE.toHttpUrl().newBuilder().addQueryParameter("bzn", bzn).build()
            val request = Request.Builder().url(url).header("Accept", "application/json").build()
            client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val text = resp.body.string().takeIf { it.length <= MAX_CHARS } ?: return@use null
                parse(bzn, text)
            }
        } catch (_: IOException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    companion object {
        private const val BASE = "https://api.energy-charts.info/price"
        private const val MAX_CHARS = 500_000
        private val json = Json { ignoreUnknownKeys = true }

        fun parse(bzn: String, text: String): DayAheadPrices? = runCatching {
            val dto = json.decodeFromString(PriceDto.serializer(), text)
            val points = dto.unixSeconds.zip(dto.price)
                .mapNotNull { (t, p) -> p?.let { PricePoint(Instant.ofEpochSecond(t), it) } }
            DayAheadPrices(bzn, points).takeIf { points.isNotEmpty() }
        }.getOrNull()
    }
}
