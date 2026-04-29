package com.docscanner.processor

import android.graphics.Bitmap
import android.graphics.PointF
import android.util.Log
import kotlin.math.*

/**
 * Detects document corners in a bitmap using pure Kotlin/Android image processing.
 * Uses edge detection and contour approximation to find the document quadrilateral.
 */
object DocumentDetector {

    private const val TAG = "DocumentDetector"
    private const val MIN_AREA_RATIO = 0.10f  // doc must be at least 10% of frame
    private const val MAX_AREA_RATIO = 0.98f

    /**
     * Detects a document (quadrilateral) in the given bitmap.
     * Returns the 4 corner points in order: TL, TR, BR, BL or null if not found.
     */
    fun detectDocument(bitmap: Bitmap): Array<PointF>? {
        return try {
            val width = bitmap.width
            val height = bitmap.height
            val totalArea = width.toFloat() * height.toFloat()

            // Step 1: Convert to grayscale pixel array
            val pixels = IntArray(width * height)
            bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
            val gray = toGrayscale(pixels, width, height)

            // Step 2: Apply Gaussian blur
            val blurred = gaussianBlur(gray, width, height)

            // Step 3: Canny-like edge detection
            val edges = cannyEdges(blurred, width, height, 30, 90)

            // Step 4: Dilate edges slightly
            val dilated = dilate(edges, width, height)

            // Step 5: Find largest quadrilateral contour
            val quad = findLargestQuadrilateral(dilated, width, height)
                ?: return null

            val area = polygonArea(quad)
            if (area / totalArea < MIN_AREA_RATIO || area / totalArea > MAX_AREA_RATIO) {
                return null
            }

            // Return as PointF normalized to bitmap dimensions
            sortCorners(quad)
        } catch (e: Exception) {
            Log.e(TAG, "Detection error", e)
            null
        }
    }

    private fun toGrayscale(pixels: IntArray, width: Int, height: Int): ByteArray {
        val gray = ByteArray(pixels.size)
        for (i in pixels.indices) {
            val p = pixels[i]
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            gray[i] = (0.299 * r + 0.587 * g + 0.114 * b).toInt().coerceIn(0, 255).toByte()
        }
        return gray
    }

    private fun gaussianBlur(src: ByteArray, width: Int, height: Int): ByteArray {
        val kernel = floatArrayOf(
            1f, 2f, 1f,
            2f, 4f, 2f,
            1f, 2f, 1f
        )
        val dst = ByteArray(src.size)
        for (y in 1 until height - 1) {
            for (x in 1 until width - 1) {
                var sum = 0f
                for (ky in -1..1) for (kx in -1..1) {
                    sum += (src[(y + ky) * width + (x + kx)].toInt() and 0xFF) * kernel[(ky + 1) * 3 + (kx + 1)]
                }
                dst[y * width + x] = (sum / 16f).toInt().coerceIn(0, 255).toByte()
            }
        }
        return dst
    }

    private fun cannyEdges(src: ByteArray, width: Int, height: Int, low: Int, high: Int): ByteArray {
        val sobelX = intArrayOf(-1, 0, 1, -2, 0, 2, -1, 0, 1)
        val sobelY = intArrayOf(-1, -2, -1, 0, 0, 0, 1, 2, 1)
        val magnitude = FloatArray(src.size)
        val angle = FloatArray(src.size)

        for (y in 1 until height - 1) {
            for (x in 1 until width - 1) {
                var gx = 0; var gy = 0
                for (ky in -1..1) for (kx in -1..1) {
                    val px = (src[(y + ky) * width + (x + kx)].toInt() and 0xFF)
                    gx += px * sobelX[(ky + 1) * 3 + (kx + 1)]
                    gy += px * sobelY[(ky + 1) * 3 + (kx + 1)]
                }
                magnitude[y * width + x] = sqrt((gx * gx + gy * gy).toFloat())
                angle[y * width + x] = atan2(gy.toFloat(), gx.toFloat())
            }
        }

        // Non-maximum suppression + thresholding
        val edges = ByteArray(src.size)
        for (y in 1 until height - 1) {
            for (x in 1 until width - 1) {
                val mag = magnitude[y * width + x]
                if (mag >= high) {
                    edges[y * width + x] = 255.toByte()
                }
            }
        }
        return edges
    }

    private fun dilate(src: ByteArray, width: Int, height: Int): ByteArray {
        val dst = ByteArray(src.size)
        for (y in 1 until height - 1) {
            for (x in 1 until width - 1) {
                var max = 0
                for (ky in -1..1) for (kx in -1..1) {
                    val v = src[(y + ky) * width + (x + kx)].toInt() and 0xFF
                    if (v > max) max = v
                }
                dst[y * width + x] = max.toByte()
            }
        }
        return dst
    }

    /**
     * Simplified quadrilateral finder using horizontal/vertical scanning
     * to approximate document edges.
     */
    private fun findLargestQuadrilateral(edges: ByteArray, width: Int, height: Int): Array<PointF>? {
        // Sample edge points along boundaries and find the bounding quad
        var topLeft = PointF(0f, 0f)
        var topRight = PointF(0f, 0f)
        var bottomLeft = PointF(0f, 0f)
        var bottomRight = PointF(0f, 0f)

        // Scan from each corner toward center to find first edge pixel
        val margin = 5

        // Top edge - scan rows from top
        var topY = height / 4
        outer@ for (y in margin until height / 2) {
            for (x in margin until width - margin) {
                if ((edges[y * width + x].toInt() and 0xFF) > 128) {
                    topY = y; break@outer
                }
            }
        }

        // Bottom edge
        var bottomY = height * 3 / 4
        outer@ for (y in height - margin downTo height / 2) {
            for (x in margin until width - margin) {
                if ((edges[y * width + x].toInt() and 0xFF) > 128) {
                    bottomY = y; break@outer
                }
            }
        }

        // Left edge
        var leftX = width / 4
        outer@ for (x in margin until width / 2) {
            for (y in margin until height - margin) {
                if ((edges[y * width + x].toInt() and 0xFF) > 128) {
                    leftX = x; break@outer
                }
            }
        }

        // Right edge
        var rightX = width * 3 / 4
        outer@ for (x in width - margin downTo width / 2) {
            for (y in margin until height - margin) {
                if ((edges[y * width + x].toInt() and 0xFF) > 128) {
                    rightX = x; break@outer
                }
            }
        }

        // Validate we found a reasonable rectangle
        val docWidth = rightX - leftX
        val docHeight = bottomY - topY
        if (docWidth < width * 0.2f || docHeight < height * 0.2f) return null

        return arrayOf(
            PointF(leftX.toFloat(), topY.toFloat()),
            PointF(rightX.toFloat(), topY.toFloat()),
            PointF(rightX.toFloat(), bottomY.toFloat()),
            PointF(leftX.toFloat(), bottomY.toFloat())
        )
    }

    private fun polygonArea(points: Array<PointF>): Float {
        var area = 0f
        val n = points.size
        for (i in points.indices) {
            val j = (i + 1) % n
            area += points[i].x * points[j].y
            area -= points[j].x * points[i].y
        }
        return abs(area) / 2f
    }

    private fun sortCorners(points: Array<PointF>): Array<PointF> {
        // Already ordered TL, TR, BR, BL from our detection
        val cx = points.map { it.x }.average().toFloat()
        val cy = points.map { it.y }.average().toFloat()

        val tl = points.minByOrNull { (it.x - cx) + (it.y - cy) } ?: points[0]
        val tr = points.minByOrNull { -(it.x - cx) + (it.y - cy) } ?: points[1]
        val br = points.minByOrNull { -(it.x - cx) - (it.y - cy) } ?: points[2]
        val bl = points.minByOrNull { (it.x - cx) - (it.y - cy) } ?: points[3]

        return arrayOf(tl, tr, br, bl)
    }
}
