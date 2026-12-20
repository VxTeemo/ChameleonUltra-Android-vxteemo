package com.chameleonultra.android.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.chameleonultra.android.domain.card.CardEmulateUseCase
import com.chameleonultra.android.domain.card.CardReadUseCase
import com.chameleonultra.android.domain.card.MifareCard
import com.chameleonultra.android.domain.darkside.DarksideUseCase
import com.chameleonultra.android.domain.mfkey32.MfKey32UseCase
import com.chameleonultra.android.domain.model.BleDevice
import com.chameleonultra.android.domain.model.ConnectionState
import com.chameleonultra.android.domain.model.LogEntry
import com.chameleonultra.android.domain.nested.NestedUseCase
import com.chameleonultra.android.domain.usecase.BleRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class MainViewModel @Inject constructor(
    private val bleRepository: BleRepository,
    private val cardReadUseCase: CardReadUseCase,
    private val cardEmulateUseCase: CardEmulateUseCase,
    private val mfKey32UseCase: MfKey32UseCase,
    private val nestedUseCase: NestedUseCase,
    private val darksideUseCase: DarksideUseCase
) : ViewModel() {

    val connectionState: StateFlow<ConnectionState> = bleRepository.connectionState
    val discoveredDevices: StateFlow<List<BleDevice>> = bleRepository.discoveredDevices

    private val _logs = MutableStateFlow<List<LogEntry>>(emptyList())
    val logs: StateFlow<List<LogEntry>> = _logs.asStateFlow()

    sealed class CardState {
        data object Empty : CardState()
        data class Loading(val currentSector: Int, val totalSectors: Int) : CardState()
        data class Error(val message: String) : CardState()
        data class Loaded(val card: MifareCard) : CardState()
    }

    private val _cardState = MutableStateFlow<CardState>(CardState.Empty)
    val cardState: StateFlow<CardState> = _cardState.asStateFlow()

    private val _isReading = MutableStateFlow(false)
    val isReading: StateFlow<Boolean> = _isReading.asStateFlow()

    private val _isEmulating = MutableStateFlow(false)
    val isEmulating: StateFlow<Boolean> = _isEmulating.asStateFlow()

    // Emulation slot selection (1-16)
    private val _selectedSlot = MutableStateFlow(1)
    val selectedSlot: StateFlow<Int> = _selectedSlot.asStateFlow()

    private val _keyRecoveryState = MutableStateFlow<KeyRecoveryState>(KeyRecoveryState.Idle)
    val keyRecoveryState: StateFlow<KeyRecoveryState> = _keyRecoveryState.asStateFlow()

    init {
        viewModelScope.launch {
            bleRepository.logs.collect { log ->
                _logs.update { current ->
                    (current + log).takeLast(200)
                }
            }
        }
    }

    fun startScan() {
        bleRepository.startScan()
    }

    fun stopScan() {
        bleRepository.stopScan()
    }

    fun connect(device: BleDevice) {
        viewModelScope.launch {
            bleRepository.connect(device)
        }
    }

    fun disconnect() {
        viewModelScope.launch {
            bleRepository.disconnect()
        }
    }

    fun sendCommand(command: Int, status: Int = 0, data: ByteArray = byteArrayOf()) {
        viewModelScope.launch {
            try {
                bleRepository.sendCommand(command, status, data)
            } catch (e: Exception) {
                _logs.update {
                    (it + LogEntry.Error(System.currentTimeMillis(), e.message ?: "send failed"))
                        .takeLast(200)
                }
            }
        }
    }

    fun startCardRead() {
        if (_isReading.value) return
        viewModelScope.launch {
            _isReading.value = true
            _cardState.value = CardState.Loading(0, 16)
            try {
                cardReadUseCase.execute().collect { progress ->
                    when (progress) {
                        is CardReadUseCase.Progress.Scanning -> {
                            _cardState.value = CardState.Loading(0, 16)
                        }
                        is CardReadUseCase.Progress.ReadingSector -> {
                            _cardState.value = CardState.Loading(
                                progress.sector + 1,
                                progress.total
                            )
                        }
                        is CardReadUseCase.Progress.Authenticating -> {
                            _cardState.value = CardState.Loading(
                                progress.sector + 1,
                                16
                            )
                        }
                        is CardReadUseCase.Progress.Success -> {
                            _cardState.value = CardState.Loaded(progress.card)
                        }
                        is CardReadUseCase.Progress.Error -> {
                            _cardState.value = CardState.Error(progress.message)
                        }
                    }
                }
            } catch (e: Exception) {
                _cardState.value = CardState.Error("Read failed: ${e.message}")
            } finally {
                _isReading.value = false
            }
        }
    }

    fun selectSlot(slot: Int) {
        _selectedSlot.value = slot.coerceIn(1, 16)
    }

    fun startEmulation() {
        val card = (_cardState.value as? CardState.Loaded)?.card
        if (card == null) {
            _cardState.value = CardState.Error("No card data loaded")
            return
        }
        val slot = _selectedSlot.value
        viewModelScope.launch {
            _isEmulating.value = true
            cardEmulateUseCase.execute(card, slot).collect { progress ->
                when (progress) {
                    is CardEmulateUseCase.Progress.Success -> {
                        _isEmulating.value = true
                    }
                    is CardEmulateUseCase.Progress.Error -> {
                        _isEmulating.value = false
                        _cardState.value = CardState.Error(progress.message)
                    }
                    else -> {}
                }
            }
        }
    }

    fun stopEmulation() {
        val slot = _selectedSlot.value
        viewModelScope.launch {
            try {
                cardEmulateUseCase.stopEmulation(slot)
            } catch (e: Exception) {
                _logs.update {
                    (it + LogEntry.Error(System.currentTimeMillis(), e.message ?: "stop failed"))
                        .takeLast(200)
                }
            } finally {
                _isEmulating.value = false
            }
        }
    }

    // Key recovery attacks
    fun startMfKey32() {
        viewModelScope.launch {
            _keyRecoveryState.value = KeyRecoveryState.Running("mfkey32", 0f, "Enabling detection...")
            try {
                mfKey32UseCase.execute().collect { progress ->
                    when (progress) {
                        is MfKey32UseCase.Progress.EnablingDetection -> {
                            _keyRecoveryState.value = KeyRecoveryState.Running(
                                "mfkey32", 0.1f, "Enabling detection..."
                            )
                        }
                        is MfKey32UseCase.Progress.WaitingForAuth -> {
                            _keyRecoveryState.value = KeyRecoveryState.Running(
                                "mfkey32", 0.3f, "Waiting for authentication..."
                            )
                        }
                        is MfKey32UseCase.Progress.LogsCollected -> {
                            _keyRecoveryState.value = KeyRecoveryState.Running(
                                "mfkey32", 0.6f, "Collected ${progress.count} logs"
                            )
                        }
                        is MfKey32UseCase.Progress.RecoveringKeys -> {
                            _keyRecoveryState.value = KeyRecoveryState.Running(
                                "mfkey32", 0.8f, "Recovering keys..."
                            )
                        }
                        is MfKey32UseCase.Progress.Success -> {
                            val mapped = linkedMapOf<Int, Pair<ByteArray?, ByteArray?>>()
                            progress.keys.forEach { (sector, pair) ->
                                mapped[sector] = pair.first to pair.second
                            }
                            _keyRecoveryState.value = KeyRecoveryState.Success(mapped)
                        }
                        is MfKey32UseCase.Progress.Error -> {
                            _keyRecoveryState.value = KeyRecoveryState.Error(progress.message)
                        }
                    }
                }
            } catch (e: Exception) {
                _keyRecoveryState.value = KeyRecoveryState.Error("mfkey32 failed: ${e.message}")
            }
        }
    }

    fun startNested() {
        viewModelScope.launch {
            _keyRecoveryState.value = KeyRecoveryState.Running("Nested", 0f, "Starting nested attack...")
            try {
                val loaded = _cardState.value as? CardState.Loaded
                val uid = loaded?.card?.uid?.takeIf { it.size == 4 }
                    ?: byteArrayOf(0, 0, 0, 0)
                val knownKeys = loaded?.card?.sectors
                    ?.flatMap { listOfNotNull(it.keyA, it.keyB) }
                    ?: emptyList()

                nestedUseCase.execute(uid = uid, knownKeys = knownKeys).collect { progress ->
                    when (progress) {
                        is NestedUseCase.Progress.Scanning -> {
                            _keyRecoveryState.value = KeyRecoveryState.Running(
                                "Nested", 0.1f, "Scanning..."
                            )
                        }
                        is NestedUseCase.Progress.UsingKnownKey -> {
                            _keyRecoveryState.value = KeyRecoveryState.Running(
                                "Nested", 0.2f, "Authenticating known key..."
                            )
                        }
                        is NestedUseCase.Progress.CollectingNonces -> {
                            _keyRecoveryState.value = KeyRecoveryState.Running(
                                "Nested", 0.4f,
                                "Collecting nonces (${progress.count})..."
                            )
                        }
                        is NestedUseCase.Progress.Recovering -> {
                            _keyRecoveryState.value = KeyRecoveryState.Running(
                                "Nested", 0.7f,
                                "Recovering sector ${progress.targetSector}..."
                            )
                        }
                        is NestedUseCase.Progress.Success -> {
                            val result = linkedMapOf<Int, Pair<ByteArray?, ByteArray?>>()
                            progress.keys.forEach { (target, key) ->
                                val sector = target.first
                                val current = result[sector] ?: (null to null)
                                result[sector] = if (target.second == 0) {
                                    key to current.second
                                } else {
                                    current.first to key
                                }
                            }
                            _keyRecoveryState.value = KeyRecoveryState.Success(result)
                        }
                        is NestedUseCase.Progress.Error -> {
                            _keyRecoveryState.value = KeyRecoveryState.Error(progress.message)
                        }
                    }
                }
            } catch (e: Exception) {
                _keyRecoveryState.value = KeyRecoveryState.Error("Nested failed: ${e.message}")
            }
        }
    }

    fun startDarkside() {
        viewModelScope.launch {
            _keyRecoveryState.value = KeyRecoveryState.Running("Darkside", 0f, "Starting darkside attack...")
            try {
                darksideUseCase.execute(sector = 0, keyType = 0).collect { progress ->
                    when (progress) {
                        is com.chameleonultra.android.domain.darkside.DarksideAttack.Progress.Initializing -> {
                            _keyRecoveryState.value = KeyRecoveryState.Running(
                                "Darkside", 0.1f, "Initializing..."
                            )
                        }
                        is com.chameleonultra.android.domain.darkside.DarksideAttack.Progress.CollectingTraces -> {
                            _keyRecoveryState.value = KeyRecoveryState.Running(
                                "Darkside", 0.4f,
                                "Collecting trace ${progress.current}/${progress.total}..."
                            )
                        }
                        is com.chameleonultra.android.domain.darkside.DarksideAttack.Progress.Solving -> {
                            _keyRecoveryState.value = KeyRecoveryState.Running(
                                "Darkside", 0.8f, "Solving..."
                            )
                        }
                        is com.chameleonultra.android.domain.darkside.DarksideAttack.Progress.Success -> {
                            val mapped = linkedMapOf<Int, Pair<ByteArray?, ByteArray?>>()
                            progress.keys.forEach { (sector, key) ->
                                mapped[sector] = key to null
                            }
                            _keyRecoveryState.value = KeyRecoveryState.Success(mapped)
                        }
                        is com.chameleonultra.android.domain.darkside.DarksideAttack.Progress.Error -> {
                            _keyRecoveryState.value = KeyRecoveryState.Error(progress.message)
                        }
                    }
                }
            } catch (e: Exception) {
                _keyRecoveryState.value = KeyRecoveryState.Error("Darkside failed: ${e.message}")
            }
        }
    }

    fun clearRecoveryState() {
        _keyRecoveryState.value = KeyRecoveryState.Idle
    }

    override fun onCleared() {
        super.onCleared()
        viewModelScope.launch {
            bleRepository.disconnect()
        }
    }

    sealed class KeyRecoveryState {
        data object Idle : KeyRecoveryState()
        data class Running(
            val title: String,
            val progress: Float,
            val status: String
        ) : KeyRecoveryState()
        data class Success(
            val keys: Map<Int, Pair<ByteArray?, ByteArray?>>
        ) : KeyRecoveryState()
        data class Error(val message: String) : KeyRecoveryState()
    }
}
