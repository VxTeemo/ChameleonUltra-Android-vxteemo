package com.chameleonultra.android.data.ble

import com.chameleonultra.android.domain.model.ChameleonFrame

/**
 * ChameleonUltra binary frame protocol.
 *
 * Frame layout (official netdata.h, no EOF byte):
 * [SOF: 0x11][LRC1][CMD: 2 BE][STATUS: 2 BE][LEN: 2 BE][LRC2][DATA: LEN][LRC3]
 * Total length = 10 + LEN (minimum 10 bytes).
 */
object ChameleonProtocol {
    const val SOF: Byte = 0x11
    const val LRC1: Byte = 0xEF.toByte()
    // SOF + LRC1 + CMD(2) + STATUS(2) + LEN(2) + LRC2 = 9 bytes
    const val PREAMBLE_SIZE = 9
    const val MIN_FRAME_SIZE = 10 // preamble + LRC3, plus LEN data bytes
    const val MAX_DATA_LENGTH = 4096

    fun buildFrame(cmd: Int, status: Int = 0, data: ByteArray = byteArrayOf()): ByteArray {
        require(data.size <= MAX_DATA_LENGTH) { "data too long: ${data.size}" }
        val len = data.size
        val frame = ByteArray(PREAMBLE_SIZE + len + 1)
        frame[0] = SOF
        frame[1] = LRC1
        frame[2] = ((cmd shr 8) and 0xFF).toByte()
        frame[3] = (cmd and 0xFF).toByte()
        frame[4] = ((status shr 8) and 0xFF).toByte()
        frame[5] = (status and 0xFF).toByte()
        frame[6] = ((len shr 8) and 0xFF).toByte()
        frame[7] = (len and 0xFF).toByte()
        frame[8] = calculateLrc(frame, 2, 8)
        data.copyInto(frame, 9)
        frame[9 + len] = calculateLrc(data)
        return frame
    }

    fun parseFrame(bytes: ByteArray): ChameleonFrame? = parseFrame(bytes, 0, bytes.size)

    fun parseFrame(buffer: ByteArray, offset: Int, length: Int): ChameleonFrame? {
        if (offset < 0 || length < MIN_FRAME_SIZE || offset + length > buffer.size) return null
        if (buffer[offset] != SOF || buffer[offset + 1] != LRC1) return null

        val cmd = ((buffer[offset + 2].toInt() and 0xFF) shl 8) or (buffer[offset + 3].toInt() and 0xFF)
        val status = ((buffer[offset + 4].toInt() and 0xFF) shl 8) or (buffer[offset + 5].toInt() and 0xFF)
        val len = ((buffer[offset + 6].toInt() and 0xFF) shl 8) or (buffer[offset + 7].toInt() and 0xFF)
        if (len > MAX_DATA_LENGTH) return null
        if (length != PREAMBLE_SIZE + len + 1) return null

        val lrc2 = buffer[offset + 8]
        val data = buffer.copyOfRange(offset + 9, offset + 9 + len)
        val lrc3 = buffer[offset + 9 + len]
        if (lrc2 != calculateLrc(buffer, offset + 2, offset + 8)) return null
        if (lrc3 != calculateLrc(data)) return null
        return ChameleonFrame(cmd, status, data)
    }

    /**
     * Find one complete frame in a stream buffer.
     *
     * @return frame + number of bytes to consume from the beginning of [buffer].
     *         When the frame is incomplete, returns (null, bytesToRemoveBeforeSof)
     *         (0 when the buffer already starts at SOF and needs more data).
     */
    fun findFrame(buffer: ByteArray): Pair<ChameleonFrame?, Int> {
        var search = 0
        while (search < buffer.size) {
            var sof = -1
            for (i in search until buffer.size) {
                if (buffer[i] == SOF) {
                    sof = i
                    break
                }
            }
            if (sof == -1) return null to buffer.size
            if (buffer[sof + 1] != LRC1) {
                search = sof + 1
                continue
            }
            if (buffer.size - sof < PREAMBLE_SIZE) return null to sof
            val len = ((buffer[sof + 6].toInt() and 0xFF) shl 8) or (buffer[sof + 7].toInt() and 0xFF)
            if (len > MAX_DATA_LENGTH) {
                search = sof + 1
                continue
            }
            val total = MIN_FRAME_SIZE + len
            if (buffer.size - sof < total) return null to sof
            val frame = parseFrame(buffer, sof, total)
            if (frame != null) return frame to (sof + total)
            search = sof + 1
        }
        return null to buffer.size
    }

    fun calculateLrc(data: ByteArray): Byte = calculateLrc(data, 0, data.size)

    fun calculateLrc(data: ByteArray, from: Int, toExclusive: Int): Byte {
        var sum = 0
        for (i in from until toExclusive) {
            sum = (sum + (data[i].toInt() and 0xFF)) and 0xFF
        }
        return ((-sum) and 0xFF).toByte()
    }

    fun bytesToHex(bytes: ByteArray): String = bytes.joinToString(" ") { "%02X".format(it) }
}
