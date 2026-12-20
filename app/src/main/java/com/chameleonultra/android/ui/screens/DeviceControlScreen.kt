package com.chameleonultra.android.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.chameleonultra.android.domain.model.ChameleonCommands
import com.chameleonultra.android.domain.model.DeviceControlState
import com.chameleonultra.android.ui.DeviceControlViewModel

@Composable
fun DeviceControlScreen(
    viewModel: DeviceControlViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("设备设置", style = MaterialTheme.typography.headlineSmall)
            Button(onClick = viewModel::refresh, enabled = !state.isLoading) {
                Text("刷新")
            }
        }

        if (state.isLoading) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        state.error?.let { error ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer
                )
            ) {
                Text(
                    text = error,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }
        if (!state.connected) {
            Text(
                "未连接设备，请先在 Device 页连接 ChameleonUltra。",
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        DeviceInfoCard(state)
        SlotsCard(state, state.isLoading, viewModel)
        PollingCard(state, state.isLoading, viewModel)
        ButtonConfigCard(state, state.isLoading, viewModel)
    }
}

@Composable
private fun DeviceInfoCard(state: DeviceControlState) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text("设备信息", style = MaterialTheme.typography.titleMedium)
            Text("型号: ${state.deviceModel.ifEmpty { "-" }}")
            Text("固件: ${state.appVersion.ifEmpty { "-" }} (${state.gitVersion.ifEmpty { "-" }})")
            Text(
                if (state.batteryPercent > 0 || state.batteryVoltageMv > 0) {
                    "电量: ${state.batteryPercent}% (${state.batteryVoltageMv} mV)"
                } else {
                    "电量: -"
                }
            )
            Text("当前槽位: ${state.activeSlot}")
        }
    }
}

@Composable
private fun SlotsCard(
    state: DeviceControlState,
    busy: Boolean,
    viewModel: DeviceControlViewModel
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("卡槽 (1-16)", style = MaterialTheme.typography.titleMedium)
            (1..16).chunked(4).forEach { rowSlots ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    rowSlots.forEach { slot ->
                        val info = state.slots.firstOrNull { it.slot == slot }
                        val isActive = state.activeSlot == slot
                        Card(
                            modifier = Modifier
                                .weight(1f)
                                .clickable(enabled = !busy) {
                                    viewModel.setActiveSlot(slot)
                                },
                            colors = CardDefaults.cardColors(
                                containerColor = if (isActive) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant
                                }
                            )
                        ) {
                            Column(modifier = Modifier.padding(6.dp)) {
                                Text(
                                    text = "槽$slot${if (isActive) " ●" else ""}",
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(
                                    text = "HF:${if (info?.hfEnabled == true) "✓" else "✗"} ${info?.hfName ?: "-"}",
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1
                                )
                                Text(
                                    text = "LF:${if (info?.lfEnabled == true) "✓" else "✗"} ${info?.lfName ?: "-"}",
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }

            val active = state.slots.firstOrNull { it.slot == state.activeSlot }
            if (active != null) {
                Text(
                    "当前槽位 ${active.slot}: HF ${active.hfName} / LF ${active.lfName}",
                    style = MaterialTheme.typography.bodySmall
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            viewModel.setSlotEnabled(
                                active.slot,
                                ChameleonCommands.SenseType.HF,
                                !active.hfEnabled
                            )
                        },
                        enabled = !busy,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (active.hfEnabled) "禁用 HF" else "启用 HF")
                    }
                    OutlinedButton(
                        onClick = {
                            viewModel.setSlotEnabled(
                                active.slot,
                                ChameleonCommands.SenseType.LF,
                                !active.lfEnabled
                            )
                        },
                        enabled = !busy,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (active.lfEnabled) "禁用 LF" else "启用 LF")
                    }
                }
            }
        }
    }
}

@Composable
private fun PollingCard(
    state: DeviceControlState,
    busy: Boolean,
    viewModel: DeviceControlViewModel
) {
    var intervalText by remember(state.pollingIntervalMs) {
        mutableStateOf(state.pollingIntervalMs.toString())
    }
    var thresholdText by remember(state.longPressThresholdMs) {
        mutableStateOf(state.longPressThresholdMs.toString())
    }
    var skipMask by remember(state.slotPollingSkipMask) {
        mutableStateOf(state.slotPollingSkipMask)
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("自动轮询与按键", style = MaterialTheme.typography.titleMedium)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("启用自动轮询")
                Switch(
                    checked = state.pollingEnabled,
                    onCheckedChange = { viewModel.setPollingEnabled(it) },
                    enabled = !busy
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = intervalText,
                    onValueChange = { intervalText = it.filter(Char::isDigit) },
                    label = { Text("轮询间隔 (ms)") },
                    singleLine = true,
                    enabled = !busy,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = { viewModel.setPollingInterval(intervalText.toIntOrNull() ?: 0) },
                    enabled = !busy
                ) {
                    Text("应用")
                }
            }

            Text("跳过轮询的槽位（点击切换，位 0=槽 1）", style = MaterialTheme.typography.bodySmall)
            (1..16).chunked(4).forEach { rowSlots ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    rowSlots.forEach { slot ->
                        val skipped = (skipMask and (1 shl (slot - 1))) != 0
                        OutlinedButton(
                            onClick = { skipMask = skipMask xor (1 shl (slot - 1)) },
                            enabled = !busy,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("$slot${if (skipped) "✓" else ""}")
                        }
                    }
                }
            }
            Button(
                onClick = { viewModel.setSlotPollingSkipMask(skipMask) },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("应用跳过掩码 (0x%04X)".format(skipMask))
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("A+B 长按软重启")
                Switch(
                    checked = state.abRebootEnabled,
                    onCheckedChange = { viewModel.setAbRebootEnabled(it) },
                    enabled = !busy
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = thresholdText,
                    onValueChange = { thresholdText = it.filter(Char::isDigit) },
                    label = { Text("长按阈值 (ms)") },
                    singleLine = true,
                    enabled = !busy,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = {
                        viewModel.setLongPressThreshold(thresholdText.toIntOrNull() ?: 0)
                    },
                    enabled = !busy
                ) {
                    Text("应用")
                }
            }
        }
    }
}

@Composable
private fun ButtonConfigCard(
    state: DeviceControlState,
    busy: Boolean,
    viewModel: DeviceControlViewModel
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("按键功能", style = MaterialTheme.typography.titleMedium)
            FunctionSelector(
                label = "A 短按",
                selected = state.buttonShortA,
                enabled = !busy,
                onSelect = {
                    viewModel.setButtonFunction(
                        ChameleonCommands.ButtonType.A, false, it
                    )
                }
            )
            FunctionSelector(
                label = "A 长按",
                selected = state.buttonLongA,
                enabled = !busy,
                onSelect = {
                    viewModel.setButtonFunction(
                        ChameleonCommands.ButtonType.A, true, it
                    )
                }
            )
            FunctionSelector(
                label = "B 短按",
                selected = state.buttonShortB,
                enabled = !busy,
                onSelect = {
                    viewModel.setButtonFunction(
                        ChameleonCommands.ButtonType.B, false, it
                    )
                }
            )
            FunctionSelector(
                label = "B 长按",
                selected = state.buttonLongB,
                enabled = !busy,
                onSelect = {
                    viewModel.setButtonFunction(
                        ChameleonCommands.ButtonType.B, true, it
                    )
                }
            )
            Spacer(modifier = Modifier.height(4.dp))
        }
    }
}

@Composable
private fun FunctionSelector(
    label: String,
    selected: Int,
    enabled: Boolean,
    onSelect: (Int) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = Modifier.fillMaxWidth()) {
        OutlinedButton(
            onClick = { expanded = true },
            enabled = enabled,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("$label: ${ChameleonCommands.ButtonPressFunction.displayName(selected)}")
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            ChameleonCommands.ButtonPressFunction.all.forEach { function ->
                DropdownMenuItem(
                    text = {
                        Text(ChameleonCommands.ButtonPressFunction.displayName(function))
                    },
                    onClick = {
                        expanded = false
                        onSelect(function)
                    }
                )
            }
        }
    }
}
