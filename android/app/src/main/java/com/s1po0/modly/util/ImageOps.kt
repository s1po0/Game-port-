package com.s1po0.modly.util

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import kotlin.math.max
import kotlin.math.min

/**
 * On-device image preparation ops for Image Studio (the Android counterparts
 * of the desktop Image Studio page). All functions return new bitmaps; the
 * simple near-white background replacement is a threshold, not AI matting —
 * use the desktop Image Studio / backend ops for true background removal.
 */
object ImageOps {

    private fun transform(bmp: Bitmap, matrix: Matrix): Bitmap {
        return Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, matrix, true)
    }

    fun rotate90(bmp: Bitmap): Bitmap {
        val m = Matrix().apply { postRotate(90f) }
        return transform(bmp, m)
    }

    fun flipH(bmp: Bitmap): Bitmap {
        val m = Matrix().apply { postScale(-1f, 1f, bmp.width / 2f, 0f) }
        return transform(bmp, m)
    }

    fun flipV(bmp: Bitmap): Bitmap {
        val m = Matrix().apply { postScale(1f, -1f, 0f, bmp.height / 2f) }
        return transform(bmp, m)
    }

    /** Centre-crop to widthRatio:heightRatio (e.g. 1:1, 4:5, 16:9). */
    fun centerCrop(bmp: Bitmap, ratioW: Float, ratioH: Float): Bitmap {
        val targetRatio = ratioW / ratioH
        val current = bmp.width.toFloat() / bmp.height.toFloat()
        var cropW = bmp.width; var cropH = bmp.height
        if (current > targetRatio) cropW = (bmp.height * targetRatio).toInt()
        else cropH = (bmp.width / targetRatio).toInt()
        cropW = min(cropW, bmp.width).coerceAtLeast(1)
        cropH = min(cropH, bmp.height).coerceAtLeast(1)
        val x = (bmp.width - cropW) / 2
        val y = (bmp.height - cropH) / 2
        if (cropW == bmp.width && cropH == bmp.height) return bmp
        return Bitmap.createBitmap(bmp, x, y, cropW, cropH)
    }

    private fun applyColorMatrix(bmp: Bitmap, cm: ColorMatrix): Bitmap {
        val out = Bitmap.createBitmap(bmp.width, bmp.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(android.graphics.Color.WHITE)
        val paint = Paint().apply { colorFilter = ColorMatrixColorFilter(cm) }
        canvas.drawBitmap(bmp, 0f, 0f, paint)
        return out
    }

    fun adjustBrightnessContrast(bmp: Bitmap, brightness: Float, contrast: Float): Bitmap {
        // brightness: -80..80 applied additively; contrast: 1.0 = unchanged.
        val t = (1f - contrast) / 2f * 255f + brightness
        val cm = ColorMatrix(
            floatArrayOf(
                contrast, 0f, 0f, 0f, t,
                0f, contrast, 0f, 0f, t,
                0f, 0f, contrast, 0f, t,
                0f, 0f, 0f, 1f, 0f,
            ),
        )
        return applyColorMatrix(bmp, cm)
    }

    fun grayscale(bmp: Bitmap): Bitmap = applyColorMatrix(bmp, ColorMatrix().apply { setSaturation(0f) })

    fun invert(bmp: Bitmap): Bitmap {
        val cm = ColorMatrix(
            floatArrayOf(
                -1f, 0f, 0f, 0f, 255f,
                0f, -1f, 0f, 0f, 255f,
                0f, 0f, -1f, 0f, 255f,
                0f, 0f, 0f, 1f, 0f,
            ),
        )
        return applyColorMatrix(bmp, cm)
    }

    /** Replace near-white pixels with white (or transparent). Simple threshold. */
    fun backgroundTo(bmp: Bitmap, toTransparent: Boolean, threshold: Int = 235): Bitmap {
        val w = bmp.width; val h = bmp.height
        val pixels = IntArray(w * h)
        bmp.getPixels(pixels, 0, w, 0, 0, w, h)
        for (i in pixels.indices) {
            val p = pixels[i]
            val r = android.graphics.Color.red(p)
            val g = android.graphics.Color.green(p)
            val b = android.graphics.Color.blue(p)
            if (r >= threshold && g >= threshold && b >= threshold) {
                pixels[i] = if (toTransparent) android.graphics.Color.TRANSPARENT
                else android.graphics.Color.WHITE
            }
        }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(pixels, 0, w, 0, 0, w, h)
        return out
    }

    /** Luminance (0..1) grid for the relief generator, at most [maxDim] longest side. */
    fun luminanceGrid(bmp: Bitmap, maxDim: Int = 110): Pair<FloatArray, Pair<Int, Int>> {
        var w = bmp.width; var h = bmp.height
        val longest = max(w, h)
        if (longest > maxDim) {
            val s = maxDim.toFloat() / longest.toFloat()
            w = (w * s).toInt().coerceAtLeast(2)
            h = (h * s).toInt().coerceAtLeast(2)
        }
        val scaled = if (w == bmp.width && h == bmp.height) bmp else Bitmap.createScaledBitmap(bmp, w, h, true)
        val pixels = IntArray(w * h)
        scaled.getPixels(pixels, 0, w, 0, 0, w, h)
        val lum = FloatArray(w * h)
        for (i in pixels.indices) {
            val p = pixels[i]
            val r = android.graphics.Color.red(p) / 255f
            val g = android.graphics.Color.green(p) / 255f
            val b = android.graphics.Color.blue(p) / 255f
            // Transparent pixels count as background (low).
            val a = android.graphics.Color.alpha(p) / 255f
            lum[i] = (0.2126f * r + 0.7152f * g + 0.0722f * b) * a
        }
        if (scaled !== bmp) scaled.recycle()
        return lum to (w to h)
    }
}
