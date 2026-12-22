package com.sergiuvoloc.carlauncher.photos

/** Placement of an image that covers a view: one scale for both axes, overflow cropped. */
data class Crop(val scale: Float, val dx: Float, val dy: Float)

object CropMath {
    /** Portrait photos lose a lot of height; keep more of the top, where faces usually are. */
    private const val PORTRAIT_BIAS = 0.35f

    fun cover(imageW: Int, imageH: Int, viewW: Int, viewH: Int): Crop {
        val scale = maxOf(viewW.toFloat() / imageW, viewH.toFloat() / imageH)
        val bias = if (imageH > imageW) PORTRAIT_BIAS else 0.5f
        return Crop(scale, (viewW - imageW * scale) * 0.5f, (viewH - imageH * scale) * bias)
    }
}
