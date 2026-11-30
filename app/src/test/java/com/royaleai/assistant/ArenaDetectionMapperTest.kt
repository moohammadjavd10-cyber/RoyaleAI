package com.royaleai.assistant

import org.junit.Assert.assertEquals
import org.junit.Test

class ArenaDetectionMapperTest {
    private fun detection(left: Float, top: Float, right: Float, bottom: Float) =
        Detection(7, 0.92f, left, top, right, bottom)

    @Test fun mapsEnemyLeftLane() {
        val result = ArenaDetectionMapper.map(listOf(detection(0.1f, 0.1f, 0.3f, 0.3f))).single()
        assertEquals(ArenaSide.ENEMY, result.side)
        assertEquals(ArenaLane.LEFT, result.lane)
    }

    @Test fun mapsFriendlyRightLane() {
        val result = ArenaDetectionMapper.map(listOf(detection(0.7f, 0.7f, 0.9f, 0.9f))).single()
        assertEquals(ArenaSide.FRIENDLY, result.side)
        assertEquals(ArenaLane.RIGHT, result.lane)
    }

    @Test fun preservesClassAndConfidence() {
        val result = ArenaDetectionMapper.map(listOf(detection(0.1f, 0.1f, 0.3f, 0.3f))).single()
        assertEquals(7, result.classId)
        assertEquals(0.92f, result.confidence, 0.0001f)
    }
}
