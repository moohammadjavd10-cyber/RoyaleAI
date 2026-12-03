package com.royaleai.assistant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
class DetectionPostProcessorTest {
 private fun box(classId:Int=1,confidence:Float=0.9f,left:Float=0.1f,top:Float=0.1f,right:Float=0.5f,bottom:Float=0.5f)=DetectionCandidate(classId,confidence,left,top,right,bottom)
 @Test fun suppressesOverlappingBoxesOfSameClass(){val r=DetectionPostProcessor.process(listOf(box(),box(confidence=0.8f,left=0.12f,top=0.12f,right=0.48f,bottom=0.48f)),0.1f,0.5f);assertEquals(1,r.size)}
 @Test fun keepsOverlappingBoxesOfDifferentClasses(){val r=DetectionPostProcessor.process(listOf(box(),box(classId=2,confidence=0.8f)),0.1f);assertEquals(2,r.size)}
 @Test fun removesMalformedAndLowConfidenceCandidates(){val r=DetectionPostProcessor.process(listOf(box(confidence=0.2f),box(left=-0.1f),box(left=0.7f,right=0.6f),box(confidence=Float.NaN),box(classId=-1)),0.5f);assertTrue(r.isEmpty())}
 @Test fun respectsMaximumDetectionCount(){val r=DetectionPostProcessor.process(listOf(box(),box(classId=2,confidence=0.8f),box(classId=3,confidence=0.7f)),0.1f,maxDetections=2);assertEquals(listOf(1,2),r.map{it.classId})}
 @Test fun exposesArenaRelativeCenter(){val r=DetectionPostProcessor.process(listOf(box()),0.1f);assertEquals(0.3f,r.single().centerX,0.0001f);assertEquals(0.3f,r.single().centerY,0.0001f)}
}