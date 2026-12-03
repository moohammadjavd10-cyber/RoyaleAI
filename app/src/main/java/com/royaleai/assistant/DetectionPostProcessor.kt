package com.royaleai.assistant

data class DetectionCandidate(val classId:Int,val confidence:Float,val left:Float,val top:Float,val right:Float,val bottom:Float)
data class Detection(val classId:Int,val confidence:Float,val left:Float,val top:Float,val right:Float,val bottom:Float) {
    val centerX get()=(left+right)/2f
    val centerY get()=(top+bottom)/2f
    val width get()=right-left
    val height get()=bottom-top
}
object DetectionPostProcessor {
    fun process(candidates:Iterable<DetectionCandidate>,confidenceThreshold:Float=0.45f,iouThreshold:Float=0.50f,maxDetections:Int=40):List<Detection> {
        require(confidenceThreshold in 0f..1f); require(iouThreshold in 0f..1f); require(maxDetections>=0)
        if(maxDetections==0)return emptyList()
        val ordered=candidates.asSequence()
            .filter{it.classId>=0&&it.confidence.isFinite()&&it.confidence in confidenceThreshold..1f}
            .filter{it.left.isFinite()&&it.top.isFinite()&&it.right.isFinite()&&it.bottom.isFinite()&&it.left>=0f&&it.top>=0f&&it.right<=1f&&it.bottom<=1f&&it.right>it.left&&it.bottom>it.top}
            .map{Detection(it.classId,it.confidence,it.left,it.top,it.right,it.bottom)}.sortedByDescending{it.confidence}.toList()
        val kept=ArrayList<Detection>(minOf(ordered.size,maxDetections))
        for(c in ordered){if(kept.size>=maxDetections)break;if(kept.none{it.classId==c.classId&&iou(it,c)>iouThreshold})kept+=c}
        return kept
    }
    private fun iou(a:Detection,b:Detection):Float {
        val w=(minOf(a.right,b.right)-maxOf(a.left,b.left)).coerceAtLeast(0f)
        val h=(minOf(a.bottom,b.bottom)-maxOf(a.top,b.top)).coerceAtLeast(0f)
        val intersection=w*h; val union=a.width*a.height+b.width*b.height-intersection
        return if(union>0f)intersection/union else 0f
    }
}