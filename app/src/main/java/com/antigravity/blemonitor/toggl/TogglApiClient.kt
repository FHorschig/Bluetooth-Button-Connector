package com.antigravity.blemonitor.toggl

import com.antigravity.blemonitor.data.TogglAccountConfig
import com.antigravity.blemonitor.data.TogglProject
import com.antigravity.blemonitor.data.TogglStartRequest

data class RemoteRunningEntry(
    val id: Long,
    val workspaceId: Long,
    val startEpochMs: Long,
    val description: String?
)

data class TogglStopRequest(
    val workspaceId: Long,
    val timeEntryId: Long,
    val startEpochMs: Long,
    val stopEpochMs: Long
)

sealed class TogglApiResult<out T> {
    data class Success<T>(val data: T) : TogglApiResult<T>()

    data class RetryableError(val message: String, val httpCode: Int = -1) :
        TogglApiResult<Nothing>()

    data class PermanentError(val message: String, val httpCode: Int = -1) :
        TogglApiResult<Nothing>()
}

/**
 * Lightweight HTTPS client for Toggl Track API v9 backed by an injectable [TogglHttpTransport].
 */
class TogglApiService(
    private val transport: TogglHttpTransport = UrlConnectionTogglTransport,
    private val clock: () -> Long = System::currentTimeMillis
) {
    fun fetchAccountAndProjects(apiToken: String): TogglApiResult<TogglAccountConfig> {
        val token = apiToken.trim()
        if (token.isEmpty()) return TogglApiResult.PermanentError("API token cannot be empty.")

        return when (val resp = send(token, "GET", "/me")) {
            is TogglApiResult.Success -> parseAndAssembleAccount(token, resp.data)
            is TogglApiResult.RetryableError -> resp
            is TogglApiResult.PermanentError -> resp
        }
    }

    fun fetchProjectsForWorkspace(
        apiToken: String,
        workspaceId: Long
    ): TogglApiResult<List<TogglProject>> {
        val path = "/workspaces/$workspaceId/projects?active=true"
        return when (val resp = send(apiToken.trim(), "GET", path)) {
            is TogglApiResult.Success -> TogglApiParser.parseProjects(resp.data, workspaceId)
            is TogglApiResult.RetryableError -> resp
            is TogglApiResult.PermanentError -> resp
        }
    }

    fun getCurrentTimeEntry(apiToken: String): TogglApiResult<RemoteRunningEntry?> {
        return when (val resp = send(apiToken.trim(), "GET", "/me/time_entries/current")) {
            is TogglApiResult.Success -> TogglApiParser.parseCurrentEntry(resp.data, clock)
            is TogglApiResult.RetryableError -> resp
            is TogglApiResult.PermanentError -> resp
        }
    }

    fun createTimeEntry(
        apiToken: String,
        request: TogglStartRequest
    ): TogglApiResult<Long> {
        val body = TogglApiParser.buildCreateEntryBody(request)
        val path = "/workspaces/${request.workspaceId}/time_entries"
        return when (val resp = send(apiToken.trim(), "POST", path, body)) {
            is TogglApiResult.Success ->
                TogglApiResult.Success(TogglApiParser.parseCreatedEntryId(resp.data))
            is TogglApiResult.RetryableError -> resp
            is TogglApiResult.PermanentError -> resp
        }
    }

    fun stopTimeEntryAt(
        apiToken: String,
        request: TogglStopRequest
    ): TogglApiResult<Unit> {
        val token = apiToken.trim()
        val path = "/workspaces/${request.workspaceId}/time_entries/${request.timeEntryId}"
        val putResp = send(token, "PUT", path, TogglApiParser.buildStopEntryBody(request))
        return when (putResp) {
            is TogglApiResult.Success -> TogglApiResult.Success(Unit)
            is TogglApiResult.RetryableError -> putResp
            is TogglApiResult.PermanentError -> fallbackPatchStop(token, path, putResp)
        }
    }

    private fun parseAndAssembleAccount(
        token: String,
        meBody: String
    ): TogglApiResult<TogglAccountConfig> =
        when (val parsed = TogglApiParser.parseMe(meBody)) {
            is TogglApiResult.Success -> assembleAccountConfig(token, parsed.data)
            is TogglApiResult.RetryableError -> parsed
            is TogglApiResult.PermanentError -> parsed
        }

    private fun assembleAccountConfig(
        token: String,
        me: ParsedTogglMe
    ): TogglApiResult<TogglAccountConfig> {
        val workspaces =
            (send(token, "GET", "/me/workspaces") as? TogglApiResult.Success)
                ?.let { TogglApiParser.parseWorkspaces(it.data) }
                .orEmpty()
        val chosenWid = me.defaultWorkspaceId ?: workspaces.firstOrNull()?.id
        val projects =
            chosenWid?.let { wid ->
                (fetchProjectsForWorkspace(token, wid) as? TogglApiResult.Success)?.data
            }.orEmpty()
        return TogglApiResult.Success(
            TogglAccountConfig(token, me.email, me.fullname, chosenWid, workspaces, projects)
        )
    }

    private fun fallbackPatchStop(
        token: String,
        entryPath: String,
        originalError: TogglApiResult.PermanentError
    ): TogglApiResult<Unit> {
        return when (val patchResp = send(token, "PATCH", "$entryPath/stop")) {
            is TogglApiResult.Success -> TogglApiResult.Success(Unit)
            is TogglApiResult.RetryableError -> patchResp
            is TogglApiResult.PermanentError -> originalError
        }
    }

    private fun send(
        token: String,
        method: String,
        path: String,
        jsonBody: String? = null
    ): TogglApiResult<String> = transport.execute(TogglHttpRequest(token, method, path, jsonBody))
}

/**
 * Default singleton facade preserving existing call sites.
 */
object TogglApiClient {
    private val defaultService = TogglApiService()

    fun formatIsoUtc(epochMs: Long): String = TogglApiParser.formatIsoUtc(epochMs)

    fun parseIsoUtc(iso: String): Long? = TogglApiParser.parseIsoUtc(iso)

    fun fetchAccountAndProjects(apiToken: String): TogglApiResult<TogglAccountConfig> =
        defaultService.fetchAccountAndProjects(apiToken)

    fun fetchProjectsForWorkspace(
        apiToken: String,
        workspaceId: Long
    ): TogglApiResult<List<TogglProject>> =
        defaultService.fetchProjectsForWorkspace(apiToken, workspaceId)
}
