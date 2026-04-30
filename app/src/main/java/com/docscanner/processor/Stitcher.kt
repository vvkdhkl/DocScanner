package com.docscanner.processor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.util.Log
import kotlin.math.abs

object Stitcher {
    private const val TAG = "Stitcher"
    private const val MIN_OVERLAP_PX = 80
    private const val SAMPLE_STEP = 3
    private const val ROWS_TO_MATCH = 3

    /**
     * Stitches multiple bitmaps by finding overlapping regions.
     * Only appends the NEW part of each subsequent frame.
     */
    fun stitchVertically(bitmaps: List<Bitmap>): Bitmap {
        if (bitmaps.isEmpty()) throw IllegalArgumentException("No bitmaps to stitch")
        if (bitmaps.size == 1) return bitmaps[0]

        var composite = bitmaps[0].copy(Bitmap.Config.ARGB_8888, true)

        for (i in 1 until bitmaps.size) {
            composite = mergeWithOverlap(composite, bitmaps[i])
        }

        return composite
    }

    private fun mergeWithOverlap(topBmp: Bitmap, bottomBmp: Bitmap): Bitmap {
        val overlapY = findVerticalOverlap(topBmp, bottomBmp)
        
        if (overlapY == -1) {
            Log.d(TAG, "No overlap found, appending vertically")
            val result = Bitmap.createBitmap(topBmp.width, topBmp.height + bottomBmp.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(result)
            canvas.drawBitmap(topBmp, 0f, 0f, null)
            canvas.drawBitmap(bottomBmp, 0f, topBmp.height.toFloat(), null)
            return result
        }

        // Calculate how much of bottomBmp is actually NEW (below the overlap)
        // OverlapY is the Y coordinate in topBmp where bottomBmp's top matches.
        val overlappingHeightInTop = topBmp.height - overlapY
        val newContentHeight = bottomBmp.height - overlappingHeightInTop
        
        if (newContentHeight <= 0) {
            Log.d(TAG, "No new content in frame, skipping")
            return topBmp
        }

        Log.d(TAG, "Adding $newContentHeight px of new content at composite Y=$overlapY")
        
        val result = Bitmap.createBitmap(topBmp.width, topBmp.height + newContentHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        
        canvas.drawBitmap(topBmp, 0f, 0f, null)
        
        // Draw only the portion of bottomBmp that is NOT overlapping
        val srcRect = android.graphics.Rect(0, overlappingHeightInTop, bottomBmp.width, bottomBmp.height)
        val dstRect = android.graphics.Rect(0, topBmp.height, topBmp.width, topBmp.height + newContentHeight)
        
        canvas.drawBitmap(bottomBmp, srcRect, dstRect, null)
        
        return result
    }

    private fun findVerticalOverlap(top: Bitmap, bottom: Bitmap): Int {
        val w = minOf(top.width, bottom.width)
        val hTop = top.height
        
        // Look for bottom's top rows in the lower part of top image
        val startSearchY = (hTop * 0.4).toInt()
        
        var bestY = -1
        var minDiff = Long.MAX_VALUE
        
        val signature = Array(ROWS_TO_MATCH) { i ->
            val row = IntArray(w)
            bottom.getPixels(row, 0, w, 0, i * 5, w, 1)
            row
        }
        
        for (y in startSearchY until hTop - MIN_OVERLAP_PX) {
            var totalDiff = 0L
            for (i in 0 until ROWS_TO_MATCH) {
                val checkY = y + i * 5
                if (checkY >= hTop) break
                
                val topRow = IntArray(w)
                top.getPixels(topRow, 0, w, 0, checkY, w, 1)
                totalDiff += calculateRowDifference(topRow, signature[i])
            }
            
            if (totalDiff < minDiff) {
                minDiff = totalDiff
                bestY = y
            }
        }
        
        val threshold = w.toLong() * ROWS_TO_MATCH * 45L 
        return if (minDiff < threshold) bestY else -1
    }

    private fun calculateRowDifference(row1: IntArray, row2: IntArray): Long {
        var diff = 0L
        for (i in row1.indices step SAMPLE_STEP) {
            val p1 = row1[i]
            val p2 = row2[i]
            diff += abs(Color.red(p1) - Color.red(p2)) +
                    abs(Color.green(p1) - Color.green(p2)) +
                    abs(Color.blue(p1) - Color.blue(p2))
        }
        return diff
    }
}
