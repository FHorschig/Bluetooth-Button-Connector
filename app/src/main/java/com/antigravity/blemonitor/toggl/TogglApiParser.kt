package com.antigravity.blemonitor.toggl

import com.antigravity.blemonitor.data.TogglProject
import com.antigravity.blemonitor.data.TogglStartRequest
import com.antigravity.blemonitor.data.TogglWorkspace
import com.antigravity.blemonitor.util.AppLogger
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.time.Instant
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit

internal data class ParsedTogglMe(
    val email: String?,
    val fullname: String?,
    val defaultWorkspaceId: Long?
)

/**
 * Pure JSON payload builders, response parsers, and ISO-8601 UTC converters for Toggl API v9.
 */
object TogglApiParser {
    private const val TAG = "TogglApiParser"
    private const val CREATED_WITH = "BLE Monitor Android"

    fun formatIsoUtc(epochMs: Long): String =
        Instant.ofEpochMilli(epochMs).truncatedTo(ChronoUnit.SECONDS).toString()

    fun parseIsoUtc(iso: String): Long? =
        try {
            Instant.parse(iso).toEpochMilli()
        } catch (_: DateTimeParseException) {
            null
        }

    internal fun parseMe(body: String): TogglApiResult<ParsedTogglMe> =
        try {
            val json = JSONObject(body)
            val hasWid = json.has("default_workspace_id") && !json.isNull("default_workspace_id")
            val defaultWid =
                if (hasWid) {
                    json.optLong("default_workspace_id", -1L).takeIf { it > 0L }
                } else {
                    null
                }
            TogglApiResult.Success(
                ParsedTogglMe(
                    email = json.optString("email", "").ifBlank { null },
                    fullname = json.optString("fullname", "").ifBlank { null },
                    defaultWorkspaceId = defaultWid
                )
            )
        } catch (error: JSONException) {
            AppLogger.w(TAG, "Unexpected /me response from Toggl", error)
            TogglApiResult.PermanentError("Unexpected /me response from Toggl.")
        }

    internal fun parseWorkspaces(body: String): List<TogglWorkspace> =
        try {
            val arr = JSONArray(body)
            (0 until arr.length()).mapNotNull { i ->
                val obj = arr.optJSONObject(i) ?: return@mapNotNull null
                val id = obj.optLong("id", -1L).takeIf { it > 0L } ?: return@mapNotNull null
                val name = obj.optString("name", "").ifBlank { "Workspace $id" }
                TogglWorkspace(id = id, name = name)
            }
        } catch (error: JSONException) {
            AppLogger.w(TAG, "Failed to parse Toggl workspaces", error)
            emptyList()
        }

    internal fun parseProjects(
        body: String,
        workspaceId: Long
    ): TogglApiResult<List<TogglProject>> {
        val trimmed = body.trim()
        if (trimmed.isEmpty() || trimmed == "null") return TogglApiResult.Success(emptyList())
        return try {
            val arr = JSONArray(trimmed)
            val list =
                (0 until arr.length()).mapNotNull {
                    parseProjectObj(
                        arr.optJSONObject(it),
                        workspaceId
                    )
                }
            TogglApiResult.Success(list.sortedBy { it.name.lowercase() })
        } catch (error: JSONException) {
            AppLogger.w(TAG, "Failed to parse Toggl projects", error)
            TogglApiResult.PermanentError("Failed to parse projects: ${error.message}")
        }
    }

    internal fun parseCurrentEntry(
        body: String,
        clock: () -> Long
    ): TogglApiResult<RemoteRunningEntry?> {
        val trimmed = body.trim()
        if (trimmed.isEmpty() || trimmed == "null") return TogglApiResult.Success(null)
        return try {
            TogglApiResult.Success(parseRunningEntryObj(JSONObject(trimmed), clock))
        } catch (error: JSONException) {
            AppLogger.w(TAG, "Failed to parse current time entry", error)
            TogglApiResult.PermanentError("Failed to parse current time entry: ${error.message}")
        }
    }

    internal fun parseCreatedEntryId(body: String): Long =
        try {
            JSONObject(body).optLong("id", 0L)
        } catch (error: JSONException) {
            AppLogger.w(TAG, "Failed to parse created entry ID", error)
            0L
        }

    internal fun buildCreateEntryBody(request: TogglStartRequest): String =
        JSONObject().apply {
            put("workspace_id", request.workspaceId)
            put("created_with", CREATED_WITH)
            put("description", request.description)
            put("start", formatIsoUtc(request.startEpochMs))
            put("billable", request.billable)
            applyStopOrRunningDuration(this, request.startEpochMs, request.stopEpochMs)
            val pid = request.projectId
            if (pid != null && pid > 0L) put("project_id", pid)
            if (request.tags.isNotEmpty()) put("tags", JSONArray(request.tags))
        }.toString()

    internal fun buildStopEntryBody(request: TogglStopRequest): String {
        val safeStop = maxOf(request.startEpochMs, request.stopEpochMs)
        val durationSec = ((safeStop - request.startEpochMs) / 1_000L).coerceAtLeast(0L)
        return JSONObject().apply {
            put("workspace_id", request.workspaceId)
            put("stop", formatIsoUtc(safeStop))
            put("duration", durationSec)
        }.toString()
    }

    private fun parseProjectObj(
        obj: JSONObject?,
        workspaceId: Long
    ): TogglProject? {
        if (obj == null) return null
        val id = obj.optLong("id", -1L)
        val name = obj.optString("name", "")
        if (id <= 0L || name.isBlank()) return null
        return TogglProject(id = id, workspaceId = workspaceId, name = name)
    }

    private fun parseRunningEntryObj(
        obj: JSONObject,
        clock: () -> Long
    ): RemoteRunningEntry? {
        val id = obj.optLong("id", -1L)
        val wid = obj.optLong("workspace_id", -1L)
        if (id <= 0L || wid <= 0L) return null
        val startMs = parseIsoUtc(obj.optString("start", "")) ?: clock()
        val desc =
            if (obj.isNull("description")) {
                null
            } else {
                obj.optString("description", "").ifBlank { null }
            }
        return RemoteRunningEntry(id, wid, startMs, desc)
    }

    private fun applyStopOrRunningDuration(
        obj: JSONObject,
        startMs: Long,
        stopMs: Long?
    ) {
        if (stopMs == null) {
            obj.put("duration", -1)
            return
        }
        val safeStop = maxOf(startMs, stopMs)
        val durationSec = ((safeStop - startMs) / 1_000L).coerceAtLeast(0L)
        obj.put("stop", formatIsoUtc(safeStop))
        obj.put("duration", durationSec)
    }
}
