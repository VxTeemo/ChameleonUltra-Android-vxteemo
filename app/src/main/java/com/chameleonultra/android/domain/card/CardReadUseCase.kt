package com.chameleonultra.android.domain.card

import com.chameleonultra.android.domain.model.ChameleonCommands
import com.chameleonultra.android.domain.usecase.BleRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import javax.inject.Inject

/**
 * Read a MIFARE Classic card using the official v2.3.0 command set.
 */
class CardReadUseCase @Inject constructor(
    private val bleRepository: BleRepository
) {

    sealed class Progress {
        data object Scanning : Progress()
        data class ReadingSector(val sector: Int, val total: Int) : Progress()
        data class Authenticating(val sector: Int, val keyType: String) : Progress()
        data class Success(val card: MifareCard) : Progress()
        data class Error(val message: String) : Progress()
    }

    companion object {
        val DEFAULT_KEYS = listOf(
            byteArrayOf(0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte()),
            byteArrayOf(0xA0.toByte(), 0xA1.toByte(), 0xA2.toByte(), 0xA3.toByte(), 0xA4.toByte(), 0xA5.toByte()),
            byteArrayOf(0xD3.toByte(), 0xF7.toByte(), 0xD3.toByte(), 0xF7.toByte(), 0xD3.toByte(), 0xF7.toByte()),
            byteArrayOf(0x00, 0x00, 0x00, 0x00, 0x00, 0x00),
            byteArrayOf(0xB0.toByte(), 0xB1.toByte(), 0xB2.toByte(), 0xB3.toByte(), 0xB4.toByte(), 0xB5.toByte()),
            byteArrayOf(0x4D, 0x49, 0x46, 0x41, 0x52, 0x45) // "MIFARE"
        )
    }

    fun execute(knownKeys: List<ByteArray> = emptyList()): Flow<Progress> = flow {
        try {
            emit(Progress.Scanning)
            val scan = bleRepository.request(ChameleonCommands.HF14A_SCAN, timeoutMs = 5000)
            if (scan.status != ChameleonCommands.Status.HF_TAG_OK || scan.data.isEmpty()) {
                emit(Progress.Error("No HF tag found (status=0x${scan.status.toString(16)})"))
                return@flow
            }

            val parsed = parseScan(scan.data)
            val type = detectCardType(parsed.sak)
            val totalSectors = sectorCount(type)
            val allKeys = (knownKeys + DEFAULT_KEYS)
                .filter { it.size == 6 }
                .distinctBy { key -> key.joinToString("") { "%02X".format(it) } }

            val sectors = mutableListOf<Sector>()
            for (sectorNum in 0 until totalSectors) {
                emit(Progress.ReadingSector(sectorNum, totalSectors))
                val blocksPerSector = if (sectorNum < 32) 4 else 16
                val blockStart = blockIndexForSector(sectorNum)
                val foundKey = findSectorKey(blockStart, allKeys)
                val blocks = mutableListOf<Block>()

                for (blockOffset in 0 until blocksPerSector) {
                    val blockData = if (foundKey != null) {
                        readBlock(blockStart + blockOffset, foundKey.first, foundKey.second)
                    } else {
                        null
                    }
                    blocks.add(Block(blockOffset, blockData ?: ByteArray(16)))
                }

                val trailer = blocks.lastOrNull()?.data
                val keyA = trailer?.takeIf { it.size >= 16 }?.copyOfRange(0, 6)
                val keyB = trailer?.takeIf { it.size >= 16 }?.copyOfRange(10, 16)
                val accessBits = trailer?.takeIf { it.size >= 16 }?.copyOfRange(6, 10)
                    ?: byteArrayOf(0xFF.toByte(), 0x07, 0x80.toByte(), 0x69)

                sectors.add(
                    Sector(
                        number = sectorNum,
                        blocks = blocks,
                        keyA = keyA,
                        keyB = keyB,
                        accessBits = accessBits
                    )
                )
            }

            emit(
                Progress.Success(
                    MifareCard(
                        uid = parsed.uid,
                        sak = parsed.sak,
                        atqa = parsed.atqa,
                        type = type,
                        sectors = sectors
                    )
                )
            )
        } catch (e: Exception) {
            emit(Progress.Error("Card read failed: ${e.message}"))
        }
    }

    private data class ScanData(
        val uid: ByteArray,
        val atqa: ByteArray,
        val sak: Byte,
        val ats: ByteArray
    )

    private fun parseScan(data: ByteArray): ScanData {
        var offset = 0
        val uidLen = data[offset++].toInt() and 0xFF
        if (offset + uidLen + 4 > data.size) throw IllegalArgumentException("Invalid HF14A scan payload")
        val uid = data.copyOfRange(offset, offset + uidLen)
        offset += uidLen
        val atqa = data.copyOfRange(offset, offset + 2)
        offset += 2
        val sak = data[offset++]
        val atsLen = data[offset++].toInt() and 0xFF
        if (offset + atsLen > data.size) throw IllegalArgumentException("Invalid ATS length")
        val ats = data.copyOfRange(offset, offset + atsLen)
        return ScanData(uid, atqa, sak, ats)
    }

    private fun detectCardType(sak: Byte): MifareCard.CardType = when (sak.toInt() and 0xFF) {
        0x09 -> MifareCard.CardType.MIFARE_MINI
        0x08 -> MifareCard.CardType.MIFARE_1K
        0x18 -> MifareCard.CardType.MIFARE_2K
        0x38 -> MifareCard.CardType.MIFARE_4K
        else -> MifareCard.CardType.MIFARE_1K
    }

    private fun sectorCount(type: MifareCard.CardType): Int = when (type) {
        MifareCard.CardType.MIFARE_MINI -> 5
        MifareCard.CardType.MIFARE_1K -> 16
        MifareCard.CardType.MIFARE_2K -> 32
        MifareCard.CardType.MIFARE_4K -> 40
        MifareCard.CardType.UNKNOWN -> 16
    }

    private fun blockIndexForSector(sector: Int): Int {
        return if (sector < 32) sector * 4 else 128 + (sector - 32) * 16
    }

    private suspend fun findSectorKey(
        block: Int,
        keys: List<ByteArray>
    ): Pair<Int, ByteArray>? {
        for (key in keys) {
            for (keyType in intArrayOf(ChameleonCommands.MfcKeyType.A, ChameleonCommands.MfcKeyType.B)) {
                val payload = byteArrayOf(keyType.toByte(), block.toByte(), *key)
                val response = try {
                    bleRepository.request(
                        ChameleonCommands.MF1_AUTH_ONE_KEY_BLOCK,
                        data = payload,
                        timeoutMs = 1500
                    )
                } catch (_: Exception) {
                    continue
                }
                if (response.status == ChameleonCommands.Status.HF_TAG_OK) {
                    return keyType to key
                }
            }
        }
        return null
    }

    private suspend fun readBlock(block: Int, keyType: Int, key: ByteArray): ByteArray? {
        val payload = byteArrayOf(keyType.toByte(), block.toByte(), *key)
        val response = try {
            bleRepository.request(
                ChameleonCommands.MF1_READ_ONE_BLOCK,
                data = payload,
                timeoutMs = 2000
            )
        } catch (_: Exception) {
            return null
        }
        if (response.status != ChameleonCommands.Status.HF_TAG_OK || response.data.size < 16) {
            return null
        }
        return response.data.copyOfRange(0, 16)
    }
}
