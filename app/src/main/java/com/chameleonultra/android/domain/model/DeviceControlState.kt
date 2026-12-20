package com.chameleonultra.android.domain.model

/**
 * Slot metadata returned by GET_SLOT_INFO + GET_ENABLED_SLOTS.
 *
 * @param slot User-facing slot number (1-16)
 */
data class SlotInfo(
    val slot: Int,
    val hfType: Int,
    val lfType: Int,
    val hfEnabled: Boolean,
    val lfEnabled: Boolean
) {
    val hfName: String get() = ChameleonCommands.TagType.displayName(hfType)
    val lfName: String get() = ChameleonCommands.TagType.displayName(lfType)
}

/**
 * Settings / control state exposed by the ported firmware.
 */
data class DeviceControlState(
    val connected: Boolean = false,
    val appVersion: String = "",
    val gitVersion: String = "",
    val deviceModel: String = "",
    val batteryVoltageMv: Int = 0,
    val batteryPercent: Int = 0,
    val activeSlot: Int = 1,
    val slots: List<SlotInfo> = emptyList(),
    val pollingEnabled: Boolean = false,
    val pollingIntervalMs: Int = 500,
    val abRebootEnabled: Boolean = true,
    val slotPollingSkipMask: Int = 0,
    val longPressThresholdMs: Int = 1000,
    val buttonShortA: Int = ChameleonCommands.ButtonPressFunction.NEXT_SLOT,
    val buttonLongA: Int = ChameleonCommands.ButtonPressFunction.CLONE,
    val buttonShortB: Int = ChameleonCommands.ButtonPressFunction.PREV_SLOT,
    val buttonLongB: Int = ChameleonCommands.ButtonPressFunction.BATTERY,
    val isLoading: Boolean = false,
    val error: String? = null
)
