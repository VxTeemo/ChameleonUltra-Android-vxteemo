package com.chameleonultra.android.domain.model

/**
 * Command IDs of the ChameleonUltra protocol (big-endian, 16-bit).
 *
 * Values match the official firmware / Python CLI (v2.3.0) plus the
 * 16-slot fork extensions 1044-1051 (polling, A+B reboot, polling skip mask).
 */
object ChameleonCommands {

    // === System Commands ===
    const val GET_APP_VERSION = 1000
    const val CHANGE_DEVICE_MODE = 1001
    const val GET_DEVICE_MODE = 1002
    const val SET_ACTIVE_SLOT = 1003
    const val SET_SLOT_TAG_TYPE = 1004
    const val SET_SLOT_DATA_DEFAULT = 1005
    const val SET_SLOT_ENABLE = 1006
    const val SET_SLOT_TAG_NICK = 1007
    const val GET_SLOT_TAG_NICK = 1008
    const val SLOT_DATA_CONFIG_SAVE = 1009
    const val ENTER_BOOTLOADER = 1010
    const val GET_DEVICE_CHIP_ID = 1011
    const val GET_DEVICE_ADDRESS = 1012
    const val SAVE_SETTINGS = 1013
    const val RESET_SETTINGS = 1014
    const val SET_ANIMATION_MODE = 1015
    const val GET_ANIMATION_MODE = 1016
    const val GET_GIT_VERSION = 1017
    const val GET_ACTIVE_SLOT = 1018
    const val GET_SLOT_INFO = 1019
    const val WIPE_FDS = 1020
    const val DELETE_SLOT_TAG_NICK = 1021
    const val GET_ENABLED_SLOTS = 1023
    const val DELETE_SLOT_SENSE_TYPE = 1024
    const val GET_BATTERY_INFO = 1025
    const val GET_BUTTON_PRESS_CONFIG = 1026
    const val SET_BUTTON_PRESS_CONFIG = 1027
    const val GET_LONG_BUTTON_PRESS_CONFIG = 1028
    const val SET_LONG_BUTTON_PRESS_CONFIG = 1029
    const val SET_BLE_PAIRING_KEY = 1030
    const val GET_BLE_PAIRING_KEY = 1031
    const val DELETE_ALL_BLE_BONDS = 1032
    const val GET_DEVICE_MODEL = 1033
    const val GET_DEVICE_SETTINGS = 1034
    const val GET_DEVICE_CAPABILITIES = 1035
    const val GET_BLE_PAIRING_ENABLE = 1036
    const val SET_BLE_PAIRING_ENABLE = 1037
    const val GET_ALL_SLOT_NICKS = 1038
    const val GET_SLEEP_TIMEOUT = 1039
    const val SET_SLEEP_TIMEOUT = 1040
    const val GET_LONG_PRESS_THRESHOLD = 1041
    const val SET_LONG_PRESS_THRESHOLD = 1042
    const val GET_BATTERY_INFO_EX = 1043

    // === Fork extension commands (ported to upstream v2.3.0) ===
    const val GET_POLLING_ENABLE = 1044
    const val SET_POLLING_ENABLE = 1045
    const val GET_POLLING_INTERVAL = 1046
    const val SET_POLLING_INTERVAL = 1047
    const val GET_AB_REBOOT_ENABLE = 1048
    const val SET_AB_REBOOT_ENABLE = 1049
    const val GET_SLOT_POLLING_SKIP = 1050
    const val SET_SLOT_POLLING_SKIP = 1051

    // === LF (125kHz) Commands ===
    const val EM410X_SCAN = 3000
    const val EM410X_WRITE_TO_T55XX = 3001
    const val EM410X_READ_EM410X = 3002
    const val EM410X_WRITE_EM410X = 3003
    const val EM410X_LOAD_EM410X = 3004
    const val EM410X_SAVE_EM410X = 3005
    const val EM410X_SET_EMU_ID = 5000
    const val EM410X_GET_EMU_ID = 5001

    // === HF (13.56MHz) Commands ===
    const val HF14A_SCAN = 2000
    const val HF14A_SCAN_KEEP = 2016
    const val MF1_DETECT_SUPPORT = 2001
    const val MF1_DETECT_PRNG = 2002
    const val MF1_STATIC_NESTED_ACQUIRE = 2003
    const val MF1_DARKSIDE_ACQUIRE = 2004
    const val MF1_DETECT_NT_DIST = 2005
    const val MF1_NESTED_ACQUIRE = 2006
    const val MF1_AUTH_ONE_KEY_BLOCK = 2007
    const val MF1_READ_ONE_BLOCK = 2008
    const val MF1_WRITE_ONE_BLOCK = 2009
    const val HF14A_RAW = 2010
    const val HF14A_SNIFF = 2020

    // === MIFARE Classic Emulation Commands ===
    const val MF1_WRITE_EMU_BLOCK_DATA = 4000
    const val HF14A_SET_ANTI_COLL_DATA = 4001
    const val MF1_SET_DETECTION_ENABLE = 4004
    const val MF1_GET_DETECTION_COUNT = 4005
    const val MF1_GET_DETECTION_LOG = 4006
    const val MF1_GET_DETECTION_ENABLE = 4007
    const val MF1_READ_EMU_BLOCK_DATA = 4008
    const val MF1_GET_EMULATOR_CONFIG = 4009

    // === Status Codes ===
    object Status {
        const val HF_TAG_OK = 0x00
        const val HF_TAG_NO = 0x01
        const val HF_ERR_STAT = 0x02
        const val HF_ERR_CRC = 0x03
        const val HF_COLLISION = 0x04
        const val HF_ERR_BCC = 0x05
        const val MF_ERR_AUTH = 0x06
        const val HF_ERR_PARITY = 0x07
        const val HF_ERR_ATS = 0x08

        const val LF_TAG_OK = 0x40
        const val LF_TAG_NO_FOUND = 0x41

        const val PAR_ERR = 0x60
        const val DEVICE_MODE_ERROR = 0x66
        const val INVALID_CMD = 0x67
        const val SUCCESS = 0x68
        const val NOT_IMPLEMENTED = 0x69
        const val FLASH_WRITE_FAIL = 0x70
        const val FLASH_READ_FAIL = 0x71
        const val INVALID_SLOT_TYPE = 0x72

        fun isSuccess(status: Int): Boolean = status == SUCCESS
    }

    // === Sense / Tag Type Constants ===
    object SenseType {
        const val LF = 1
        const val HF = 2
    }

    object TagType {
        const val UNDEFINED = 0
        const val MIFARE_MINI = 1000
        const val MIFARE_1024 = 1001
        const val MIFARE_2048 = 1002
        const val MIFARE_4096 = 1003
        const val EM410X = 100
        const val EM410X_32 = 102
        const val EM410X_64 = 103
        const val HIDPROX = 200
        const val IDTECK = 310
        const val NTAG_213 = 1100
        const val NTAG_215 = 1101
        const val NTAG_216 = 1102
        const val NTAG_210 = 1107
        const val NTAG_212 = 1108
        const val HF14A_4 = 3000
        const val SEOS = 3001

        fun displayName(type: Int): String = when (type) {
            UNDEFINED -> "无"
            MIFARE_MINI -> "MIFARE Mini"
            MIFARE_1024 -> "MIFARE 1K"
            MIFARE_2048 -> "MIFARE 2K"
            MIFARE_4096 -> "MIFARE 4K"
            1 -> "EM410X(旧)"
            2 -> "MIFARE Mini(旧)"
            3 -> "MIFARE 1K(旧)"
            4 -> "MIFARE 2K(旧)"
            5 -> "MIFARE 4K(旧)"
            6 -> "NTAG213(旧)"
            7 -> "NTAG215(旧)"
            8 -> "NTAG216(旧)"
            EM410X, EM410X_32, EM410X_64 -> "EM410X"
            104 -> "EM410X Electra"
            150 -> "PAC"
            170 -> "Viking"
            180 -> "Jablotron"
            HIDPROX -> "HID Prox"
            201 -> "ioProx"
            202 -> "Pyramid"
            IDTECK -> "IDTECK"
            NTAG_213 -> "NTAG213"
            NTAG_215 -> "NTAG215"
            NTAG_216 -> "NTAG216"
            1103 -> "MF0ICU1"
            1104 -> "MF0ICU2"
            1105 -> "MF0UL11"
            1106 -> "MF0UL21"
            NTAG_210 -> "NTAG210"
            NTAG_212 -> "NTAG212"
            HF14A_4 -> "ISO14443-4"
            SEOS -> "SEOS"
            else -> "Type $type"
        }
    }

    object ButtonType {
        const val A = 65  // 'A'
        const val B = 66  // 'B'

        fun displayName(button: Int): String = when (button) {
            A -> "A"
            B -> "B"
            else -> "?"
        }
    }

    object ButtonPressFunction {
        const val NONE = 0
        const val NEXT_SLOT = 1
        const val PREV_SLOT = 2
        const val CLONE = 3
        const val BATTERY = 4
        const val FIELD_GENERATOR = 5
        const val TOGGLE_POLLING = 6
        const val ENTER_DFU = 7

        val all = listOf(NONE, NEXT_SLOT, PREV_SLOT, CLONE, BATTERY, FIELD_GENERATOR, TOGGLE_POLLING, ENTER_DFU)

        fun displayName(function: Int): String = when (function) {
            NONE -> "无功能"
            NEXT_SLOT -> "下一张卡槽"
            PREV_SLOT -> "上一张卡槽"
            CLONE -> "读卡并模拟 UID"
            BATTERY -> "显示电量"
            FIELD_GENERATOR -> "切换 NFC 场发生器"
            TOGGLE_POLLING -> "切换自动轮询"
            ENTER_DFU -> "进入 DFU 模式"
            else -> "未知($function)"
        }
    }

    object MfcKeyType {
        const val A = 0x60
        const val B = 0x61
    }
}
