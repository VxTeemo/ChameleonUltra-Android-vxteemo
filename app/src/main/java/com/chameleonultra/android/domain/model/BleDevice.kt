package com.chameleonultra.android.domain.model

/**
 * Discovered Chameleon device.
 */
data class BleDevice(
    val name: String,
    val address: String,
    val type: Type = Type.ULTRA
) {
    enum class Type {
        ULTRA,
        LITE
    }
}
