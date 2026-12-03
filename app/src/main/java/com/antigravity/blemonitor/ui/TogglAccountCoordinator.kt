package com.antigravity.blemonitor.ui

import android.content.Context
import com.antigravity.blemonitor.data.TogglAccountConfig
import com.antigravity.blemonitor.data.TogglProject
import com.antigravity.blemonitor.data.TogglStartRequest
import com.antigravity.blemonitor.toggl.TogglApiClient
import com.antigravity.blemonitor.toggl.TogglApiResult
import com.antigravity.blemonitor.toggl.TogglQueueStore
import com.antigravity.blemonitor.toggl.TogglSyncWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Coordinates Toggl Track account connection, workspace switching, and test/sync triggers
 * on behalf of [BleMonitorViewModel].
 */
class TogglAccountCoordinator(
    private val appContext: Context,
    private val togglStore: TogglQueueStore,
    private val scope: CoroutineScope,
    private val uiState: MutableStateFlow<BleMonitorUiState>
) {
    fun connectAccount(apiToken: String) {
        val trimmed = apiToken.trim()
        if (trimmed.isEmpty()) {
            uiState.update {
                it.copy(
                    togglSetupError = "Enter your Toggl Track API token.",
                    togglSetupMessage = null
                )
            }
            return
        }
        scope.launch(Dispatchers.IO) {
            uiState.update {
                it.copy(
                    isFetchingTogglAccount = true,
                    togglSetupError = null,
                    togglSetupMessage = null
                )
            }
            applyConnectResult(TogglApiClient.fetchAccountAndProjects(trimmed))
        }
    }

    fun selectWorkspace(workspaceId: Long) {
        val current = togglStore.getConfig()
        if (current.apiToken.isBlank()) return
        togglStore.saveConfig(current.copy(defaultWorkspaceId = workspaceId))
        scope.launch(Dispatchers.IO) {
            uiState.update { it.copy(isFetchingTogglAccount = true, togglSetupError = null) }
            val result = TogglApiClient.fetchProjectsForWorkspace(current.apiToken, workspaceId)
            applyWorkspaceResult(workspaceId, result)
        }
    }

    fun disconnectAccount() {
        togglStore.clearAccount()
        uiState.update {
            it.copy(togglSetupMessage = "Disconnected Toggl account.", togglSetupError = null)
        }
    }

    fun triggerSyncNow() {
        if (togglStore.getConfig().isConfigured) {
            TogglSyncWorker.scheduleSync(appContext)
        }
    }

    fun clearQueue() {
        togglStore.clearQueue()
    }

    fun testStart(request: TogglStartRequest) {
        val wid = togglStore.getConfig().defaultWorkspaceId ?: return
        val cleaned = request.copy(workspaceId = wid, description = request.description.trim())
        togglStore.enqueueStart(cleaned)
        TogglSyncWorker.scheduleSync(appContext)
    }

    fun testStop() {
        val wid = togglStore.getConfig().defaultWorkspaceId ?: return
        togglStore.enqueueStop(workspaceId = wid, stopEpochMs = System.currentTimeMillis())
        TogglSyncWorker.scheduleSync(appContext)
    }

    private fun applyConnectResult(res: TogglApiResult<TogglAccountConfig>) {
        when (res) {
            is TogglApiResult.Success -> onConnectSuccess(res.data)
            is TogglApiResult.RetryableError ->
                uiState.update {
                    it.copy(
                        isFetchingTogglAccount = false,
                        togglSetupError = "Network error: ${res.message}"
                    )
                }
            is TogglApiResult.PermanentError ->
                uiState.update {
                    it.copy(isFetchingTogglAccount = false, togglSetupError = res.message)
                }
        }
    }

    private fun onConnectSuccess(config: TogglAccountConfig) {
        togglStore.saveConfig(config)
        if (togglStore.getQueue().isNotEmpty()) TogglSyncWorker.scheduleSync(appContext)
        val who = config.accountName ?: config.accountEmail ?: "Toggl account"
        val msg = "Connected as $who (${config.projects.size} projects loaded)"
        uiState.update {
            it.copy(isFetchingTogglAccount = false, togglSetupMessage = msg, togglSetupError = null)
        }
    }

    private fun applyWorkspaceResult(
        workspaceId: Long,
        res: TogglApiResult<List<TogglProject>>
    ) {
        when (res) {
            is TogglApiResult.Success -> applyWorkspaceSuccess(workspaceId, res.data)
            is TogglApiResult.RetryableError ->
                setSetupError("Saved workspace; offline for projects: ${res.message}")
            is TogglApiResult.PermanentError -> setSetupError(res.message)
        }
    }

    private fun applyWorkspaceSuccess(
        workspaceId: Long,
        projects: List<TogglProject>
    ) {
        val updated =
            togglStore.getConfig().copy(defaultWorkspaceId = workspaceId, projects = projects)
        togglStore.saveConfig(updated)
        uiState.update {
            it.copy(
                isFetchingTogglAccount = false,
                togglSetupMessage = "Workspace updated (${projects.size} projects loaded)"
            )
        }
    }

    private fun setSetupError(message: String) {
        uiState.update { it.copy(isFetchingTogglAccount = false, togglSetupError = message) }
    }
}
