package com.docscanner.views

import android.content.Context
import android.graphics.*
import android.util.AttributeSet
import android.view.View

class DocumentOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private var corners: Array<PointF>? = null
    private var sourceWidth: Int = 0
    private var sourceHeight: Int = 0

    private val cornerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#4CAF50")
        style = Paint.Style.FILL
        strokeWidth = 4f
    }

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CC4CAF50")
        style = Paint.Style.STROKE
        strokeWidth = 3f
        pathEffect = DashPathEffect(floatArrayOf(20f, 10f), 0f)
    }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#334CAF50")
        style = Paint.Style.FILL
    }

    private val animPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FF4CAF50")
        style = Paint.Style.STROKE
        strokeWidth = 5f
    }

    private val cornerRadius = 20f

    fun setCorners(corners: Array<PointF>, srcWidth: Int, srcHeight: Int) {
        this.corners = corners
        this.sourceWidth = srcWidth
        this.sourceHeight = srcHeight
        invalidate()
    }

    fun clearOverlay() {
        corners = null
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val pts = corners ?: return
        if (sourceWidth == 0 || sourceHeight == 0) return

        // Scale corners from source image space to view space
        val scaleX = width.toFloat() / sourceWidth
        val scaleY = height.toFloat() / sourceHeight

        val scaled = pts.map { PointF(it.x * scaleX, it.y * scaleY) }

        // Draw filled quadrilateral
        val path = Path().apply {
            moveTo(scaled[0].x, scaled[0].y)
            lineTo(scaled[1].x, scaled[1].y)
            lineTo(scaled[2].x, scaled[2].y)
            lineTo(scaled[3].x, scaled[3].y)
            close()
        }
        canvas.drawPath(path, fillPaint)
        canvas.drawPath(path, linePaint)

        // Draw corner handles
        scaled.forEach { pt ->
            canvas.drawCircle(pt.x, pt.y, cornerRadius, cornerPaint)
        }

        // Draw corner bracket markers
        drawCornerBracket(canvas, scaled[0], 1f, 1f)    // TL
        drawCornerBracket(canvas, scaled[1], -1f, 1f)   // TR
        drawCornerBracket(canvas, scaled[2], -1f, -1f)  // BR
        drawCornerBracket(canvas, scaled[3], 1f, -1f)   // BL
    }

    private fun drawCornerBracket(canvas: Canvas, pt: PointF, dx: Float, dy: Float) {
        val len = 40f
        val paint = animPaint
        canvas.drawLine(pt.x, pt.y, pt.x + dx * len, pt.y, paint)
        canvas.drawLine(pt.x, pt.y, pt.x, pt.y + dy * len, paint)
    }
}
