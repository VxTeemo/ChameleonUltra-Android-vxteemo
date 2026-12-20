package com.chameleonultra.android.data.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.ParcelUuid
import com.chameleonultra.android.domain.model.BleDevice
import com.chameleonultra.android.domain.model.ChameleonFrame
import com.chameleonultra.android.domain.model.ConnectionState
import com.chameleonultra.android.domain.model.LogEntry
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Suppress("DEPRECATION")
@SuppressLint("MissingPermission")
@Singleton
class BleManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    companion object {
        val NUS_SERVICE_UUID: UUID = UUID.fromString("6E400001-B5A3-F393-E0A9-E50E24DCCA9E")
        val NUS_RX_CHARACTERISTIC: UUID = UUID.fromString("6E400002-B5A3-F393-E0A9-E50E24DCCA9E")
        val NUS_TX_CHARACTERISTIC: UUID = UUID.fromString("6E400003-B5A3-F393-E0A9-E50E24DCCA9E")
        val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

        private val DEVICE_NAMES = listOf("ChameleonUltra", "ChameleonLite", "CU-", "CL-")
    }

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val bluetoothAdapter: BluetoothAdapter? =
        (context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
    private val scanner: BluetoothLeScanner?
        get() = bluetoothAdapter?.bluetoothLeScanner

    private var bluetoothGatt: BluetoothGatt? = null
    private var rxCharacteristic: BluetoothGattCharacteristic? = null
    private var txCharacteristic: BluetoothGattCharacteristic? = null
    private var pendingDevice: BleDevice? = null
    private var currentMtu = 23

    private val rxBuffer = ByteArrayOutputStream()
    private val writeMutex = Mutex()
    private var writeCompletion: CompletableDeferred<Boolean>? = null

    private val _connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    val connectionState = _connectionState.asStateFlow()

    private val _devices = MutableStateFlow<List<BleDevice>>(emptyList())
    val discoveredDevices = _devices.asStateFlow()

    private val _logs = MutableSharedFlow<LogEntry>(extraBufferCapacity = 200)
    val logs = _logs.asSharedFlow()

    private val _frames = MutableSharedFlow<ChameleonFrame>(extraBufferCapacity = 32)
    val frames = _frames.asSharedFlow()

    private var isScanning = false

    private fun logInfo(message: String) {
        _logs.tryEmit(LogEntry.Info(System.currentTimeMillis(), message))
    }

    private fun logError(message: String) {
        _logs.tryEmit(LogEntry.Error(System.currentTimeMillis(), message))
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val device = result.device ?: return
            if (isChameleonDevice(device)) {
                addDevice(device)
            }
        }

        override fun onBatchScanResults(results: MutableList<ScanResult>) {
            results.forEach { result ->
                val device = result.device ?: return@forEach
                if (isChameleonDevice(device)) {
                    addDevice(device)
                }
            }
        }

        override fun onScanFailed(errorCode: Int) {
            logError("Scan failed: error code $errorCode")
            isScanning = false
            if (_connectionState.value is ConnectionState.Scanning) {
                _connectionState.value = ConnectionState.Disconnected
            }
        }
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt?, status: Int, newState: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                logError("GATT connection status: $status")
            }
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> {
                    val device = pendingDevice ?: BleDevice(
                        name = gatt?.device?.name ?: "ChameleonUltra",
                        address = gatt?.device?.address ?: ""
                    )
                    logInfo("Connected to ${device.address}")
                    _connectionState.value = ConnectionState.Connected(device)
                    gatt?.discoverServices()
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    logInfo("Disconnected")
                    _connectionState.value = ConnectionState.Disconnected
                    cleanupGatt()
                }
            }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt?, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                logError("Service discovery failed: $status")
                return
            }
            val activeGatt = gatt ?: return
            val service = activeGatt.getService(NUS_SERVICE_UUID)
            if (service == null) {
                logError("NUS service not found")
                return
            }
            rxCharacteristic = service.getCharacteristic(NUS_RX_CHARACTERISTIC)
            txCharacteristic = service.getCharacteristic(NUS_TX_CHARACTERISTIC)
            if (rxCharacteristic == null) {
                logError("RX characteristic not found")
            }
            val tx = txCharacteristic
            if (tx != null) {
                enableNotifications(activeGatt, tx)
            } else {
                logError("TX characteristic not found")
            }
        }

        override fun onDescriptorWrite(
            gatt: BluetoothGatt?,
            descriptor: BluetoothGattDescriptor?,
            status: Int
        ) {
            if (status == BluetoothGatt.GATT_SUCCESS) {
                logInfo("Notifications enabled")
                gatt?.requestMtu(247)
            } else {
                logError("Failed to enable notifications: $status")
            }
        }

        override fun onMtuChanged(gatt: BluetoothGatt?, mtu: Int, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) {
                currentMtu = mtu.coerceAtLeast(23)
                logInfo("MTU set to $currentMtu")
            }
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        ) {
            handleIncoming(value)
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt?,
            characteristic: BluetoothGattCharacteristic?
        ) {
            characteristic?.value?.let { handleIncoming(it) }
        }

        override fun onCharacteristicWrite(
            gatt: BluetoothGatt?,
            characteristic: BluetoothGattCharacteristic?,
            status: Int
        ) {
            val deferred = writeCompletion
            writeCompletion = null
            deferred?.complete(status == BluetoothGatt.GATT_SUCCESS)
        }
    }

    fun startScan() {
        if (isScanning) return
        val activeScanner = scanner
        if (bluetoothAdapter == null || !bluetoothAdapter.isEnabled || activeScanner == null) {
            logError("Bluetooth LE scanner not available or Bluetooth disabled")
            _connectionState.value = ConnectionState.Error("Bluetooth unavailable")
            return
        }

        _devices.value = emptyList()
        isScanning = true
        _connectionState.value = ConnectionState.Scanning

        val filter = ScanFilter.Builder()
            .setServiceUuid(ParcelUuid(NUS_SERVICE_UUID))
            .build()
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        try {
            activeScanner.startScan(listOf(filter), settings, scanCallback)
            logInfo("Scanning started...")
        } catch (e: Exception) {
            logError("Failed to start scan: ${e.message}")
            isScanning = false
            _connectionState.value = ConnectionState.Disconnected
        }
    }

    fun stopScan() {
        if (!isScanning) return
        try {
            scanner?.stopScan(scanCallback)
            logInfo("Scanning stopped")
        } catch (e: Exception) {
            logError("Failed to stop scan: ${e.message}")
        }
        isScanning = false
        if (_connectionState.value is ConnectionState.Scanning) {
            _connectionState.value = ConnectionState.Disconnected
        }
    }

    fun connect(device: BleDevice) {
        stopScan()
        pendingDevice = device
        _connectionState.value = ConnectionState.Connecting(device)

        val bluetoothDevice = bluetoothAdapter?.getRemoteDevice(device.address)
        if (bluetoothDevice == null) {
            logError("Device not found: ${device.address}")
            _connectionState.value = ConnectionState.Disconnected
            return
        }
        try {
            bluetoothGatt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                bluetoothDevice.connectGatt(context, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
            } else {
                bluetoothDevice.connectGatt(context, false, gattCallback)
            }
        } catch (e: Exception) {
            logError("Failed to connect: ${e.message}")
            _connectionState.value = ConnectionState.Disconnected
        }
    }

    fun disconnect() {
        bluetoothGatt?.disconnect()
    }

    /**
     * Write a raw protocol frame to the NUS RX characteristic.
     * Splits the frame into MTU-safe chunks and waits for each write callback.
     */
    suspend fun sendFrame(data: ByteArray): Boolean = writeMutex.withLock {
        val gatt = bluetoothGatt ?: run {
            logError("Not connected")
            return@withLock false
        }
        val characteristic = rxCharacteristic ?: run {
            logError("RX characteristic not available")
            return@withLock false
        }
        val chunkSize = (currentMtu - 3).coerceAtLeast(20)
        var offset = 0
        while (offset < data.size) {
            val end = minOf(offset + chunkSize, data.size)
            val chunk = data.copyOfRange(offset, end)
            val deferred = CompletableDeferred<Boolean>()
            writeCompletion = deferred
            if (!writeChunk(gatt, characteristic, chunk)) {
                writeCompletion = null
                logError("Failed to write characteristic")
                return@withLock false
            }
            val ok = withTimeoutOrNull(2000) { deferred.await() } ?: false
            if (!ok) {
                logError("BLE write failed or timed out")
                return@withLock false
            }
            offset = end
        }
        _logs.tryEmit(LogEntry.Command(System.currentTimeMillis(), data))
        true
    }

    private fun writeChunk(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        chunk: ByteArray
    ): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                gatt.writeCharacteristic(
                    characteristic,
                    chunk,
                    BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                ) == BluetoothStatusCodes.SUCCESS
            } else {
                characteristic.value = chunk
                characteristic.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                gatt.writeCharacteristic(characteristic)
            }
        } catch (e: Exception) {
            logError("Write error: ${e.message}")
            false
        }
    }

    private fun enableNotifications(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
        gatt.setCharacteristicNotification(characteristic, true)
        val descriptor = characteristic.getDescriptor(CCCD_UUID)
        if (descriptor == null) {
            logError("CCCD descriptor not found")
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            gatt.writeDescriptor(descriptor, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
        } else {
            descriptor.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            gatt.writeDescriptor(descriptor)
        }
    }

    private fun handleIncoming(data: ByteArray) {
        _logs.tryEmit(LogEntry.Response(System.currentTimeMillis(), data))
        synchronized(rxBuffer) {
            rxBuffer.write(data)
            var buffer = rxBuffer.toByteArray()
            while (true) {
                val (frame, consume) = ChameleonProtocol.findFrame(buffer)
                if (frame != null) {
                    _frames.tryEmit(frame)
                    buffer = buffer.copyOfRange(consume, buffer.size)
                } else if (consume > 0) {
                    buffer = buffer.copyOfRange(consume, buffer.size)
                } else {
                    break
                }
            }
            rxBuffer.reset()
            rxBuffer.write(buffer)
        }
    }

    private fun isChameleonDevice(device: BluetoothDevice): Boolean {
        val name = device.name ?: return false
        return DEVICE_NAMES.any { name.contains(it, ignoreCase = true) }
    }

    private fun addDevice(device: BluetoothDevice) {
        val currentDevices = _devices.value.toMutableList()
        if (currentDevices.none { it.address == device.address }) {
            val name = device.name ?: "Unknown"
            val bleDevice = BleDevice(
                name = name,
                address = device.address,
                type = if (name.contains("Lite", ignoreCase = true)) {
                    BleDevice.Type.LITE
                } else {
                    BleDevice.Type.ULTRA
                }
            )
            currentDevices.add(bleDevice)
            _devices.value = currentDevices
            logInfo("Found: ${bleDevice.name} (${bleDevice.address})")
        }
    }

    private fun cleanupGatt() {
        writeCompletion?.complete(false)
        writeCompletion = null
        rxBuffer.reset()
        bluetoothGatt?.close()
        bluetoothGatt = null
        rxCharacteristic = null
        txCharacteristic = null
        pendingDevice = null
        currentMtu = 23
    }

    fun cleanup() {
        stopScan()
        disconnect()
        cleanupGatt()
        scope.cancel()
    }
}
