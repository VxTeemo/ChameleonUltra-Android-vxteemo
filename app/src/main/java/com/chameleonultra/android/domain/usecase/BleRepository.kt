package com.chameleonultra.android.domain.usecase

import com.chameleonultra.android.domain.model.BleDevice
import com.chameleonultra.android.domain.model.ChameleonFrame
import com.chameleonultra.android.domain.model.ConnectionState
import com.chameleonultra.android.domain.model.LogEntry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

interface BleRepository {
    val connectionState: StateFlow<ConnectionState>
    val logs: Flow<LogEntry>
    val discoveredDevices: StateFlow<List<BleDevice>>

    fun startScan()
    fun stopScan()
    suspend fun connect(device: BleDevice)
    suspend fun disconnect()

    /** Fire-and-forget command (no response wait). */
    suspend fun sendCommand(command: Int, status: Int = 0, data: ByteArray = byteArrayOf())

    /** Send a command and wait for the device response frame with the same command ID. */
    suspend fun request(
        command: Int,
        data: ByteArray = byteArrayOf(),
        timeoutMs: Long = 3000
    ): ChameleonFrame
}
