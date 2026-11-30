package com.royaleai.assistant

enum class ArenaSide { ENEMY, FRIENDLY }
enum class ArenaLane { LEFT, RIGHT }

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
     * Maps normalized detector boxes to the player's perspective:
     * top half = enemy, bottom half = friendly; left/right split at arena center.
     */
    fun map(detections: List<Detection>): List<TrackedArenaDetection> =
        detections.map { detection ->
            require(detection.centerX.isFinite() && detection.centerY.isFinite())
            TrackedArenaDetection(
                classId = detection.classId,
                confidence = detection.confidence,
                side = if (detection.centerY < 0.5f) ArenaSide.ENEMY else ArenaSide.FRIENDLY,
                lane = if (detection.centerX < 0.5f) ArenaLane.LEFT else ArenaLane.RIGHT,
                centerX = detection.centerX,
                centerY = detection.centerY
            )
        }
}
