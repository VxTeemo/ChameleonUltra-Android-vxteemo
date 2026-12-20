package com.chameleonultra.android.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.chameleonultra.android.domain.model.ChameleonCommands
import com.chameleonultra.android.domain.model.ChameleonFrame
import com.chameleonultra.android.domain.model.ConnectionState
import com.chameleonultra.android.domain.model.DeviceControlState
import com.chameleonultra.android.domain.model.SlotInfo
import com.chameleonultra.android.domain.usecase.BleRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException
import javax.inject.Inject

@HiltViewModel
class DeviceControlViewModel @Inject constructor(
    private val bleRepository: BleRepository
) : ViewModel() {

    private val _state = MutableStateFlow(DeviceControlState())
    val state: StateFlow<DeviceControlState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            bleRepository.connectionState.collect { connection ->
                val connected = connection is ConnectionState.Connected
                _state.update { it.copy(connected = connected) }
                if (connected) {
                    refresh()
                }
            }
        }
    }

    fun refresh() {
        runOp { refreshInternal() }
    }

    fun setActiveSlot(slot: Int) {
        val clamped = slot.coerceIn(1, 16)
        runOp {
            requestSuccess(
                ChameleonCommands.SET_ACTIVE_SLOT,
                byteArrayOf((clamped - 1).toByte()),
                "SET_ACTIVE_SLOT"
            )
            refreshInternal()
        }
    }

    fun setSlotEnabled(slot: Int, senseType: Int, enabled: Boolean) {
        val clamped = slot.coerceIn(1, 16)
        runOp {
            requestSuccess(
                ChameleonCommands.SET_SLOT_ENABLE,
                byteArrayOf(
                    (clamped - 1).toByte(),
                    senseType.toByte(),
                    if (enabled) 1 else 0
                ),
                "SET_SLOT_ENABLE"
            )
            refreshInternal()
        }
    }

    fun setPollingEnabled(enabled: Boolean) {
        runOp {
            requestSuccess(
                ChameleonCommands.SET_POLLING_ENABLE,
                byteArrayOf(if (enabled) 1 else 0),
                "SET_POLLING_ENABLE"
            )
            refreshInternal()
        }
    }

    fun setPollingInterval(intervalMs: Int) {
        if (intervalMs !in 100..5000) {
            _state.update { it.copy(error = "轮询间隔必须在 100-5000 ms 之间") }
            return
        }
        runOp {
            requestSuccess(
                ChameleonCommands.SET_POLLING_INTERVAL,
                byteArrayOf(
                    ((intervalMs shr 8) and 0xFF).toByte(),
                    (intervalMs and 0xFF).toByte()
                ),
                "SET_POLLING_INTERVAL"
            )
            refreshInternal()
        }
    }

    fun setAbRebootEnabled(enabled: Boolean) {
        runOp {
            requestSuccess(
                ChameleonCommands.SET_AB_REBOOT_ENABLE,
                byteArrayOf(if (enabled) 1 else 0),
                "SET_AB_REBOOT_ENABLE"
            )
            refreshInternal()
        }
    }

    fun setSlotPollingSkipMask(mask: Int) {
        val clamped = mask and 0xFFFF
        runOp {
            requestSuccess(
                ChameleonCommands.SET_SLOT_POLLING_SKIP,
                byteArrayOf(
                    ((clamped shr 8) and 0xFF).toByte(),
                    (clamped and 0xFF).toByte()
                ),
                "SET_SLOT_POLLING_SKIP"
            )
            refreshInternal()
        }
    }

    fun setLongPressThreshold(thresholdMs: Int) {
        if (thresholdMs !in 100..10000) {
            _state.update { it.copy(error = "长按阈值必须在 100-10000 ms 之间") }
            return
        }
        runOp {
            requestSuccess(
                ChameleonCommands.SET_LONG_PRESS_THRESHOLD,
                byteArrayOf(
                    ((thresholdMs shr 8) and 0xFF).toByte(),
                    (thresholdMs and 0xFF).toByte()
                ),
                "SET_LONG_PRESS_THRESHOLD"
            )
            refreshInternal()
        }
    }

    fun setButtonFunction(button: Int, longPress: Boolean, function: Int) {
        val command = if (longPress) {
            ChameleonCommands.SET_LONG_BUTTON_PRESS_CONFIG
        } else {
            ChameleonCommands.SET_BUTTON_PRESS_CONFIG
        }
        runOp {
            requestSuccess(
                command,
                byteArrayOf(button.toByte(), function.toByte()),
                "SET_BUTTON_PRESS_CONFIG"
            )
            refreshInternal()
        }
    }

    private fun runOp(block: suspend () -> Unit) {
        viewModelScope.launch {
            _state.update { it.copy(isLoading = true, error = null) }
            try {
                block()
                _state.update { it.copy(isLoading = false) }
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        isLoading = false,
                        error = e.message ?: "操作失败"
                    )
                }
            }
        }
    }

    private suspend fun refreshInternal() {
        val current = _state.value

        val version = bleRepository.request(ChameleonCommands.GET_APP_VERSION)
        val appVersion = if (version.data.size >= 2) {
            "v${version.data[0].toInt() and 0xFF}.${version.data[1].toInt() and 0xFF}"
        } else {
            ""
        }

        val git = bleRepository.request(ChameleonCommands.GET_GIT_VERSION)
        val gitVersion = String(git.data, Charsets.UTF_8)

        val model = bleRepository.request(ChameleonCommands.GET_DEVICE_MODEL)
        val deviceModel = when (model.data.firstOrNull()?.toInt()?.and(0xFF)) {
            0 -> "Chameleon Ultra"
            1 -> "Chameleon Lite"
            else -> "Chameleon"
        }

        val active = bleRepository.request(ChameleonCommands.GET_ACTIVE_SLOT)
        val activeSlot = ((active.data.firstOrNull()?.toInt() ?: 0) and 0xFF) + 1

        val slotInfoResp = bleRepository.request(ChameleonCommands.GET_SLOT_INFO)
        val enabledResp = bleRepository.request(ChameleonCommands.GET_ENABLED_SLOTS)
        val slots = parseSlots(slotInfoResp.data, enabledResp.data)

        val pollingEnable = bleRepository.request(ChameleonCommands.GET_POLLING_ENABLE)
        val pollingInterval = bleRepository.request(ChameleonCommands.GET_POLLING_INTERVAL)
        val abReboot = bleRepository.request(ChameleonCommands.GET_AB_REBOOT_ENABLE)
        val skipMask = bleRepository.request(ChameleonCommands.GET_SLOT_POLLING_SKIP)
        val threshold = bleRepository.request(ChameleonCommands.GET_LONG_PRESS_THRESHOLD)

        val shortA = requestButtonConfig(ChameleonCommands.GET_BUTTON_PRESS_CONFIG, ChameleonCommands.ButtonType.A)
        val longA = requestButtonConfig(ChameleonCommands.GET_LONG_BUTTON_PRESS_CONFIG, ChameleonCommands.ButtonType.A)
        val shortB = requestButtonConfig(ChameleonCommands.GET_BUTTON_PRESS_CONFIG, ChameleonCommands.ButtonType.B)
        val longB = requestButtonConfig(ChameleonCommands.GET_LONG_BUTTON_PRESS_CONFIG, ChameleonCommands.ButtonType.B)

        var batteryVoltage = 0
        var batteryPercent = 0
        try {
            val battery = bleRepository.request(ChameleonCommands.GET_BATTERY_INFO_EX)
            if (battery.status == ChameleonCommands.Status.SUCCESS && battery.data.size >= 4) {
                batteryVoltage = ((battery.data[0].toInt() and 0xFF) shl 8) or
                    (battery.data[1].toInt() and 0xFF)
                batteryPercent = battery.data[2].toInt() and 0xFF
            } else {
                val legacy = bleRepository.request(ChameleonCommands.GET_BATTERY_INFO)
                if (legacy.status == ChameleonCommands.Status.SUCCESS && legacy.data.size >= 3) {
                    batteryVoltage = ((legacy.data[0].toInt() and 0xFF) shl 8) or
                        (legacy.data[1].toInt() and 0xFF)
                    batteryPercent = legacy.data[2].toInt() and 0xFF
                }
            }
        } catch (_: Exception) {
            // Battery query is optional.
        }

        _state.value = current.copy(
            appVersion = appVersion,
            gitVersion = gitVersion,
            deviceModel = deviceModel,
            batteryVoltageMv = batteryVoltage,
            batteryPercent = batteryPercent,
            activeSlot = activeSlot.coerceIn(1, 16),
            slots = slots,
            pollingEnabled = pollingEnable.data.firstOrNull()?.toInt() == 1,
            pollingIntervalMs = readU16(pollingInterval.data, 500).coerceIn(100, 5000),
            abRebootEnabled = abReboot.data.firstOrNull()?.toInt() == 1,
            slotPollingSkipMask = readU16(skipMask.data, 0),
            longPressThresholdMs = readU16(threshold.data, 1000),
            buttonShortA = shortA,
            buttonLongA = longA,
            buttonShortB = shortB,
            buttonLongB = longB
        )
    }

    private suspend fun requestButtonConfig(command: Int, button: Int): Int {
        val response = bleRepository.request(command, byteArrayOf(button.toByte()))
        return response.data.firstOrNull()?.toInt()?.and(0xFF) ?: ChameleonCommands.ButtonPressFunction.NONE
    }

    private fun parseSlots(slotData: ByteArray, enabledData: ByteArray): List<SlotInfo> {
        val slotCount = (slotData.size / 4).coerceAtMost(16)
        return (0 until slotCount).map { index ->
            val offset = index * 4
            val hfType = ((slotData[offset].toInt() and 0xFF) shl 8) or
                (slotData[offset + 1].toInt() and 0xFF)
            val lfType = ((slotData[offset + 2].toInt() and 0xFF) shl 8) or
                (slotData[offset + 3].toInt() and 0xFF)
            val enabledOffset = index * 2
            val hfEnabled = enabledOffset + 1 < enabledData.size &&
                enabledData[enabledOffset].toInt() != 0
            val lfEnabled = enabledOffset + 1 < enabledData.size &&
                enabledData[enabledOffset + 1].toInt() != 0
            SlotInfo(index + 1, hfType, lfType, hfEnabled, lfEnabled)
        }
    }

    private fun readU16(data: ByteArray, default: Int): Int {
        if (data.size < 2) return default
        return ((data[0].toInt() and 0xFF) shl 8) or (data[1].toInt() and 0xFF)
    }

    private suspend fun requestSuccess(command: Int, data: ByteArray, name: String): ChameleonFrame {
        val response = bleRepository.request(command, data)
        if (response.status != ChameleonCommands.Status.SUCCESS) {
            throw IOException("$name 失败: status=0x${response.status.toString(16)}")
        }
        return response
    }
}
