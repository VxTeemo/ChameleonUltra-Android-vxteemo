package com.chameleonultra.android.data.ble

import com.chameleonultra.android.domain.model.ChameleonCommands
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChameleonProtocolTest {

    @Test
    fun testBuildFrame() {
        val frame = ChameleonProtocol.buildFrame(ChameleonCommands.GET_APP_VERSION, 0x0000)

        // No EOF: 9-byte preamble + LRC3 = 10 bytes
        assertEquals(10, frame.size)
        assertEquals(ChameleonProtocol.SOF, frame[0])
        assertEquals(ChameleonProtocol.LRC1, frame[1])
        assertEquals(0x03.toByte(), frame[2])
        assertEquals(0xE8.toByte(), frame[3]) // 1000 = 0x03E8
        assertEquals(0x00.toByte(), frame[4])
        assertEquals(0x00.toByte(), frame[5])
        assertEquals(0x00.toByte(), frame[6])
        assertEquals(0x00.toByte(), frame[7])
        assertEquals(ChameleonProtocol.calculateLrc(frame, 2, 8), frame[8])
        assertEquals(ChameleonProtocol.calculateLrc(byteArrayOf()), frame[9])
    }

    @Test
    fun testBuildFrameWithData() {
        val data = byteArrayOf(0x01, 0x02, 0x03, 0x04)
        val frame = ChameleonProtocol.buildFrame(2000, 0x0000, data)

        assertEquals(14, frame.size)
        assertEquals(0x00.toByte(), frame[6])
        assertEquals(0x04.toByte(), frame[7])
        assertTrue(frame.slice(9..12).toByteArray().contentEquals(data))
        assertEquals(ChameleonProtocol.calculateLrc(data), frame[13])
    }

    @Test
    fun testParseFrame() {
        val data = byteArrayOf(0xAB.toByte(), 0xCD.toByte())
        val frame = ChameleonProtocol.buildFrame(1001, 0x0000, data)

        val parsed = ChameleonProtocol.parseFrame(frame)

        assertNotNull(parsed)
        assertEquals(1001, parsed!!.command)
        assertEquals(0x0000, parsed.status)
        assertTrue(parsed.data.contentEquals(data))
    }

    @Test
    fun testParseFrameWithOffset() {
        val data = byteArrayOf(0x01, 0x02)
        val frame = ChameleonProtocol.buildFrame(2000, 0x0000, data)
        val buffer = ByteArray(5) + frame + ByteArray(3)

        val parsed = ChameleonProtocol.parseFrame(buffer, 5, frame.size)

        assertNotNull(parsed)
        assertEquals(2000, parsed!!.command)
    }

    @Test
    fun testInvalidFrame() {
        val invalidFrame = byteArrayOf(0x00, 0x01, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00)
        val parsed = ChameleonProtocol.parseFrame(invalidFrame)
        assertNull(parsed)
    }

    @Test
    fun testInvalidLrc() {
        val frame = ChameleonProtocol.buildFrame(1000, 0x0000)
        frame[8] = 0xFF.toByte()
        val parsed = ChameleonProtocol.parseFrame(frame)
        assertNull(parsed)
    }

    @Test
    fun testFindFrame() {
        val frame = ChameleonProtocol.buildFrame(1000, 0x0000)
        val buffer = ByteArray(2) + frame + ByteArray(3)

        val (found, consumed) = ChameleonProtocol.findFrame(buffer)

        assertNotNull(found)
        assertEquals(1000, found!!.command)
        assertEquals(2 + frame.size, consumed)
    }

    @Test
    fun testFindFrameWithGarbage() {
        val frame = ChameleonProtocol.buildFrame(1000, 0x0000, byteArrayOf(0x01))
        val garbage = byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 0xFD.toByte())
        val buffer = garbage + frame

        val (found, consumed) = ChameleonProtocol.findFrame(buffer)

        assertNotNull(found)
        assertEquals(1000, found!!.command)
        assertTrue(found.data.contentEquals(byteArrayOf(0x01)))
        assertEquals(garbage.size + frame.size, consumed)
    }

    @Test
    fun testFindFrameIncomplete() {
        val frame = ChameleonProtocol.buildFrame(1000, 0x0000, byteArrayOf(0x01, 0x02, 0x03))
        val partial = frame.copyOfRange(0, 6)

        val (found, consumed) = ChameleonProtocol.findFrame(partial)

        assertNull(found)
        assertEquals(0, consumed)
    }

    @Test
    fun testLrcCalculation() {
        val data = byteArrayOf(0x01, 0x02, 0x03)
        val lrc = ChameleonProtocol.calculateLrc(data)
        assertEquals(0xFA.toByte(), lrc)

        val sum = (0x01 + 0x02 + 0x03 + (lrc.toInt() and 0xFF)) and 0xFF
        assertEquals(0x00, sum)
    }

    @Test
    fun testBytesToHex() {
        val bytes = byteArrayOf(0x01, 0xAB.toByte(), 0xCD.toByte(), 0xFF.toByte())
        val hex = ChameleonProtocol.bytesToHex(bytes)
        assertEquals("01 AB CD FF", hex)
    }

    @Test
    fun testForkCommandIds() {
        assertEquals(1041, ChameleonCommands.GET_LONG_PRESS_THRESHOLD)
        assertEquals(1042, ChameleonCommands.SET_LONG_PRESS_THRESHOLD)
        assertEquals(1043, ChameleonCommands.GET_BATTERY_INFO_EX)
        assertEquals(1044, ChameleonCommands.GET_POLLING_ENABLE)
        assertEquals(1045, ChameleonCommands.SET_POLLING_ENABLE)
        assertEquals(1046, ChameleonCommands.GET_POLLING_INTERVAL)
        assertEquals(1047, ChameleonCommands.SET_POLLING_INTERVAL)
        assertEquals(1048, ChameleonCommands.GET_AB_REBOOT_ENABLE)
        assertEquals(1049, ChameleonCommands.SET_AB_REBOOT_ENABLE)
        assertEquals(1050, ChameleonCommands.GET_SLOT_POLLING_SKIP)
        assertEquals(1051, ChameleonCommands.SET_SLOT_POLLING_SKIP)
        assertEquals(1003, ChameleonCommands.SET_ACTIVE_SLOT)
        assertEquals(1019, ChameleonCommands.GET_SLOT_INFO)
    }
}
