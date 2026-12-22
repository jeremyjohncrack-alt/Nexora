package com.nexora.transport.ble

/**
 * Data carried in the BLE scan response: [version][8-byte ID][UTF-8 name].
 * Max 27 bytes, which fills one legacy manufacturer-data field.
 * It is broadcast in clear text and is not authenticated.
 */
data class PeerPayload(val deviceId: String, val name: String) {
    fun encode(): ByteArray {
        require(deviceId.length == ID_BYTES * 2) { "Device ID must be 16 hex characters" }
        val id = ByteArray(ID_BYTES) { deviceId.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        return byteArrayOf(VERSION) + id + truncate(name).encodeToByteArray()
    }

    companion object {
        private const val VERSION: Byte = 1
        private const val ID_BYTES = 8
        const val MAX_NAME_BYTES = 18

        /** Trims to the byte limit without splitting a character or emoji. */
        fun truncate(name: String): String {
            var end = name.length
            while (name.substring(0, end).encodeToByteArray().size > MAX_NAME_BYTES) {
                end = name.offsetByCodePoints(end, -1)
            }
            return name.substring(0, end)
        }

        fun decode(bytes: ByteArray): PeerPayload? {
            if (bytes.size !in (1 + ID_BYTES)..(1 + ID_BYTES + MAX_NAME_BYTES)) return null
            if (bytes[0] != VERSION) return null
            val id = bytes.copyOfRange(1, 1 + ID_BYTES).joinToString("") { "%02x".format(it) }
            val name = bytes.copyOfRange(1 + ID_BYTES, bytes.size).decodeToString()
            return PeerPayload(id, name)
        }
    }
}
