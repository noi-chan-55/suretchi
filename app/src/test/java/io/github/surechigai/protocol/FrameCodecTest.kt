package io.github.surechigai.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import kotlin.random.Random

class FrameCodecTest {

    private fun roundTrip(payload: ByteArray, packetSize: Int, mtuHint: Int = 0): FrameAssembler.Result.Complete {
        val packets = Packets.encode(payload, packetSize, mtuHint)
        packets.forEach { assertTrue("packet exceeds size", it.size <= packetSize) }
        val assembler = FrameAssembler()
        var result: FrameAssembler.Result = FrameAssembler.Result.Incomplete
        packets.forEachIndexed { i, p ->
            result = assembler.accept(p)
            if (i < packets.lastIndex) assertEquals(FrameAssembler.Result.Incomplete, result)
        }
        return result as FrameAssembler.Result.Complete
    }

    @Test
    fun smallPayloadFitsInOnePacket() {
        val payload = "hello".toByteArray()
        assertEquals(1, Packets.encode(payload, 20).size)
        assertArrayEquals(payload, roundTrip(payload, 20).payload)
    }

    @Test
    fun emptyPayloadRoundTrips() {
        assertArrayEquals(ByteArray(0), roundTrip(ByteArray(0), 20).payload)
    }

    @Test
    fun largePayloadIsSplitAndDeflated() {
        // Repetitive JSON-like content compresses well.
        val payload = buildString { repeat(2000) { append("{\"id\":\"$it\"},") } }.toByteArray()
        for (size in listOf(20, 182, 512)) {
            val result = roundTrip(payload, size, mtuHint = size + 3)
            assertArrayEquals(payload, result.payload)
            assertEquals(size + 3, result.mtuHint)
        }
        assertTrue(Packets.encode(payload, 512).sumOf { it.size } < payload.size)
    }

    @Test
    fun randomPayloadRoundTrips() {
        val payload = Random(42).nextBytes(10_000)
        assertArrayEquals(payload, roundTrip(payload, 23 - 3).payload)
    }

    @Test
    fun frameJsonRoundTrips() {
        val frame = SyncFrame(
            t = SyncFrame.PUSH,
            messages = listOf(
                WireMessage(
                    id = "0f8fad5b-d9cb-469f-a165-70867728950e",
                    type = 0,
                    authorId = "0123456789abcdef",
                    nick = "テスト",
                    body = "こんにちは 👋",
                    createdAt = 1_700_000_000,
                    hops = 3,
                ),
            ),
        )
        val packets = Packets.encodeFrame(frame, 100)
        val assembler = FrameAssembler()
        val complete = packets.map { assembler.accept(it) }.last() as FrameAssembler.Result.Complete
        assertEquals(frame, Packets.decodeFrame(complete.payload))
    }

    @Test
    fun unknownJsonFieldsAreIgnored() {
        val json = """{"t":"hello_ok","ver":1,"future":"x","ids":["a"]}"""
        val frame = Packets.decodeFrame(json.toByteArray())
        assertEquals(SyncFrame.HELLO_OK, frame.t)
        assertEquals(listOf("a"), frame.ids)
    }

    @Test
    fun continuationWithoutStartIsRejected() {
        val packets = Packets.encode(ByteArray(100) { it.toByte() }, 20)
        expectFailure { FrameAssembler().accept(packets[1]) }
    }

    @Test
    fun declaredLengthMismatchIsRejected() {
        val packets = Packets.encode(ByteArray(100) { it.toByte() }, 20).toMutableList()
        packets.removeAt(2)
        val assembler = FrameAssembler()
        expectFailure { packets.forEach { assembler.accept(it) } }
    }

    @Test
    fun oversizedFrameIsRejected() {
        val start = ByteArray(Packets.START_HEADER_SIZE)
        start[0] = Packets.FLAG_START.toByte()
        start[1] = 0x7f // ~2 GB
        expectFailure { FrameAssembler(maxFrameBytes = 1024).accept(start) }
    }

    @Test
    fun assemblerRecoversAfterError() {
        val assembler = FrameAssembler()
        val packets = Packets.encode(ByteArray(100) { it.toByte() }, 20)
        expectFailure { assembler.accept(packets[1]) }
        val result = packets.map { assembler.accept(it) }.last()
        assertTrue(result is FrameAssembler.Result.Complete)
    }

    @Test
    fun statusPacketsAreRecognised() {
        assertTrue(Packets.isPending(Packets.PENDING))
        assertTrue(Packets.isEmpty(Packets.EMPTY))
        assertTrue(Packets.isEmpty(ByteArray(0)))
    }

    private fun expectFailure(block: () -> Unit) {
        try {
            block()
            fail("expected FrameException")
        } catch (_: FrameException) {
        }
    }
}
