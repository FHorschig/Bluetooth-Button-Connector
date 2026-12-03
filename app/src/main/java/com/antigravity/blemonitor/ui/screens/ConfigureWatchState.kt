package com.antigravity.blemonitor.ui.screens

import com.antigravity.blemonitor.data.BlePayloadSnapshot
import com.antigravity.blemonitor.data.ButtonActionConfig
import com.antigravity.blemonitor.data.ButtonActionType
import com.antigravity.blemonitor.data.DeviceProfile
import com.antigravity.blemonitor.data.WatchedDevice
import com.antigravity.blemonitor.ui.presentation.UiFormatters
import com.antigravity.blemonitor.util.PayloadParser
import java.util.Locale
import java.util.UUID

data class ConfigureWatchInit(
    val existing: WatchedDevice?,
    val initialAddress: String,
    val initialName: String?,
    val initialPayload: BlePayloadSnapshot?
)

data class ConfigureWatchForm(
    val label: String,
    val selectedProfile: DeviceProfile,
    val matchAddress: Boolean,
    val matchName: Boolean,
    val nameFilter: String,
    val matchServiceData: Boolean,
    val serviceDataUuid: String,
    val matchManufacturer: Boolean,
    val manufacturerIdText: String,
    val useLowPowerScan: Boolean,
    val deduplicateBursts: Boolean,
    val notifyOnEvent: Boolean,
    val notifyIgnoreBeacons: Boolean,
    val eventActions: Map<String, ButtonActionConfig>,
    val enabled: Boolean
)

sealed class WatchFormValidation {
    data class Valid(val device: WatchedDevice) : WatchFormValidation()

    data class Invalid(val message: String) : WatchFormValidation()
}

/**
 * Pure form initialization, mutation, and validation logic for [ConfigureWatchScreen].
 */
object ConfigureWatchFormLogic {
    fun createInitial(init: ConfigureWatchInit): ConfigureWatchForm {
        val existing = init.existing
        if (existing != null) return fromExistingDevice(existing, init)
        return fromDiscoveredDevice(init)
    }

    fun updateEventAction(
        form: ConfigureWatchForm,
        eventKey: String,
        updatedConfig: ButtonActionConfig
    ): ConfigureWatchForm {
        val next = form.eventActions.toMutableMap()
        if (updatedConfig.actionType == ButtonActionType.NONE) {
            next.remove(eventKey)
        } else {
            next[eventKey] = updatedConfig
        }
        return form.copy(eventActions = next)
    }

    fun validateAndBuild(
        init: ConfigureWatchInit,
        form: ConfigureWatchForm,
        clock: () -> Long = System::currentTimeMillis,
        idFactory: () -> String = { UUID.randomUUID().toString() }
    ): WatchFormValidation {
        val candidate = buildCandidateDevice(init, form, clock, idFactory)
        return if (candidate.hasValidFilter()) {
            WatchFormValidation.Valid(candidate)
        } else {
            WatchFormValidation.Invalid(
                "Enable at least one valid filter criterion (Android requires a hardware " +
                    "filter for screen-off scanning)."
            )
        }
    }

    private fun fromExistingDevice(
        existing: WatchedDevice,
        init: ConfigureWatchInit
    ): ConfigureWatchForm =
        ConfigureWatchForm(
            label = existing.label,
            selectedProfile = existing.deviceProfile,
            matchAddress = existing.matchAddress,
            matchName = existing.matchName,
            nameFilter = existing.name ?: init.initialName.orEmpty(),
            matchServiceData = existing.matchServiceDataUuid,
            serviceDataUuid = existing.serviceDataUuid ?: PayloadParser.BTHOME_V2_UUID,
            matchManufacturer = existing.matchManufacturerId,
            manufacturerIdText = existing.manufacturerId?.toString().orEmpty(),
            useLowPowerScan = existing.useLowPowerScan,
            deduplicateBursts = existing.deduplicateBursts,
            notifyOnEvent = existing.notifyOnEvent,
            notifyIgnoreBeacons = existing.notifyIgnoreBeacons,
            eventActions = existing.eventActions,
            enabled = existing.enabled
        )

    private fun fromDiscoveredDevice(init: ConfigureWatchInit): ConfigureWatchForm {
        val autoProfile = PayloadParser.detectDeviceProfile(init.initialName, init.initialPayload)
        val seenUuid = init.initialPayload?.serviceData?.keys?.firstOrNull()
        val seenMfr = init.initialPayload?.manufacturerData?.keys?.firstOrNull()
        val defaultLabel = init.initialName?.takeIf { it.isNotBlank() } ?: init.initialAddress
        return ConfigureWatchForm(
            label = defaultLabel,
            selectedProfile = autoProfile ?: DeviceProfile.GENERIC,
            matchAddress = true,
            matchName = false,
            nameFilter = init.initialName.orEmpty(),
            matchServiceData = false,
            serviceDataUuid = seenUuid ?: PayloadParser.BTHOME_V2_UUID,
            matchManufacturer = false,
            manufacturerIdText = seenMfr?.toString().orEmpty(),
            useLowPowerScan = true,
            deduplicateBursts = true,
            notifyOnEvent = false,
            notifyIgnoreBeacons = true,
            eventActions = emptyMap(),
            enabled = true
        )
    }

    private fun buildCandidateDevice(
        init: ConfigureWatchInit,
        form: ConfigureWatchForm,
        clock: () -> Long,
        idFactory: () -> String
    ): WatchedDevice {
        val existing = init.existing
        val isFlic = existing?.isFlic2Paired == true
        val cleanedActions =
            form.eventActions
                .filterValues { it.actionType != ButtonActionType.NONE }
                .mapValues { (_, cfg) -> cfg.copy(togglDescription = cfg.togglDescription.trim()) }
        val base =
            WatchedDevice(
                id = existing?.id ?: idFactory(),
                label = form.label.trim().ifBlank { init.initialName ?: init.initialAddress },
                address = init.initialAddress.trim().uppercase(Locale.US),
                name = form.nameFilter.trim().ifBlank { null },
                deviceProfile = if (isFlic) DeviceProfile.FLIC_BUTTON else form.selectedProfile,
                isFlic2Paired = isFlic,
                useLowPowerScan = form.useLowPowerScan,
                notifyOnEvent = form.notifyOnEvent,
                notifyIgnoreBeacons = form.notifyIgnoreBeacons,
                eventActions = cleanedActions,
                enabled = form.enabled,
                createdAtEpochMs = existing?.createdAtEpochMs ?: clock()
            )
        return applyFilterSettings(base, isFlic, form)
    }

    private fun applyFilterSettings(
        base: WatchedDevice,
        isFlic: Boolean,
        form: ConfigureWatchForm
    ): WatchedDevice {
        if (isFlic) return base.copy(matchAddress = true, deduplicateBursts = false)
        val uuid = form.serviceDataUuid.trim().takeIf { form.matchServiceData && it.isNotEmpty() }
        val mfr =
            if (form.matchManufacturer) {
                UiFormatters.parseManufacturerId(form.manufacturerIdText)
            } else {
                null
            }
        return base.copy(
            matchAddress = form.matchAddress,
            matchName = form.matchName,
            matchServiceDataUuid = form.matchServiceData,
            serviceDataUuid = uuid,
            matchManufacturerId = form.matchManufacturer,
            manufacturerId = mfr,
            deduplicateBursts = form.deduplicateBursts
        )
    }
}
