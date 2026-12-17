package com.offlinecall.app

enum class MsgType(val id: Byte) {
    CALL_REQUEST(1),
    CALL_ACCEPTED(2),
    CALL_DECLINED(3),
    CALL_BUSY(4),
    CALL_ENDED(5),
    PING(6),
    PONG(7),
    AUDIO(8);

    companion object {
        fun fromId(id: Byte): MsgType? = entries.firstOrNull { it.id == id }
    }
}

object ControlFraming {

    fun encode(type: MsgType, payload: ByteArray = ByteArray(0)): ByteArray {
        val len = 1 + payload.size
        val out = ByteArray(4 + len)
        out[0] = ((len ushr 24) and 0xFF).toByte()
        out[1] = ((len ushr 16) and 0xFF).toByte()
        out[2] = ((len ushr 8) and 0xFF).toByte()
        out[3] = (len and 0xFF).toByte()
        out[4] = type.id
        if (payload.isNotEmpty()) System.arraycopy(payload, 0, out, 5, payload.size)
        return out
    }

    fun readLength(header: ByteArray): Int {
        return ((header[0].toInt() and 0xFF) shl 24) or
                ((header[1].toInt() and 0xFF) shl 16) or
                ((header[2].toInt() and 0xFF) shl 8) or
                (header[3].toInt() and 0xFF)
    }
}
