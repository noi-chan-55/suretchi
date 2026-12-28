package io.github.surechigai.protocol

import io.github.surechigai.core.MeshConfig
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.DataFormatException
import java.util.zip.Deflater
import java.util.zip.Inflater

/**
 * Splits frames into GATT-sized packets and reassembles them.
 *
 * Packet layout:
 * ```
 * START packet:        [flags:1][payloadLength:4 BE][mtuHint:2 BE][data...]
 * continuation packet: [flags:1][data...]
 * status packet:       [flags:1]            (PENDING or EMPTY, server -> client only)
 * ```
 * `payloadLength` is the length of the (possibly deflated) payload. `mtuHint` tells the server
 * the ATT MTU the client negotiated, so responses can use the largest safe packet size even on
 * Android 5.0 where the server is not told about MTU changes.
 */
object Packets {
    const val FLAG_START = 0x01
    const val FLAG_END = 0x02
    const val FLAG_DEFLATE = 0x04
    const val FLAG_PENDING = 0x10
    const val FLAG_EMPTY = 0x20

    const val START_HEADER_SIZE = 7
    const val CONT_HEADER_SIZE = 1

    /** Max attribute value length allowed by the ATT spec. */
    const val MAX_ATTRIBUTE_SIZE = 512

    /** Payloads larger than this are deflated. */
    private const val DEFLATE_THRESHOLD = 256

    val PENDING: ByteArray = byteArrayOf(FLAG_PENDING.toByte())
    val EMPTY: ByteArray = byteArrayOf(FLAG_EMPTY.toByte())

    fun isPending(packet: ByteArray): Boolean = packet.size == 1 && (packet[0].toInt() and FLAG_PENDING) != 0
    fun isEmpty(packet: ByteArray): Boolean = packet.isEmpty() || (packet.size == 1 && (packet[0].toInt() and FLAG_EMPTY) != 0)

    /**
     * @param packetSize maximum size of one packet including its header (>= 8).
     * @param mtuHint MTU to advertise to the peer (client side), or 0.
     */
    fun encode(payload: ByteArray, packetSize: Int, mtuHint: Int = 0): List<ByteArray> {
        require(packetSize > START_HEADER_SIZE) { "packetSize too small: $packetSize" }
        val deflate = payload.size > DEFLATE_THRESHOLD
        val body = if (deflate) deflate(payload) else payload
        require(body.size <= MeshConfig.MAX_FRAME_BYTES) { "frame too large: ${body.size}" }

        val packets = ArrayList<ByteArray>()
        var offset = 0
        var first = true
        while (first || offset < body.size) {
            val header = if (first) START_HEADER_SIZE else CONT_HEADER_SIZE
            val take = minOf(packetSize - header, body.size - offset)
            val last = offset + take >= body.size
            var flags = 0
            if (first) flags = flags or FLAG_START
            if (last) flags = flags or FLAG_END
            if (deflate) flags = flags or FLAG_DEFLATE
            val packet = ByteArray(header + take)
            packet[0] = flags.toByte()
            if (first) {
                writeInt(packet, 1, body.size)
                packet[5] = ((mtuHint ushr 8) and 0xff).toByte()
                packet[6] = (mtuHint and 0xff).toByte()
            }
            System.arraycopy(body, offset, packet, header, take)
            packets += packet
            offset += take
            first = false
        }
        return packets
    }

    fun encodeFrame(frame: SyncFrame, packetSize: Int, mtuHint: Int = 0): List<ByteArray> =
        encode(WireJson.encodeToString(SyncFrame.serializer(), frame).toByteArray(StandardCharsets.UTF_8), packetSize, mtuHint)

    fun decodeFrame(payload: ByteArray): SyncFrame =
        WireJson.decodeFromString(SyncFrame.serializer(), String(payload, StandardCharsets.UTF_8))

    private fun writeInt(target: ByteArray, at: Int, value: Int) {
        target[at] = (value ushr 24).toByte()
        target[at + 1] = (value ushr 16).toByte()
        target[at + 2] = (value ushr 8).toByte()
        target[at + 3] = value.toByte()
    }

    internal fun readInt(source: ByteArray, at: Int): Int =
        ((source[at].toInt() and 0xff) shl 24) or
            ((source[at + 1].toInt() and 0xff) shl 16) or
            ((source[at + 2].toInt() and 0xff) shl 8) or
            (source[at + 3].toInt() and 0xff)

    private fun deflate(input: ByteArray): ByteArray {
        val deflater = Deflater(Deflater.BEST_COMPRESSION)
        try {
            deflater.setInput(input)
            deflater.finish()
            val out = ByteArrayOutputStream(input.size / 2 + 16)
            val buf = ByteArray(4096)
            while (!deflater.finished()) {
                val n = deflater.deflate(buf)
                out.write(buf, 0, n)
            }
            return out.toByteArray()
        } finally {
            deflater.end()
        }
    }

    internal fun inflate(input: ByteArray, maxSize: Int): ByteArray {
        val inflater = Inflater()
        try {
            inflater.setInput(input)
            val out = ByteArrayOutputStream(input.size * 3)
            val buf = ByteArray(4096)
            while (!inflater.finished()) {
                val n = inflater.inflate(buf)
                if (n == 0 && (inflater.needsInput() || inflater.needsDictionary())) {
                    throw FrameException("truncated deflate stream")
                }
                out.write(buf, 0, n)
                if (out.size() > maxSize) throw FrameException("inflated frame too large")
            }
            return out.toByteArray()
        } catch (e: DataFormatException) {
            throw FrameException("bad deflate stream", e)
        } finally {
            inflater.end()
        }
    }
}

class FrameException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Collects packets of one frame. Not thread-safe; guard externally. */
class FrameAssembler(private val maxFrameBytes: Int = MeshConfig.MAX_FRAME_BYTES) {

    sealed interface Result {
        data object Incomplete : Result
        class Complete(val payload: ByteArray, val mtuHint: Int) : Result
    }

    private var buffer: ByteArrayOutputStream? = null
    private var expected = 0
    private var deflated = false
    private var mtuHint = 0

    fun reset() {
        buffer = null
        expected = 0
        deflated = false
        mtuHint = 0
    }

    /** @throws FrameException on any protocol violation; the assembler is reset in that case. */
    fun accept(packet: ByteArray): Result {
        try {
            if (packet.isEmpty()) throw FrameException("empty packet")
            val flags = packet[0].toInt() and 0xff
            val start = (flags and Packets.FLAG_START) != 0
            val headerSize: Int
            if (start) {
                if (packet.size < Packets.START_HEADER_SIZE) throw FrameException("short start packet")
                expected = Packets.readInt(packet, 1)
                if (expected < 0 || expected > maxFrameBytes) throw FrameException("bad frame length $expected")
                mtuHint = ((packet[5].toInt() and 0xff) shl 8) or (packet[6].toInt() and 0xff)
                deflated = (flags and Packets.FLAG_DEFLATE) != 0
                buffer = ByteArrayOutputStream(minOf(expected, 64 * 1024))
                headerSize = Packets.START_HEADER_SIZE
            } else {
                if (buffer == null) throw FrameException("continuation without start")
                headerSize = Packets.CONT_HEADER_SIZE
            }
            val buf = buffer!!
            buf.write(packet, headerSize, packet.size - headerSize)
            if (buf.size() > expected) throw FrameException("frame longer than declared")
            if ((flags and Packets.FLAG_END) == 0) return Result.Incomplete
            if (buf.size() != expected) throw FrameException("frame shorter than declared")
            val raw = buf.toByteArray()
            val payload = if (deflated) Packets.inflate(raw, maxFrameBytes) else raw
            val hint = mtuHint
            reset()
            return Result.Complete(payload, hint)
        } catch (e: FrameException) {
            reset()
            throw e
        }
    }
}
