package com.royaleai.assistant

import kotlin.math.ceil
import kotlin.math.floor

/** A manually validated arena rectangle, normalized to the full captured frame. */
data class NormalizedArenaRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    init {
        require(left.isFinite() && top.isFinite() && right.isFinite() && bottom.isFinite()) {
            "Arena bounds must be finite"
        }
        require(left >= 0f && top >= 0f && right <= 1f && bottom <= 1f) {
            "Arena bounds must be inside the normalized frame"
        }
        require(left < right && top < bottom) { "Arena rectangle must have positive area" }
    }
}

/** Integer pixel crop using right/bottom-exclusive coordinates. */
data class PixelCropRect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    init {
        require(left >= 0 && top >= 0) { "Crop origin must not be negative" }
        require(left < right && top < bottom) { "Pixel crop must have positive area" }
    }
    val width: Int get() = right - left
    val height: Int get() = bottom - top
}

/** Normalized LTRB box. Coordinates are not silently clamped. */
data class NormalizedBox(val left: Float, val top: Float, val right: Float, val bottom: Float)

/**
 * Geometry-only arena crop and coordinate transform.
 *
 * The rectangle must come from device/gameplay calibration; this class deliberately
 * provides no guessed default bounds.
 */
object ArenaCropGeometry {
    fun toPixelRect(arena: NormalizedArenaRect, frameWidth: Int, frameHeight: Int): PixelCropRect {
        require(frameWidth > 0 && frameHeight > 0) { "Frame dimensions must be positive" }
        val left = floor(arena.left * frameWidth).toInt().coerceIn(0, frameWidth)
        val top = floor(arena.top * frameHeight).toInt().coerceIn(0, frameHeight)
        val right = ceil(arena.right * frameWidth).toInt().coerceIn(0, frameWidth)
        val bottom = ceil(arena.bottom * frameHeight).toInt().coerceIn(0, frameHeight)
        require(left < right && top < bottom) { "Arena crop is empty at this frame size" }
        return PixelCropRect(left, top, right, bottom)
    }

    /**
     * Maps a detector box through the exact integer crop used for Bitmap.createBitmap.
     * This avoids small coordinate drift caused by outward pixel rounding.
     */
    fun toFrameBox(
        box: NormalizedBox,
        crop: PixelCropRect,
        frameWidth: Int,
        frameHeight: Int
    ): NormalizedBox {
        require(frameWidth > 0 && frameHeight > 0) { "Frame dimensions must be positive" }
        require(crop.right <= frameWidth && crop.bottom <= frameHeight) { "Crop exceeds frame bounds" }
        require(box.left.isFinite() && box.top.isFinite() && box.right.isFinite() && box.bottom.isFinite())
        require(box.left >= 0f && box.top >= 0f && box.right <= 1f && box.bottom <= 1f)
        require(box.left <= box.right && box.top <= box.bottom)
        return NormalizedBox(
            left = (crop.left + box.left * crop.width) / frameWidth,
            top = (crop.top + box.top * crop.height) / frameHeight,
            right = (crop.left + box.right * crop.width) / frameWidth,
            bottom = (crop.top + box.bottom * crop.height) / frameHeight
        )
    }

    /** Maps a detector box normalized to the cropped arena back to the full frame. */
    fun toFrameBox(box: NormalizedBox, arena: NormalizedArenaRect): NormalizedBox {
        require(box.left.isFinite() && box.top.isFinite() && box.right.isFinite() && box.bottom.isFinite())
        require(box.left >= 0f && box.top >= 0f && box.right <= 1f && box.bottom <= 1f)
        require(box.left <= box.right && box.top <= box.bottom)
        val width = arena.right - arena.left
        val height = arena.bottom - arena.top
        return NormalizedBox(
            left = arena.left + box.left * width,
            top = arena.top + box.top * height,
            right = arena.left + box.right * width,
            bottom = arena.top + box.bottom * height
        )
    }
}
