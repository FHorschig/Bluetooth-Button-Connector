package com.antigravity.blemonitor.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.antigravity.blemonitor.ui.BleMonitorUiState
import com.antigravity.blemonitor.ui.components.DetailSectionCard
import java.text.SimpleDateFormat
import java.util.Locale

data class TogglSettingsCallbacks(
    val onBack: () -> Unit,
    val onConnectAccount: (String) -> Unit,
    val onSelectWorkspace: (Long) -> Unit,
    val onDisconnectAccount: () -> Unit,
    val onSyncNow: () -> Unit,
    val onClearQueue: () -> Unit
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TogglSettingsScreen(
    state: BleMonitorUiState,
    callbacks: TogglSettingsCallbacks
) {
    val timeFormatter = remember { SimpleDateFormat("MMM d, HH:mm:ss", Locale.getDefault()) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Toggl Track Settings") },
                navigationIcon = { TextButton(onClick = callbacks.onBack) { Text("Back") } },
                colors =
                    TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
            )
        }
    ) { innerPadding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            TogglApiTokenCard(state, callbacks.onConnectAccount, callbacks.onDisconnectAccount)
            if (state.togglConfig.workspaces.isNotEmpty()) {
                TogglWorkspaceCard(state, callbacks.onSelectWorkspace)
            }
            TogglOfflineQueueCard(state, timeFormatter, callbacks.onSyncNow, callbacks.onClearQueue)
        }
    }
}

@Composable
private fun TogglApiTokenCard(
    state: BleMonitorUiState,
    onConnectAccount: (String) -> Unit,
    onDisconnectAccount: () -> Unit
) {
    var apiToken by remember(state.togglConfig.apiToken) {
        mutableStateOf(state.togglConfig.apiToken)
    }
    var showToken by remember { mutableStateOf(false) }

    DetailSectionCard(title = "Toggl Track API Token") {
        Text(
            text =
                "Find your API Token at track.toggl.com → Profile settings (bottom of page). " +
                    "Stored locally on this device.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        OutlinedTextField(
            value = apiToken,
            onValueChange = { apiToken = it },
            label = { Text("API Token") },
            singleLine = true,
            visualTransformation =
                if (showToken) {
                    VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
            trailingIcon = {
                TextButton(onClick = { showToken = !showToken }) {
                    Text(if (showToken) "Hide" else "Show")
                }
            },
            modifier = Modifier.fillMaxWidth()
        )
        Button(
            onClick = { onConnectAccount(apiToken) },
            enabled = !state.isFetchingTogglAccount && apiToken.isNotBlank(),
            modifier = Modifier.fillMaxWidth()
        ) {
            if (state.isFetchingTogglAccount) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Connecting...")
            } else {
                Text("Verify & Load Workspaces / Projects")
            }
        }
        TogglAccountStatusMessages(state, onDisconnectAccount)
    }
}

@Composable
private fun TogglAccountStatusMessages(
    state: BleMonitorUiState,
    onDisconnectAccount: () -> Unit
) {
    if (!state.togglSetupMessage.isNullOrBlank()) {
        Text(
            text = state.togglSetupMessage,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.secondary
        )
    }
    if (!state.togglSetupError.isNullOrBlank()) {
        Text(
            text = state.togglSetupError,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error
        )
    }
    if (state.togglConfig.isConfigured) {
        val name = state.togglConfig.accountName ?: "User"
        val email = state.togglConfig.accountEmail.orEmpty()
        Text(
            text = "Connected: $name ($email) • ${state.togglConfig.projects.size} cached projects",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        OutlinedButton(
            onClick = onDisconnectAccount,
            colors =
                ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.error
                ),
            modifier = Modifier.fillMaxWidth()
        ) { Text("Disconnect Account") }
    }
}

@Composable
private fun TogglWorkspaceCard(
    state: BleMonitorUiState,
    onSelectWorkspace: (Long) -> Unit
) {
    DetailSectionCard(title = "Workspace") {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(state.togglConfig.workspaces, key = { it.id }) { ws ->
                FilterChip(
                    selected = state.togglConfig.defaultWorkspaceId == ws.id,
                    onClick = { onSelectWorkspace(ws.id) },
                    label = { Text(ws.name) }
                )
            }
        }
    }
}
