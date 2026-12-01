package com.royaleai.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArenaDetectionMapperTest {
    private val arena = NormalizedArenaRect(0.1f, 0.2f, 0.9f, 0.8f)
    private fun detection(left: Float, top: Float, right: Float, bottom: Float) =
        Detection(7, 0.92f, left, top, right, bottom)

    @Test fun mapsEnemyLeftLaneInsideCalibratedArena() {
        val result = ArenaDetectionMapper.map(
            listOf(detection(0.18f, 0.26f, 0.34f, 0.38f)),
            ArenaMappingCalibration(arena)
        ).single()
        assertEquals(ArenaSide.ENEMY, result.side)
        assertEquals(ArenaLane.LEFT, result.lane)
    }

    @Test fun mapsFriendlyRightLaneInsideCalibratedArena() {
        val result = ArenaDetectionMapper.map(
            listOf(detection(0.66f, 0.62f, 0.82f, 0.74f)),
            ArenaMappingCalibration(arena)
        ).single()
        assertEquals(ArenaSide.FRIENDLY, result.side)
        assertEquals(ArenaLane.RIGHT, result.lane)
    }

    @Test fun flipsSidesWhenPlayerIsAtTop() {
        val result = ArenaDetectionMapper.map(
            listOf(detection(0.18f, 0.26f, 0.34f, 0.38f)),
            ArenaMappingCalibration(arena, playerAtBottom = false)
        ).single()
        assertEquals(ArenaSide.FRIENDLY, result.side)
    }

    @Test fun ignoresDetectionsOutsideCalibratedArena() {
        val result = ArenaDetectionMapper.map(
            listOf(detection(0.01f, 0.01f, 0.08f, 0.08f)),
            ArenaMappingCalibration(arena)
        )
        assertTrue(result.isEmpty())
    }

    @Test fun returnsCoordinatesRelativeToArena() {
        val result = ArenaDetectionMapper.map(
            listOf(detection(0.18f, 0.26f, 0.34f, 0.38f)),
            ArenaMappingCalibration(arena)
        ).single()
        assertEquals(0.325f, result.centerX, 0.0001f)
        assertEquals(0.3f, result.centerY, 0.0001f)
        assertEquals(7, result.classId)
        assertEquals(0.92f, result.confidence, 0.0001f)
    }
}
