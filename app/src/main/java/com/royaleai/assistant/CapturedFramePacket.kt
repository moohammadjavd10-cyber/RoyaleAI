package com.royaleai.assistant

/** Metadata for one exported screen frame; timestamp uses elapsedRealtime's monotonic clock. */
internal data class CapturedFrameMetadata(
    val sequence: Long,
    val capturedAtElapsedRealtimeMs: Long,
    val width: Int,
    val height: Int
) {
    init {
        require(sequence > 0L) { "Frame sequence must be positive" }
        require(capturedAtElapsedRealtimeMs > 0L) { "Frame timestamp must be positive" }
        require(width > 0 && height > 0) { "Frame dimensions must be positive" }
    }
}

/** Keeps compressed pixels and their capture metadata together in the latest-frame mailbox. */
internal data class CapturedFramePacket(
    val jpeg: ByteArray,
    val metadata: CapturedFrameMetadata
) {
    init {
        require(jpeg.isNotEmpty()) { "Frame JPEG must not be empty" }
    }
}
