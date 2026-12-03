package com.antigravity.blemonitor.toggl

import com.antigravity.blemonitor.data.TogglAccountConfig
import com.antigravity.blemonitor.data.TogglProject
import com.antigravity.blemonitor.data.TogglWorkspace
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Base64

data class RemoteRunningEntry(
    val id: Long,
    val workspaceId: Long,
    val startEpochMs: Long,
    val description: String?
)

sealed class TogglApiResult<out T> {
    data class Success<T>(val data: T) : TogglApiResult<T>()
    data class RetryableError(val message: String, val httpCode: Int = -1) : TogglApiResult<Nothing>()
    data class PermanentError(val message: String, val httpCode: Int = -1) : TogglApiResult<Nothing>()
}

/**
 * Lightweight HTTPS client for Toggl Track REST API v9 (https://api.track.toggl.com/api/v9).
 */
object TogglApiClient {

    private const val BASE_URL = "https://api.track.toggl.com/api/v9"
    private const val CREATED_WITH = "BLE Monitor Android"
    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 15_000

    fun formatIsoUtc(epochMs: Long): String {
        return Instant.ofEpochMilli(epochMs).truncatedTo(ChronoUnit.SECONDS).toString()
    }

    fun parseIsoUtc(iso: String): Long? {
        return runCatching { Instant.parse(iso).toEpochMilli() }.getOrNull()
    }

    fun fetchAccountAndProjects(apiToken: String): TogglApiResult<TogglAccountConfig> {
        val trimmedToken = apiToken.trim()
        if (trimmedToken.isEmpty()) {
            return TogglApiResult.PermanentError("API token cannot be empty.")
        }

        val meResp = request(trimmedToken, "GET", "/me")
        val meBody = when (meResp) {
            is TogglApiResult.Success -> meResp.data
            is TogglApiResult.RetryableError -> return meResp
            is TogglApiResult.PermanentError -> return meResp
        }

        val meJson = runCatching { JSONObject(meBody) }.getOrElse {
            return TogglApiResult.PermanentError("Unexpected /me response from Toggl.")
        }

        val email = meJson.optString("email", "").ifBlank { null }
        val fullname = meJson.optString("fullname", "").ifBlank { null }
        val defaultWid = if (meJson.has("default_workspace_id") && !meJson.isNull("default_workspace_id")) {
            meJson.optLong("default_workspace_id", -1L).takeIf { it > 0L }
        } else {
            null
        }

        val workspaces = mutableListOf<TogglWorkspace>()
        when (val wsResp = request(trimmedToken, "GET", "/me/workspaces")) {
            is TogglApiResult.Success -> {
                runCatching {
                    val arr = JSONArray(wsResp.data)
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val id = o.optLong("id", -1L)
                        val name = o.optString("name", "")
                        if (id > 0L) {
                            workspaces.add(TogglWorkspace(id = id, name = name.ifBlank { "Workspace $id" }))
                        }
                    }
                }
            }
            else -> Unit
        }

        val chosenWorkspaceId = defaultWid ?: workspaces.firstOrNull()?.id
        val projects = mutableListOf<TogglProject>()
        if (chosenWorkspaceId != null) {
            val projResult = fetchProjectsForWorkspace(trimmedToken, chosenWorkspaceId)
            if (projResult is TogglApiResult.Success) {
                projects.addAll(projResult.data)
            }
        }

        return TogglApiResult.Success(
            TogglAccountConfig(
                apiToken = trimmedToken,
                accountEmail = email,
                accountName = fullname,
                defaultWorkspaceId = chosenWorkspaceId,
                workspaces = workspaces,
                projects = projects
            )
        )
    }

    fun fetchProjectsForWorkspace(apiToken: String, workspaceId: Long): TogglApiResult<List<TogglProject>> {
        val resp = request(apiToken.trim(), "GET", "/workspaces/$workspaceId/projects?active=true")
        val body = when (resp) {
            is TogglApiResult.Success -> resp.data
            is TogglApiResult.RetryableError -> return resp
            is TogglApiResult.PermanentError -> return resp
        }
        return try {
            val list = mutableListOf<TogglProject>()
            val trimmed = body.trim()
            if (trimmed.isNotEmpty() && trimmed != "null") {
                val arr = JSONArray(trimmed)
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optLong("id", -1L)
                    val name = o.optString("name", "")
                    if (id > 0L && name.isNotBlank()) {
                        list.add(TogglProject(id = id, workspaceId = workspaceId, name = name))
                    }
                }
            }
            TogglApiResult.Success(list.sortedBy { it.name.lowercase() })
        } catch (e: Exception) {
            TogglApiResult.PermanentError("Failed to parse projects: ${e.message}")
        }
    }

    fun getCurrentTimeEntry(apiToken: String): TogglApiResult<RemoteRunningEntry?> {
        val resp = request(apiToken.trim(), "GET", "/me/time_entries/current")
        val body = when (resp) {
            is TogglApiResult.Success -> resp.data
            is TogglApiResult.RetryableError -> return resp
            is TogglApiResult.PermanentError -> return resp
        }
        val trimmed = body.trim()
        if (trimmed.isEmpty() || trimmed == "null") {
            return TogglApiResult.Success(null)
        }
        return try {
            val o = JSONObject(trimmed)
            val id = o.optLong("id", -1L)
            val wid = o.optLong("workspace_id", -1L)
            val startStr = o.optString("start", "")
            val startMs = parseIsoUtc(startStr) ?: System.currentTimeMillis()
            val desc = if (o.isNull("description")) null else o.optString("description", "").ifBlank { null }
            if (id <= 0L || wid <= 0L) {
                TogglApiResult.Success(null)
            } else {
                TogglApiResult.Success(
                    RemoteRunningEntry(
                        id = id,
                        workspaceId = wid,
                        startEpochMs = startMs,
                        description = desc
                    )
                )
            }
        } catch (e: Exception) {
            TogglApiResult.PermanentError("Failed to parse current time entry: ${e.message}")
        }
    }

    /**
     * Creates either a live running time entry ([stopEpochMs] == null, duration = -1)
     * or a completed historical time entry ([stopEpochMs] != null, exact positive duration).
     */
    fun createTimeEntry(
        apiToken: String,
        workspaceId: Long,
        description: String,
        projectId: Long?,
        tags: List<String>,
        billable: Boolean,
        startEpochMs: Long,
        stopEpochMs: Long?
    ): TogglApiResult<Long> {
        val payload = JSONObject().apply {
            put("workspace_id", workspaceId)
            put("created_with", CREATED_WITH)
            put("description", description)
            put("start", formatIsoUtc(startEpochMs))
            put("billable", billable)
            if (stopEpochMs == null) {
                put("duration", -1)
            } else {
                val safeStop = maxOf(startEpochMs, stopEpochMs)
                val durationSec = ((safeStop - startEpochMs) / 1_000L).coerceAtLeast(0L)
                put("stop", formatIsoUtc(safeStop))
                put("duration", durationSec)
            }
            if (projectId != null && projectId > 0L) {
                put("project_id", projectId)
            }
            if (tags.isNotEmpty()) {
                put("tags", JSONArray(tags))
            }
        }

        val resp = request(
            apiToken = apiToken.trim(),
            method = "POST",
            path = "/workspaces/$workspaceId/time_entries",
            jsonBody = payload.toString()
        )
        return when (resp) {
            is TogglApiResult.Success -> {
                val id = runCatching { JSONObject(resp.data).optLong("id", 0L) }.getOrDefault(0L)
                TogglApiResult.Success(id)
            }
            is TogglApiResult.RetryableError -> resp
            is TogglApiResult.PermanentError -> resp
        }
    }

    /**
     * Stops a running remote entry at the exact [stopEpochMs] using PUT so offline-delayed
     * stops preserve the true button-press timestamp rather than the later sync wall clock.
     */
    fun stopTimeEntryAt(
        apiToken: String,
        workspaceId: Long,
        timeEntryId: Long,
        startEpochMs: Long,
        stopEpochMs: Long
    ): TogglApiResult<Unit> {
        val safeStop = maxOf(startEpochMs, stopEpochMs)
        val durationSec = ((safeStop - startEpochMs) / 1_000L).coerceAtLeast(0L)
        val payload = JSONObject().apply {
            put("workspace_id", workspaceId)
            put("stop", formatIsoUtc(safeStop))
            put("duration", durationSec)
        }

        val putResp = request(
            apiToken = apiToken.trim(),
            method = "PUT",
            path = "/workspaces/$workspaceId/time_entries/$timeEntryId",
            jsonBody = payload.toString()
        )
        return when (putResp) {
            is TogglApiResult.Success -> TogglApiResult.Success(Unit)
            is TogglApiResult.RetryableError -> putResp
            is TogglApiResult.PermanentError -> {
                // Fallback to PATCH /stop in case workspace enforces stop endpoint semantics
                val patchResp = request(
                    apiToken = apiToken.trim(),
                    method = "PATCH",
                    path = "/workspaces/$workspaceId/time_entries/$timeEntryId/stop"
                )
                when (patchResp) {
                    is TogglApiResult.Success -> TogglApiResult.Success(Unit)
                    is TogglApiResult.RetryableError -> patchResp
                    is TogglApiResult.PermanentError -> putResp
                }
            }
        }
    }

    private fun request(
        apiToken: String,
        method: String,
        path: String,
        jsonBody: String? = null
    ): TogglApiResult<String> {
        var connection: HttpURLConnection? = null
        return try {
            val url = URL("$BASE_URL$path")
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                val creds = "$apiToken:api_token".toByteArray(StandardCharsets.UTF_8)
                val encoded = Base64.getEncoder().encodeToString(creds)
                setRequestProperty("Authorization", "Basic $encoded")
                setRequestProperty("Accept", "application/json")
                if (jsonBody != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                }
            }

            if (jsonBody != null) {
                OutputStreamWriter(connection.outputStream, StandardCharsets.UTF_8).use { writer ->
                    writer.write(jsonBody)
                }
            }

            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.use { input ->
                BufferedReader(InputStreamReader(input, StandardCharsets.UTF_8)).readText()
            } ?: ""

            when {
                code in 200..299 -> TogglApiResult.Success(body)
                code == 401 || code == 403 -> TogglApiResult.PermanentError("Invalid Toggl API token (HTTP $code).", code)
                code == 429 || code >= 500 -> TogglApiResult.RetryableError("Toggl server busy (HTTP $code).", code)
                else -> {
                    val snippet = body.take(140).ifBlank { "HTTP $code" }
                    TogglApiResult.PermanentError("Toggl API error ($code): $snippet", code)
                }
            }
        } catch (e: Exception) {
            TogglApiResult.RetryableError(e.message ?: "Network unavailable")
        } finally {
            connection?.disconnect()
        }
    }
}
