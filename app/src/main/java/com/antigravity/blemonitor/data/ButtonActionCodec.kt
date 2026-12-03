package com.antigravity.blemonitor.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * Pure JSON codec for [WatchedDevice.eventActions], including legacy v1.4/v1.5 Toggl migration.
 */
internal object ButtonActionCodec {
    fun parseEventActions(
        o: JSONObject,
        isFlic2Paired: Boolean,
        profile: DeviceProfile
    ): Map<String, ButtonActionConfig> {
        val actionsObj = o.optJSONObject("eventActions")
        if (actionsObj != null) return parseActionsMap(actionsObj)
        if (o.optBoolean("togglEnabled", false)) {
            return migrateLegacyTogglActions(o, isFlic2Paired, profile)
        }
        return emptyMap()
    }

    fun encodeActionsMap(actions: Map<String, ButtonActionConfig>): JSONObject {
        val actionsObj = JSONObject()
        actions.forEach { (eventKey, cfg) ->
            if (cfg.actionType != ButtonActionType.NONE) {
                actionsObj.put(eventKey, encodeSingleAction(cfg))
            }
        }
        return actionsObj
    }

    private fun encodeSingleAction(cfg: ButtonActionConfig): JSONObject =
        JSONObject().apply {
            put("actionType", cfg.actionType.storageKey)
            put("togglDescription", cfg.togglDescription)
            put("togglProjectId", cfg.togglProjectId ?: JSONObject.NULL)
            put("togglProjectName", cfg.togglProjectName ?: JSONObject.NULL)
            put("togglTags", JSONArray(cfg.togglTags))
            put("togglBillable", cfg.togglBillable)
        }

    private fun parseActionsMap(actionsObj: JSONObject): Map<String, ButtonActionConfig> {
        val result = LinkedHashMap<String, ButtonActionConfig>()
        val keys = actionsObj.keys()
        while (keys.hasNext()) {
            val eventKey = keys.next()
            parseSingleAction(actionsObj.optJSONObject(eventKey))?.let { result[eventKey] = it }
        }
        return result
    }

    private fun parseSingleAction(cfgObj: JSONObject?): ButtonActionConfig? {
        if (cfgObj == null) return null
        val type = ButtonActionType.fromStorageKey(cfgObj.optString("actionType", "none"))
        if (type == ButtonActionType.NONE) return null
        return ButtonActionConfig(
            actionType = type,
            togglDescription = cfgObj.optString("togglDescription", ""),
            togglProjectId = optPositiveLong(cfgObj, "togglProjectId"),
            togglProjectName = optNullableString(cfgObj, "togglProjectName"),
            togglTags = parseStringArray(cfgObj.optJSONArray("togglTags")),
            togglBillable = cfgObj.optBoolean("togglBillable", false)
        )
    }

    private fun migrateLegacyTogglActions(
        o: JSONObject,
        isFlic2Paired: Boolean,
        profile: DeviceProfile
    ): Map<String, ButtonActionConfig> {
        val isFlic = isFlic2Paired || profile == DeviceProfile.FLIC_BUTTON
        val startKey = if (isFlic) "Single Click" else "Single Press"
        val stopKey = if (isFlic) "Hold" else "Long Press"
        val startCfg =
            ButtonActionConfig(
                actionType = ButtonActionType.TOGGL_START,
                togglDescription = o.optString("togglDescription", ""),
                togglProjectId = optPositiveLong(o, "togglProjectId"),
                togglProjectName = optNullableString(o, "togglProjectName"),
                togglTags = parseStringArray(o.optJSONArray("togglTags")),
                togglBillable = o.optBoolean("togglBillable", false)
            )
        return linkedMapOf(
            startKey to startCfg,
            stopKey to ButtonActionConfig(actionType = ButtonActionType.TOGGL_STOP)
        )
    }

    internal fun optNullableString(
        o: JSONObject,
        key: String
    ): String? = if (o.isNull(key)) null else o.optString(key, "").ifBlank { null }

    private fun optPositiveLong(
        o: JSONObject,
        key: String
    ): Long? = if (o.isNull(key)) null else o.optLong(key, -1L).takeIf { it > 0L }

    private fun parseStringArray(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        val list = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) {
            val value = arr.optString(i, "")
            if (value.isNotBlank()) list.add(value)
        }
        return list
    }
}
