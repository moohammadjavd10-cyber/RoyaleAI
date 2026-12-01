package com.royaleai.assistant

enum class ArenaSide { ENEMY, FRIENDLY }
enum class ArenaLane { LEFT, RIGHT }

/**
 * Calibrated mapping boundaries, all expressed relative to the captured frame.
 * arena must be the manually calibrated playable-area rectangle, not the full screen.
 * Split positions are ratios within that rectangle.
 */
data class ArenaMappingCalibration(
    val arena: NormalizedArenaRect,
    val playerAtBottom: Boolean = true,
    val laneSplitX: Float = 0.5f,
    val sideSplitY: Float = 0.5f
) {
    init {
        require(laneSplitX.isFinite() && laneSplitX in 0f..1f)
        require(sideSplitY.isFinite() && sideSplitY in 0f..1f)
    }
}

data class TrackedArenaDetection(
    val classId: Int,
    val confidence: Float,
    val side: ArenaSide,
    val lane: ArenaLane,
    val centerX: Float,
    val centerY: Float
)

object ArenaDetectionMapper {
    /**
     * Maps frame-normalized boxes using an explicit arena calibration.
     * Detections whose centers fall outside the calibrated arena are ignored.
     */
    fun map(
        detections: List<Detection>,
        calibration: ArenaMappingCalibration
    ): List<TrackedArenaDetection> {
        val arena = calibration.arena
        val arenaWidth = arena.right - arena.left
        val arenaHeight = arena.bottom - arena.top
        return detections.mapNotNull { detection ->
            require(
                detection.centerX.isFinite() && detection.centerY.isFinite() &&
                    detection.confidence.isFinite() && detection.confidence in 0f..1f
            )
            val relativeX = (detection.centerX - arena.left) / arenaWidth
            val relativeY = (detection.centerY - arena.top) / arenaHeight
            if (relativeX !in 0f..1f || relativeY !in 0f..1f) return@mapNotNull null
            val screenTopIsEnemy = calibration.playerAtBottom
            val onScreenTop = relativeY < calibration.sideSplitY
            TrackedArenaDetection(
                classId = detection.classId,
                confidence = detection.confidence,
                side = if (onScreenTop == screenTopIsEnemy) ArenaSide.ENEMY else ArenaSide.FRIENDLY,
                lane = if (relativeX < calibration.laneSplitX) ArenaLane.LEFT else ArenaLane.RIGHT,
                centerX = relativeX,
                centerY = relativeY
            )
        }
    }
}
