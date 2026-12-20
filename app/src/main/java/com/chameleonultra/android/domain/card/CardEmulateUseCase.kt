package com.chameleonultra.android.domain.card

import com.chameleonultra.android.domain.model.ChameleonCommands
import com.chameleonultra.android.domain.model.ChameleonFrame
import com.chameleonultra.android.domain.usecase.BleRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import java.io.IOException
import javax.inject.Inject

/**
 * Emulate a MIFARE Classic card in a ChameleonUltra slot (1-16).
 *
 * Uses official v2.3.0 commands:
 * CHANGE_DEVICE_MODE -> SET_ACTIVE_SLOT -> SET_SLOT_TAG_TYPE ->
 * HF14A_SET_ANTI_COLL_DATA -> MF1_WRITE_EMU_BLOCK_DATA -> SET_SLOT_ENABLE.
 */
class CardEmulateUseCase @Inject constructor(
    private val bleRepository: BleRepository
) {

    sealed class Progress {
        data class SelectingSlot(val slot: Int) : Progress()
        data object SettingTagType : Progress()
        data class LoadingData(val block: Int, val total: Int) : Progress()
        data object EnablingEmulation : Progress()
        data class Success(val slot: Int) : Progress()
        data class Error(val message: String) : Progress()
    }

    /**
     * @param slot User-facing slot number (1-16), converted to 0-based on the wire.
     */
    fun execute(card: MifareCard, slot: Int): Flow<Progress> = flow {
        try {
            require(slot in 1..16) { "slot must be 1-16" }
            val slotIndex = slot - 1

            // Step 1: Ensure emulator (tag) mode and select the target slot.
            emit(Progress.SelectingSlot(slot))
            bleRepository.request(
                ChameleonCommands.CHANGE_DEVICE_MODE,
                data = byteArrayOf(0x00)
            )
            checkSuccess(
                bleRepository.request(
                    ChameleonCommands.SET_ACTIVE_SLOT,
                    data = byteArrayOf(slotIndex.toByte())
                ),
                "SET_ACTIVE_SLOT"
            )

            // Step 2: Set tag type (MIFARE Classic family).
            emit(Progress.SettingTagType)
            val tagType = when (card.type) {
                MifareCard.CardType.MIFARE_1K -> ChameleonCommands.TagType.MIFARE_1024
                MifareCard.CardType.MIFARE_2K -> ChameleonCommands.TagType.MIFARE_2048
                MifareCard.CardType.MIFARE_4K -> ChameleonCommands.TagType.MIFARE_4096
                MifareCard.CardType.MIFARE_MINI -> ChameleonCommands.TagType.MIFARE_MINI
                MifareCard.CardType.UNKNOWN -> ChameleonCommands.TagType.MIFARE_1024
            }
            checkSuccess(
                bleRepository.request(
                    ChameleonCommands.SET_SLOT_TAG_TYPE,
                    data = byteArrayOf(
                        slotIndex.toByte(),
                        ((tagType shr 8) and 0xFF).toByte(),
                        (tagType and 0xFF).toByte()
                    )
                ),
                "SET_SLOT_TAG_TYPE"
            )

            // Step 3: Set anticollision data (UID/ATQA/SAK/ATS).
            val atqa = card.atqa.copyOf(2)
            val antiCollisionData = buildList {
                add(card.uid.size.toByte())
                addAll(card.uid.toList())
                add(atqa[0])
                add(atqa[1])
                add(card.sak)
                add(0) // ATS length = 0 for MIFARE Classic
            }.toByteArray()
            checkSuccess(
                bleRepository.request(
                    ChameleonCommands.HF14A_SET_ANTI_COLL_DATA,
                    data = antiCollisionData
                ),
                "HF14A_SET_ANTI_COLL_DATA"
            )

            // Step 4: Load emulator block data sequentially (16 bytes per block).
            val blocks = mutableListOf<ByteArray>()
            card.sectors.forEach { sector ->
                sector.blocks.forEach { block ->
                    blocks.add(block.data.copyOf(16))
                }
            }
            var blockStart = 0
            blocks.chunked(16).forEach { chunk ->
                emit(Progress.LoadingData(blockStart, blocks.size))
                val payload = ByteArray(1 + chunk.size * 16)
                payload[0] = blockStart.toByte()
                chunk.forEachIndexed { index, block ->
                    block.copyInto(payload, 1 + index * 16, 0, 16)
                }
                checkSuccess(
                    bleRepository.request(
                        ChameleonCommands.MF1_WRITE_EMU_BLOCK_DATA,
                        data = payload,
                        timeoutMs = 5000
                    ),
                    "MF1_WRITE_EMU_BLOCK_DATA"
                )
                blockStart += chunk.size
            }

            // Step 5: Enable HF emulation for the active slot.
            emit(Progress.EnablingEmulation)
            checkSuccess(
                bleRepository.request(
                    ChameleonCommands.SET_SLOT_ENABLE,
                    data = byteArrayOf(
                        slotIndex.toByte(),
                        ChameleonCommands.SenseType.HF.toByte(),
                        0x01
                    )
                ),
                "SET_SLOT_ENABLE"
            )

            emit(Progress.Success(slot))
        } catch (e: Exception) {
            emit(Progress.Error("Emulation setup failed: ${e.message}"))
        }
    }

    /**
     * Stop HF/LF emulation for the selected slot (1-16).
     */
    suspend fun stopEmulation(slot: Int) {
        val slotIndex = (slot.coerceIn(1, 16) - 1).toByte()
        try {
            bleRepository.request(
                ChameleonCommands.SET_SLOT_ENABLE,
                data = byteArrayOf(slotIndex, ChameleonCommands.SenseType.HF.toByte(), 0x00)
            )
        } catch (_: Exception) {
            // Best effort: the slot may not have HF configured.
        }
        try {
            bleRepository.request(
                ChameleonCommands.SET_SLOT_ENABLE,
                data = byteArrayOf(slotIndex, ChameleonCommands.SenseType.LF.toByte(), 0x00)
            )
        } catch (_: Exception) {
            // Best effort: the slot may not have LF configured.
        }
    }

    private fun checkSuccess(frame: ChameleonFrame, name: String) {
        if (frame.status != ChameleonCommands.Status.SUCCESS) {
            throw IOException("$name failed: status=0x${frame.status.toString(16)}")
        }
    }
}
