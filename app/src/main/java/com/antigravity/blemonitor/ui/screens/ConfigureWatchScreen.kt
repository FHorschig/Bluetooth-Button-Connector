package com.antigravity.blemonitor.ui.screens

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.antigravity.blemonitor.ble.EventNotifier
import com.antigravity.blemonitor.data.DeviceProfile
import com.antigravity.blemonitor.data.TogglAccountConfig
import com.antigravity.blemonitor.data.TogglStartRequest
import com.antigravity.blemonitor.data.WatchedDevice
import com.antigravity.blemonitor.data.availableTriggerEvents
import com.antigravity.blemonitor.flic.Flic2ButtonStatus
import com.antigravity.blemonitor.ui.components.ButtonActionsCallbacks
import com.antigravity.blemonitor.ui.components.ButtonActionsSection
import com.antigravity.blemonitor.util.PayloadParser

data class ConfigureWatchEnvironment(
    val flic2Status: Flic2ButtonStatus?,
    val togglConfig: TogglAccountConfig,
    val hasNotificationPermission: Boolean
)

data class ConfigureWatchCallbacks(
    val onRequestNotificationPermission: () -> Unit,
    val onPairFlic2: () -> Unit,
    val onOpenTogglSettings: () -> Unit,
    val onTestTogglStart: (TogglStartRequest) -> Unit,
    val onTestTogglStop: () -> Unit,
    val onBack: () -> Unit,
    val onSave: (WatchedDevice) -> Unit,
    val onDelete: (String) -> Unit
)

@Composable
fun ConfigureWatchScreen(
    init: ConfigureWatchInit,
    env: ConfigureWatchEnvironment,
    callbacks: ConfigureWatchCallbacks
) {
    val isFlic2Paired = init.existing?.isFlic2Paired == true
    var form by remember(init) { mutableStateOf(ConfigureWatchFormLogic.createInitial(init)) }
    var validationError by remember { mutableStateOf<String?>(null) }

    Scaffold(
        topBar = {
            ConfigureWatchTopBar(isFlic2Paired, init.existing != null, callbacks.onBack)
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
            ConfigureWatchFormSections(init, env, form, callbacks) { form = it }
            ConfigureWatchFooterButtons(
                init = init,
                isFlic2Paired = isFlic2Paired,
                validationError = validationError,
                onSaveClick = {
                    when (val res = ConfigureWatchFormLogic.validateAndBuild(init, form)) {
                        is WatchFormValidation.Invalid -> validationError = res.message
                        is WatchFormValidation.Valid -> {
                            validationError = null
                            callbacks.onSave(res.device)
                        }
                    }
                },
                onDelete = callbacks.onDelete
            )
        }
    }
}

@Composable
private fun ConfigureWatchFormSections(
    init: ConfigureWatchInit,
    env: ConfigureWatchEnvironment,
    form: ConfigureWatchForm,
    callbacks: ConfigureWatchCallbacks,
    onFormChange: (ConfigureWatchForm) -> Unit
) {
    val context = LocalContext.current
    val isFlic2Paired = init.existing?.isFlic2Paired == true
    val autoProfile =
        remember(init.initialName, init.initialPayload) {
            PayloadParser.detectDeviceProfile(init.initialName, init.initialPayload)
        }
    SelectedDeviceSection(init, isFlic2Paired, form.label) { onFormChange(form.copy(label = it)) }
    if (isFlic2Paired) {
        Flic2StatusSection(env.flic2Status, form.enabled)
    } else {
        DeviceProfileSection(
            autoDetectedProfile = autoProfile,
            selectedProfile = form.selectedProfile,
            onSelectProfile = { onFormChange(form.copy(selectedProfile = it)) },
            onPairFlic2 = callbacks.onPairFlic2
        )
        HardwareFilterSection(init.initialAddress, form, onFormChange)
    }
    NotificationSection(
        previewName = form.label.trim().ifBlank { init.initialName ?: init.initialAddress },
        isFlic2Paired = isFlic2Paired,
        form = form,
        hasNotificationPermission = env.hasNotificationPermission,
        onAction = { action ->
            onFormChange(handleNotificationAction(context, form, env, callbacks, action))
        }
    )
    ConfigureWatchActionsBlock(isFlic2Paired, form, env.togglConfig, callbacks, onFormChange)
    PowerRecordingSection(isFlic2Paired, form, onFormChange)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ConfigureWatchTopBar(
    isFlic2Paired: Boolean,
    isEditing: Boolean,
    onBack: () -> Unit
) {
    val title =
        when {
            isFlic2Paired -> "Configure Flic 2 Button"
            isEditing -> "Edit Watch Rule"
            else -> "Watch Device"
        }
    TopAppBar(
        title = { Text(title) },
        navigationIcon = { TextButton(onClick = onBack) { Text("Back") } },
        colors =
            TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.surface
            )
    )
}

@Composable
private fun ConfigureWatchActionsBlock(
    isFlic2Paired: Boolean,
    form: ConfigureWatchForm,
    togglConfig: TogglAccountConfig,
    callbacks: ConfigureWatchCallbacks,
    onFormChange: (ConfigureWatchForm) -> Unit
) {
    val context = LocalContext.current
    val effectiveProfile = if (isFlic2Paired) DeviceProfile.FLIC_BUTTON else form.selectedProfile
    val triggerEvents =
        remember(effectiveProfile, isFlic2Paired) {
            availableTriggerEvents(effectiveProfile, isFlic2Paired)
        }
    ButtonActionsSection(
        availableEvents = triggerEvents,
        eventActions = form.eventActions,
        togglConfig = togglConfig,
        callbacks =
            ButtonActionsCallbacks(
                onEventActionChanged = { key, cfg ->
                    onFormChange(ConfigureWatchFormLogic.updateEventAction(form, key, cfg))
                },
                onOpenTogglSettings = callbacks.onOpenTogglSettings,
                onTestStart = { req ->
                    callbacks.onTestTogglStart(req)
                    Toast.makeText(context, "Toggl start queued", Toast.LENGTH_SHORT).show()
                },
                onTestStop = {
                    callbacks.onTestTogglStop()
                    Toast.makeText(context, "Toggl stop queued", Toast.LENGTH_SHORT).show()
                }
            )
    )
}

private fun handleNotificationAction(
    context: Context,
    form: ConfigureWatchForm,
    env: ConfigureWatchEnvironment,
    callbacks: ConfigureWatchCallbacks,
    action: NotificationSectionAction
): ConfigureWatchForm {
    when (action) {
        is NotificationSectionAction.ToggleNotify ->
            return toggleNotify(form, env, callbacks, action.checked)
        is NotificationSectionAction.ToggleIgnoreBeacons ->
            return form.copy(notifyIgnoreBeacons = action.checked)
        NotificationSectionAction.RequestPermission -> callbacks.onRequestNotificationPermission()
        is NotificationSectionAction.SendTest ->
            EventNotifier.showTestNotification(context, action.previewName)
    }
    return form
}

private fun toggleNotify(
    form: ConfigureWatchForm,
    env: ConfigureWatchEnvironment,
    callbacks: ConfigureWatchCallbacks,
    checked: Boolean
): ConfigureWatchForm {
    if (checked && !env.hasNotificationPermission) callbacks.onRequestNotificationPermission()
    return form.copy(notifyOnEvent = checked)
}
