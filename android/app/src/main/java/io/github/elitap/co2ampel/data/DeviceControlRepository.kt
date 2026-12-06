package io.github.elitap.co2ampel.data

import io.github.elitap.co2ampel.BuildConfig
import io.github.elitap.co2ampel.domain.DeviceControl
import io.github.elitap.co2ampel.domain.DeviceControlFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.Base64

/** Ergebnis eines Zugriffs auf `geraete.yaml` über die GitHub-API. */
sealed interface ControlResult {
    data class Loaded(val control: DeviceControl, val sha: String) : ControlResult
    data object BadToken : ControlResult
    data object NoRights : ControlResult
    data object Conflict : ControlResult
    data object Failed : ControlResult
}

/**
 * Liest und schreibt die Steuerdatei der WostAnzeigen (BuildConfig.CONTROL_REPO, BuildConfig.CONTROL_PATH)
 * über die GitHub-Contents-API. Lesen geht ohne Schlüssel, Schreiben braucht einen Schlüssel mit
 * Schreibrecht auf „Contents“ in diesem Repo.
 */
class DeviceControlRepository(
    private val repo: String = BuildConfig.CONTROL_REPO,
    private val path: String = BuildConfig.CONTROL_PATH,
    private val branch: String = BuildConfig.CONTROL_BRANCH,
    private val client: OkHttpClient = Co2Repository.sharedClient,
) {
    private val url get() = "https://api.github.com/repos/$repo/contents/$path"

    suspend fun load(token: String?): ControlResult = withContext(Dispatchers.IO) {
        try {
            val request = base(token).url("$url?ref=$branch").get().build()
            client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return@use errorFor(resp.code)
                val body = resp.body.string()
                val obj = Co2Parser.json.parseToJsonElement(body).jsonObject
                val sha = obj.string("sha") ?: return@use ControlResult.Failed
                val content = obj.string("content") ?: return@use ControlResult.Failed
                val text = String(Base64.getMimeDecoder().decode(content), Charsets.UTF_8)
                ControlResult.Loaded(DeviceControlFormat.parse(text), sha)
            }
        } catch (_: IOException) {
            ControlResult.Failed
        } catch (_: IllegalArgumentException) {
            ControlResult.Failed
        }
    }

    suspend fun save(token: String, control: DeviceControl, sha: String): ControlResult = withContext(Dispatchers.IO) {
        try {
            val text = DeviceControlFormat.render(control)
            val payload = buildJsonObject {
                put("message", "Geraetesteuerung: modus ${control.mode.key}")
                put("content", Base64.getEncoder().encodeToString(text.toByteArray(Charsets.UTF_8)))
                put("sha", sha)
                put("branch", branch)
            }
            val request = base(token).url(url)
                .put(payload.toString().toRequestBody("application/json".toMediaType()))
                .build()
            client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return@use errorFor(resp.code)
                val obj = Co2Parser.json.parseToJsonElement(resp.body.string()).jsonObject
                val newSha = (obj["content"] as? JsonObject)?.string("sha") ?: return@use ControlResult.Failed
                ControlResult.Loaded(DeviceControlFormat.parse(text), newSha)
            }
        } catch (_: IOException) {
            ControlResult.Failed
        } catch (_: IllegalArgumentException) {
            ControlResult.Failed
        }
    }

    private fun base(token: String?): Request.Builder = Request.Builder()
        .header("Accept", "application/vnd.github+json")
        .header("X-GitHub-Api-Version", "2022-11-28")
        .apply { if (!token.isNullOrBlank()) header("Authorization", "Bearer $token") }

    private fun errorFor(code: Int): ControlResult = when (code) {
        401 -> ControlResult.BadToken
        403, 404 -> ControlResult.NoRights
        409, 422 -> ControlResult.Conflict
        else -> ControlResult.Failed
    }

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
}
