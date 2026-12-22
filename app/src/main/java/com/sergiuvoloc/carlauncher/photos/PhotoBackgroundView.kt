package com.sergiuvoloc.carlauncher.photos

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import androidx.core.animation.doOnEnd

class PhotoBackgroundView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    var current: Bitmap? = null
        private set
    private var previous: Bitmap? = null
    private var progress = 1f
    private var animator: ValueAnimator? = null
    private val matrix = Matrix()
    private val photoPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val emptyPaint = Paint()

    val hasPhoto get() = current != null

    var dimPercent = 40
        set(value) {
            field = value
            invalidate()
        }

    fun show(bitmap: Bitmap, animate: Boolean = true) {
        animator?.cancel()
        previous = current
        current = bitmap
        if (!animate) {
            progress = 1f
            previous = null
            invalidate()
            return
        }
        progress = 0f
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1200
            addUpdateListener {
                progress = it.animatedValue as Float
                invalidate()
            }
            doOnEnd {
                progress = 1f
                previous = null
                invalidate()
            }
            start()
        }
    }

    fun clear() {
        animator?.cancel()
        current = null
        previous = null
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        emptyPaint.shader = LinearGradient(
            0f, 0f, w.toFloat(), h.toFloat(),
            Color.rgb(28, 38, 54), Color.rgb(8, 10, 16), Shader.TileMode.CLAMP,
        )
    }

    override fun onDraw(canvas: Canvas) {
        if (previous == null && (current == null || progress < 1f)) {
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), emptyPaint)
        }
        previous?.let { drawPhoto(canvas, it, 1f) }
        current?.let {
            drawPhoto(canvas, it, progress)
            canvas.drawColor(Color.argb(255 * dimPercent / 100, 0, 0, 0))
        }
    }

    private fun drawPhoto(canvas: Canvas, bitmap: Bitmap, alpha: Float) {
        val crop = CropMath.cover(bitmap.width, bitmap.height, width, height)
        matrix.setScale(crop.scale, crop.scale)
        matrix.postTranslate(crop.dx, crop.dy)
        photoPaint.alpha = (alpha * 255).toInt()
        canvas.drawBitmap(bitmap, matrix, photoPaint)
    }
}
