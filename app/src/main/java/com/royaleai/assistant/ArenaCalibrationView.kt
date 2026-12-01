package com.royaleai.assistant

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Color
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.min

/** Touch editor for a normalized four-corner arena rectangle over a captured frame. */
class ArenaCalibrationView(context: Context, private val frame: Bitmap) : View(context) {
    private val imagePaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.YELLOW
        style = Paint.Style.STROKE
        strokeWidth = 4f * resources.displayMetrics.density
    }
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.YELLOW; style = Paint.Style.FILL }
    private val points = floatArrayOf(0.08f, 0.12f, 0.92f, 0.12f, 0.92f, 0.88f, 0.08f, 0.88f)
    private val density = resources.displayMetrics.density
    private var activeCorner = -1
    private var imageLeft = 0f
    private var imageTop = 0f
    private var imageWidth = 0f
    private var imageHeight = 0f

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (frame.isRecycled) return
        val scale = min(width.toFloat() / frame.width, height.toFloat() / frame.height)
        imageWidth = frame.width * scale
        imageHeight = frame.height * scale
        imageLeft = (width - imageWidth) / 2f
        imageTop = (height - imageHeight) / 2f
        canvas.drawBitmap(frame, null, android.graphics.RectF(imageLeft, imageTop, imageLeft + imageWidth, imageTop + imageHeight), imagePaint)
        val xs = FloatArray(4) { imageLeft + points[it * 2] * imageWidth }
        val ys = FloatArray(4) { imageTop + points[it * 2 + 1] * imageHeight }
        val path = android.graphics.Path().apply {
            moveTo(xs[0], ys[0]); lineTo(xs[1], ys[1]); lineTo(xs[2], ys[2]); lineTo(xs[3], ys[3]); close()
        }
        canvas.drawPath(path, linePaint)
        for (i in 0..3) canvas.drawCircle(xs[i], ys[i], 11f * density, handlePaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                if (imageWidth <= 0f || imageHeight <= 0f) return false
                var best = Float.MAX_VALUE
                for (i in 0..3) {
                    val dx = event.x - (imageLeft + points[i * 2] * imageWidth)
                    val dy = event.y - (imageTop + points[i * 2 + 1] * imageHeight)
                    val distance = dx * dx + dy * dy
                    if (distance < best) { best = distance; activeCorner = i }
                }
                if (best > (48f * density) * (48f * density)) activeCorner = -1
                return activeCorner >= 0
            }
            MotionEvent.ACTION_MOVE -> {
                if (activeCorner < 0) return false
                val x = ((event.x - imageLeft) / imageWidth).coerceIn(0f, 1f)
                val y = ((event.y - imageTop) / imageHeight).coerceIn(0f, 1f)
                val minGap = 0.04f
                val left = if (activeCorner == 0 || activeCorner == 3) min(points[2], points[4]) else points[0]
                val right = if (activeCorner == 1 || activeCorner == 2) maxOf(points[0], points[6]) else points[2]
                val top = if (activeCorner == 0 || activeCorner == 1) min(points[3], points[7]) else points[1]
                val bottom = if (activeCorner == 2 || activeCorner == 3) maxOf(points[1], points[5]) else points[5]
                points[activeCorner * 2] = when (activeCorner) {
                    0, 3 -> x.coerceAtMost(right - minGap)
                    else -> x.coerceAtLeast(left + minGap)
                }
                points[activeCorner * 2 + 1] = when (activeCorner) {
                    0, 1 -> y.coerceAtMost(bottom - minGap)
                    else -> y.coerceAtLeast(top + minGap)
                }
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val wasDragging = activeCorner >= 0
                activeCorner = -1
                return wasDragging
            }
        }
        return true
    }

    fun getSelection(): NormalizedArenaRect = NormalizedArenaRect(
        left = min(points[0], points[6]),
        top = min(points[1], points[3]),
        right = maxOf(points[2], points[4]),
        bottom = maxOf(points[5], points[7])
    )
}
