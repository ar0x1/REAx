package com.freefall.android

import com.freefall.android.protocol.MediaFrameCodec
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class MediaFrameCodecTest {
    @Test
    fun roundTripScreenFrameMatchesBigEndianHeader() {
        val payload = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
        val encoded = MediaFrameCodec.encode(
            kind = MediaFrameCodec.KIND_SCREEN_FRAME,
            ts = 12.5,
            seq = 42L,
            payload = payload,
        )
        assertEquals(MediaFrameCodec.HEADER_BYTES + payload.size, encoded.size)
        assertEquals(1, encoded[0].toInt())
        // Big-endian uint32 seq=42 at offset 9..12
        assertEquals(0, encoded[9].toInt())
        assertEquals(0, encoded[10].toInt())
        assertEquals(0, encoded[11].toInt())
        assertEquals(42, encoded[12].toInt())

        val decoded = MediaFrameCodec.decode(encoded)
        assertEquals(MediaFrameCodec.KIND_SCREEN_FRAME, decoded.kind)
        assertEquals(12.5, decoded.ts, 0.0)
        assertEquals(42L, decoded.seq)
        assertArrayEquals(payload, decoded.payload)
    }

    @Test
    fun handlesLargeUnsignedSeq() {
        val bigSeq = 0xFFFF_FFF0L
        val encoded = MediaFrameCodec.encode(MediaFrameCodec.KIND_AUDIO_IN, 0.25, bigSeq, byteArrayOf(1, 2))
        val decoded = MediaFrameCodec.decode(encoded)
        assertEquals(bigSeq, decoded.seq)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsShortFrame() {
        MediaFrameCodec.decode(ByteArray(12))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsUnknownKind() {
        MediaFrameCodec.encode(99.toByte(), 0.0, 1L, ByteArray(0))
    }
}
