package com.antigravity.blemonitor.toggl

import com.antigravity.blemonitor.data.TogglAccountConfig
import com.antigravity.blemonitor.data.TogglOpType
import com.antigravity.blemonitor.data.TogglProject
import com.antigravity.blemonitor.data.TogglQueuedOp
import com.antigravity.blemonitor.data.TogglWorkspace
import com.antigravity.blemonitor.util.AppLogger
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Pure JSON serialization/deserialization for Toggl config and offline queue files.
 */
object TogglJsonCodec {
    private const val TAG = "TogglJsonCodec"

    fun decodeConfig(jsonText: String): TogglAccountConfig {
        return try {
            val o = JSONObject(jsonText)
            TogglAccountConfig(
                apiToken = o.optString("apiToken", ""),
                accountEmail = optNullableString(o, "accountEmail"),
                accountName = optNullableString(o, "accountName"),
                defaultWorkspaceId = optPositiveLong(o, "defaultWorkspaceId"),
                workspaces = parseWorkspaces(o.optJSONArray("workspaces")),
                projects = parseProjects(o.optJSONArray("projects"))
            )
        } catch (error: JSONException) {
            AppLogger.w(TAG, "Failed to decode Toggl config JSON", error)
            TogglAccountConfig()
        }
    }

    fun encodeConfig(c: TogglAccountConfig): String =
        JSONObject().apply {
            put("apiToken", c.apiToken)
            put("accountEmail", c.accountEmail ?: JSONObject.NULL)
            put("accountName", c.accountName ?: JSONObject.NULL)
            put("defaultWorkspaceId", c.defaultWorkspaceId ?: JSONObject.NULL)
            put("workspaces", encodeWorkspaces(c.workspaces))
            put("projects", encodeProjects(c.projects))
        }.toString()

    fun decodeQueue(jsonText: String): List<TogglQueuedOp> {
        return try {
            val arr = JSONArray(jsonText)
            val list = ArrayList<TogglQueuedOp>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                parseQueuedOp(obj)?.let(list::add)
            }
            list
        } catch (error: JSONException) {
            AppLogger.w(TAG, "Failed to decode Toggl queue JSON", error)
            emptyList()
        }
    }

    fun encodeQueue(list: List<TogglQueuedOp>): String {
        val arr = JSONArray()
        for (op in list) {
            arr.put(
                JSONObject().apply {
                    put("opId", op.opId)
                    put("type", op.type.name)
                    put("workspaceId", op.workspaceId)
                    put("description", op.description)
                    put("projectId", op.projectId ?: JSONObject.NULL)
                    put("tags", JSONArray(op.tags))
                    put("billable", op.billable)
                    put("startEpochMs", op.startEpochMs)
                    put("stopEpochMs", op.stopEpochMs ?: JSONObject.NULL)
                }
            )
        }
        return arr.toString()
    }

    private fun encodeWorkspaces(workspaces: List<TogglWorkspace>): JSONArray =
        JSONArray().apply {
            for (w in workspaces) put(JSONObject().put("id", w.id).put("name", w.name))
        }

    private fun encodeProjects(projects: List<TogglProject>): JSONArray =
        JSONArray().apply {
            for (p in projects) {
                put(
                    JSONObject().put(
                        "id",
                        p.id
                    ).put("workspaceId", p.workspaceId).put("name", p.name)
                )
            }
        }

    private fun parseQueuedOp(o: JSONObject): TogglQueuedOp? {
        val opId = o.optString("opId", "")
        if (opId.isBlank()) return null
        val type =
            TogglOpType.entries.firstOrNull { it.name == o.optString("type", "") }
                ?: return null
        return TogglQueuedOp(
            opId = opId,
            type = type,
            workspaceId = o.optLong("workspaceId", -1L),
            description = o.optString("description", ""),
            projectId = optPositiveLong(o, "projectId"),
            tags = parseTags(o.optJSONArray("tags")),
            billable = o.optBoolean("billable", false),
            startEpochMs = o.optLong("startEpochMs", 0L),
            stopEpochMs = optPositiveLong(o, "stopEpochMs")
        )
    }

    private fun parseWorkspaces(arr: JSONArray?): List<TogglWorkspace> {
        if (arr == null) return emptyList()
        val list = mutableListOf<TogglWorkspace>()
        for (i in 0 until arr.length()) {
            val w = arr.optJSONObject(i) ?: continue
            val id = w.optLong("id", -1L)
            if (id > 0L) list.add(TogglWorkspace(id, w.optString("name", "Workspace $id")))
        }
        return list
    }

    private fun parseProjects(arr: JSONArray?): List<TogglProject> {
        if (arr == null) return emptyList()
        val list = mutableListOf<TogglProject>()
        for (i in 0 until arr.length()) {
            val p = arr.optJSONObject(i) ?: continue
            val id = p.optLong("id", -1L)
            val wid = p.optLong("workspaceId", -1L)
            if (id > 0L) list.add(TogglProject(id, wid, p.optString("name", "Project $id")))
        }
        return list
    }

    private fun parseTags(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        val list = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val value = arr.optString(i, "")
            if (value.isNotBlank()) list.add(value)
        }
        return list
    }

    private fun optNullableString(
        o: JSONObject,
        key: String
    ): String? = if (o.isNull(key)) null else o.optString(key, "").ifBlank { null }

    private fun optPositiveLong(
        o: JSONObject,
        key: String
    ): Long? = if (o.isNull(key)) null else o.optLong(key, -1L).takeIf { it > 0L }
}
