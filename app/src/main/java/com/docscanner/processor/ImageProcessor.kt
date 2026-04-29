package com.docscanner.processor

import android.graphics.*
import kotlin.math.*

object ImageProcessor {

    enum class Filter {
        ORIGINAL, GRAYSCALE, BLACK_WHITE, ENHANCED
    }

    /**
     * Main document processing pipeline:
     * 1. Detect document edges
     * 2. Apply perspective correction / crop
     * 3. Auto-enhance sharpness
     */
    fun processDocument(bitmap: Bitmap): Bitmap {
        val corners = DocumentDetector.detectDocument(bitmap)
        return if (corners != null) {
            val warped = perspectiveCorrect(bitmap, corners)
            autoEnhance(warped)
        } else {
            // Fallback: just auto-enhance without crop
            autoEnhance(bitmap)
        }
    }

    /**
     * Perspective-correct the document using 4-point transform.
     * Maps the detected quadrilateral to a rectangle.
     */
    fun perspectiveCorrect(src: Bitmap, corners: Array<android.graphics.PointF>): Bitmap {
        // Determine output dimensions
        val tl = corners[0]; val tr = corners[1]
        val br = corners[2]; val bl = corners[3]

        val widthTop = distance(tl, tr)
        val widthBottom = distance(bl, br)
        val maxWidth = maxOf(widthTop, widthBottom).toInt().coerceIn(1, 4096)

        val heightLeft = distance(tl, bl)
        val heightRight = distance(tr, br)
        val maxHeight = maxOf(heightLeft, heightRight).toInt().coerceIn(1, 4096)

        val dst = Bitmap.createBitmap(maxWidth, maxHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(dst)
        canvas.drawColor(Color.WHITE)

        // Use Matrix for approximate perspective (Android doesn't have full perspective matrix in Canvas)
        // For production, use OpenCV or RenderScript. Here we do a bilinear quad-to-rect mapping.
        val srcPixels = IntArray(src.width * src.height)
        src.getPixels(srcPixels, 0, src.width, 0, 0, src.width, src.height)
        val dstPixels = IntArray(maxWidth * maxHeight)

        for (y in 0 until maxHeight) {
            val t = y.toFloat() / maxHeight
            for (x in 0 until maxWidth) {
                val s = x.toFloat() / maxWidth
                // Bilinear interpolation in source space
                val srcX = (1 - t) * ((1 - s) * tl.x + s * tr.x) + t * ((1 - s) * bl.x + s * br.x)
                val srcY = (1 - t) * ((1 - s) * tl.y + s * tr.y) + t * ((1 - s) * bl.y + s * br.y)
                val px = srcX.toInt().coerceIn(0, src.width - 1)
                val py = srcY.toInt().coerceIn(0, src.height - 1)
                dstPixels[y * maxWidth + x] = srcPixels[py * src.width + px]
            }
        }

        dst.setPixels(dstPixels, 0, maxWidth, 0, 0, maxWidth, maxHeight)
        return dst
    }

    /**
     * Auto-enhance: increase contrast and sharpness for scanned documents.
     */
    fun autoEnhance(bitmap: Bitmap): Bitmap {
        return applySharpen(applyContrastBrightness(bitmap, contrast = 1.2f, brightness = 10f))
    }

    fun applyFilter(bitmap: Bitmap, filter: Filter, rotationDegrees: Float = 0f): Bitmap {
        val filtered = when (filter) {
            Filter.ORIGINAL -> bitmap
            Filter.GRAYSCALE -> toGrayscaleBitmap(bitmap)
            Filter.BLACK_WHITE -> toBinaryBitmap(bitmap, threshold = 128)
            Filter.ENHANCED -> autoEnhance(bitmap)
        }
        return if (rotationDegrees != 0f) rotateBitmap(filtered, rotationDegrees) else filtered
    }

    private fun toGrayscaleBitmap(src: Bitmap): Bitmap {
        val bmp = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint()
        val cm = ColorMatrix()
        cm.setSaturation(0f)
        paint.colorFilter = ColorMatrixColorFilter(cm)
        canvas.drawBitmap(src, 0f, 0f, paint)
        return bmp
    }

    private fun toBinaryBitmap(src: Bitmap, threshold: Int): Bitmap {
        val gray = toGrayscaleBitmap(src)
        val pixels = IntArray(gray.width * gray.height)
        gray.getPixels(pixels, 0, gray.width, 0, 0, gray.width, gray.height)
        for (i in pixels.indices) {
            val lum = (pixels[i] shr 16) and 0xFF
            val c = if (lum > threshold) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()
            pixels[i] = c
        }
        val out = Bitmap.createBitmap(gray.width, gray.height, Bitmap.Config.ARGB_8888)
        out.setPixels(pixels, 0, gray.width, 0, 0, gray.width, gray.height)
        return out
    }

    private fun applyContrastBrightness(src: Bitmap, contrast: Float, brightness: Float): Bitmap {
        val bmp = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val cm = ColorMatrix(floatArrayOf(
            contrast, 0f, 0f, 0f, brightness,
            0f, contrast, 0f, 0f, brightness,
            0f, 0f, contrast, 0f, brightness,
            0f, 0f, 0f, 1f, 0f
        ))
        val paint = Paint().apply { colorFilter = ColorMatrixColorFilter(cm) }
        canvas.drawBitmap(src, 0f, 0f, paint)
        return bmp
    }

    private fun applySharpen(src: Bitmap): Bitmap {
        val kernel = floatArrayOf(
            0f, -1f, 0f,
            -1f, 5f, -1f,
            0f, -1f, 0f
        )
        val width = src.width; val height = src.height
        val pixels = IntArray(width * height)
        src.getPixels(pixels, 0, width, 0, 0, width, height)
        val out = IntArray(width * height)

        for (y in 1 until height - 1) {
            for (x in 1 until width - 1) {
                var r = 0f; var g = 0f; var b = 0f
                for (ky in -1..1) for (kx in -1..1) {
                    val px = pixels[(y + ky) * width + (x + kx)]
                    val k = kernel[(ky + 1) * 3 + (kx + 1)]
                    r += ((px shr 16) and 0xFF) * k
                    g += ((px shr 8) and 0xFF) * k
                    b += (px and 0xFF) * k
                }
                out[y * width + x] = (0xFF shl 24) or
                        (r.toInt().coerceIn(0, 255) shl 16) or
                        (g.toInt().coerceIn(0, 255) shl 8) or
                        b.toInt().coerceIn(0, 255)
            }
        }
        val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        result.setPixels(out, 0, width, 0, 0, width, height)
        return result
    }

    private fun rotateBitmap(bitmap: Bitmap, degrees: Float): Bitmap {
        val matrix = Matrix().apply { postRotate(degrees) }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    private fun distance(a: android.graphics.PointF, b: android.graphics.PointF): Float {
        return sqrt((a.x - b.x).pow(2) + (a.y - b.y).pow(2))
    }
}
