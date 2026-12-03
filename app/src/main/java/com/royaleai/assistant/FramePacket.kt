package com.royaleai.assistant

/**
 * Metadata and JPEG payload for one exported screen frame.
 * timestampElapsedMs uses Android's elapsed-realtime clock, not wall-clock time.
 */
internal class FramePacket(
    val sequence: Long,
    val timestampElapsedMs: Long,
    val width: Int,
    val height: Int,
    jpegBytes: ByteArray
) {
    private val payload = jpegBytes.copyOf()

    init {
        require(sequence > 0L) { "sequence must be positive" }
        require(timestampElapsedMs >= 0L) { "timestamp must not be negative" }
        require(width > 0 && height > 0) { "frame dimensions must be positive" }
        require(payload.isNotEmpty()) { "JPEG payload must not be empty" }
    }

    /** Returns a defensive copy so downstream consumers cannot mutate the stored frame. */
    fun jpegBytes(): ByteArray = payload.copyOf()
}
