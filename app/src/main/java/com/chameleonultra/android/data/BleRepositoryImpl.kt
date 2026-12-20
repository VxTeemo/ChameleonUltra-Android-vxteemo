package com.chameleonultra.android.data

import com.chameleonultra.android.data.ble.BleManager
import com.chameleonultra.android.data.ble.ChameleonProtocol
import com.chameleonultra.android.domain.model.BleDevice
import com.chameleonultra.android.domain.model.ChameleonFrame
import com.chameleonultra.android.domain.model.ConnectionState
import com.chameleonultra.android.domain.model.LogEntry
import com.chameleonultra.android.domain.usecase.BleRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class BleRepositoryImpl @Inject constructor(
    private val bleManager: BleManager
) : BleRepository {

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val pending = ConcurrentHashMap<Int, CompletableDeferred<ChameleonFrame>>()

    override val connectionState: StateFlow<ConnectionState> = bleManager.connectionState
    override val logs: Flow<LogEntry> = bleManager.logs
    override val discoveredDevices: StateFlow<List<BleDevice>> = bleManager.discoveredDevices

    init {
        scope.launch {
            bleManager.frames.collect { frame ->
                val deferred = pending.remove(frame.command)
                deferred?.complete(frame)
            }
        }
    }

    override fun startScan() = bleManager.startScan()
    override fun stopScan() = bleManager.stopScan()

    override suspend fun connect(device: BleDevice) {
        bleManager.connect(device)
    }

    override suspend fun disconnect() {
        bleManager.disconnect()
        pending.values.forEach { it.cancel() }
        pending.clear()
    }

    override suspend fun sendCommand(command: Int, status: Int, data: ByteArray) {
        val frame = ChameleonProtocol.buildFrame(command, status, data)
        if (!bleManager.sendFrame(frame)) {
            throw IOException("BLE send failed (command=$command)")
        }
    }

    override suspend fun request(
        command: Int,
        data: ByteArray,
        timeoutMs: Long
    ): ChameleonFrame {
        val deferred = CompletableDeferred<ChameleonFrame>()
        pending[command]?.cancel()
        pending[command] = deferred
        try {
            val frame = ChameleonProtocol.buildFrame(command, 0, data)
            if (!bleManager.sendFrame(frame)) {
                throw IOException("BLE send failed (command=$command)")
            }
            return withTimeout(timeoutMs) { deferred.await() }
        } catch (e: TimeoutCancellationException) {
            throw IOException("Timeout waiting for response (command=$command)", e)
        } finally {
            pending.remove(command, deferred)
        }
    }
}
