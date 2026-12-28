package io.github.surechigai.ble

import android.os.ParcelUuid
import java.util.UUID

/** GATT layout and advertisement format. Changing any of these breaks compatibility with older versions. */
object BleIds {
    /** Primary service; also advertised so scanners can filter on it. */
    val SERVICE: UUID = UUID.fromString("7d2c6a40-58b1-4f0e-9a63-5c1e0b5e2a01")

    /** Client writes request packets here (write with response). */
    val INBOX: UUID = UUID.fromString("7d2c6a40-58b1-4f0e-9a63-5c1e0b5e2a02")

    /** Client reads response packets from here. */
    val OUTBOX: UUID = UUID.fromString("7d2c6a40-58b1-4f0e-9a63-5c1e0b5e2a03")

    val SERVICE_PARCEL: ParcelUuid = ParcelUuid(SERVICE)

    /**
     * Service data carried in the scan response:
     * `[format:1][token:4][flags:1]`. Flags are reserved for the future short-text feature
     * (spec 3.1, e.g. "has long text"). Total advertisement stays well within 31 bytes.
     */
    const val SERVICE_DATA_FORMAT: Byte = 1
    const val SERVICE_DATA_SIZE = 6

    const val REQUEST_MTU = 517

    fun encodeServiceData(token: String): ByteArray {
        val out = ByteArray(SERVICE_DATA_SIZE)
        out[0] = SERVICE_DATA_FORMAT
        for (i in 0 until 4) {
            out[1 + i] = token.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
        out[5] = 0
        return out
    }

    /** Returns the peer token (8 hex chars) or null if the data is missing or unknown. */
    fun decodeToken(serviceData: ByteArray?): String? {
        if (serviceData == null || serviceData.size < 5 || serviceData[0] != SERVICE_DATA_FORMAT) return null
        val sb = StringBuilder(8)
        for (i in 1..4) {
            val v = serviceData[i].toInt() and 0xff
            sb.append(Character.forDigit(v ushr 4, 16)).append(Character.forDigit(v and 0x0f, 16))
        }
        return sb.toString()
    }
}
