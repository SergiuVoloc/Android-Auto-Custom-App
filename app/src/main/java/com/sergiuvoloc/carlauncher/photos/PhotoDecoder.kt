package com.sergiuvoloc.carlauncher.photos

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.os.Build
import androidx.annotation.RequiresApi
import java.io.File
import java.io.IOException
import kotlin.math.ceil

object PhotoDecoder {

    /** Decodes no larger than needed to cover the view. Null if the file isn't a usable image. */
    fun decode(file: File, viewW: Int, viewH: Int): Bitmap? = try {
        if (Build.VERSION.SDK_INT >= 28) decodeModern(file, viewW, viewH)
        else decodeLegacy(file, viewW, viewH)
    } catch (_: IOException) {
        null
    } catch (_: OutOfMemoryError) {
        null
    }

    /** Longer side in pixels, or 0 if the file isn't a readable image. */
    fun longEdge(file: File): Int {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        return maxOf(bounds.outWidth, bounds.outHeight, 0)
    }

    @RequiresApi(28)
    private fun decodeModern(file: File, viewW: Int, viewH: Int): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
            val (w, h) = info.size.width to info.size.height
            val scale = CropMath.cover(w, h, viewW, viewH).scale
            if (scale < 1f) {
                decoder.setTargetSize(ceil(w * scale).toInt(), ceil(h * scale).toInt())
            }
        }

    private fun decodeLegacy(file: File, viewW: Int, viewH: Int): Bitmap? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, options)
        if (options.outWidth <= 0 || options.outHeight <= 0) return null
        val degrees = when (
            ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)
        ) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        val sideways = degrees == 90f || degrees == 270f
        val w = if (sideways) options.outHeight else options.outWidth
        val h = if (sideways) options.outWidth else options.outHeight
        val scale = CropMath.cover(w, h, viewW, viewH).scale
        var sample = 1
        while (scale * sample * 2 <= 1f) sample *= 2
        val bitmap = BitmapFactory.decodeFile(
            file.path, BitmapFactory.Options().apply { inSampleSize = sample }
        ) ?: return null
        if (degrees == 0f) return bitmap
        val rotate = Matrix().apply { postRotate(degrees) }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, rotate, true)
    }
}
