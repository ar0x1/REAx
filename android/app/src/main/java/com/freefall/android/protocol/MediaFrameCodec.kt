package com.freefall.android.protocol

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Codec for Freefall binary media frames (`x-media` in protocol v1).
 *
 * Header format: struct `>BdI` (13 bytes, big-endian):
 * - kind: uint8  (1 = screen_frame JPEG, 2 = audio_in PCM16 24kHz mono, 3 = voice_out PCM16 24kHz mono)
 * - ts:   float64 (seconds on session clock)
 * - seq:  uint32  (monotonic unsigned sequence number)
 *
 * PCM16 audio samples inside payload remain little-endian per protocol spec.
 */
object MediaFrameCodec {
    const val HEADER_BYTES = 13
    const val AUDIO_SAMPLE_RATE_HZ = 24_000
    const val AUDIO_CHANNELS = 1

    const val KIND_SCREEN_FRAME: Byte = 1
    const val KIND_AUDIO_IN: Byte = 2
    const val KIND_VOICE_OUT: Byte = 3

    data class MediaFrame(
        val kind: Byte,
        val ts: Double,
        val seq: Long,
        val payload: ByteArray,
    ) {
        init {
            require(kind == KIND_SCREEN_FRAME || kind == KIND_AUDIO_IN || kind == KIND_VOICE_OUT) {
                "Unknown media frame kind: $kind"
            }
            require(seq in 0L..0xFFFF_FFFFL) {
                "Sequence number out of uint32 range: $seq"
            }
        }

        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is MediaFrame) return false
            return kind == other.kind &&
                ts == other.ts &&
                seq == other.seq &&
                payload.contentEquals(other.payload)
        }

        override fun hashCode(): Int {
            var result = kind.toInt()
            result = 31 * result + ts.hashCode()
            result = 31 * result + seq.hashCode()
            result = 31 * result + payload.contentHashCode()
            return result
        }
    }

    fun encode(kind: Byte, ts: Double, seq: Long, payload: ByteArray): ByteArray {
        require(kind == KIND_SCREEN_FRAME || kind == KIND_AUDIO_IN || kind == KIND_VOICE_OUT) {
            "Unknown media frame kind: $kind"
        }
        require(seq in 0L..0xFFFF_FFFFL) {
            "Sequence number out of uint32 range: $seq"
        }
        val buffer = ByteBuffer.allocate(HEADER_BYTES + payload.size).order(ByteOrder.BIG_ENDIAN)
        buffer.put(kind)
        buffer.putDouble(ts)
        buffer.putInt((seq and 0xFFFF_FFFFL).toInt())
        buffer.put(payload)
        return buffer.array()
    }

    fun decode(bytes: ByteArray): MediaFrame {
        require(bytes.size >= HEADER_BYTES) {
            "Media frame too short: ${bytes.size} < $HEADER_BYTES"
        }
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        val kind = buffer.get()
        val ts = buffer.getDouble()
        val seq = buffer.getInt().toLong() and 0xFFFF_FFFFL
        val payload = ByteArray(bytes.size - HEADER_BYTES)
        buffer.get(payload)
        return MediaFrame(kind = kind, ts = ts, seq = seq, payload = payload)
    }
}
