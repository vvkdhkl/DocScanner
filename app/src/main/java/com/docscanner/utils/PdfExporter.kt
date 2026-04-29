package com.docscanner.utils

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import java.io.File
import java.io.FileOutputStream

object PdfExporter {

    fun exportToPdf(context: Context, pages: List<Bitmap>, name: String): File? {
        return try {
            val pdfDocument = PdfDocument()

            pages.forEachIndexed { index, bitmap ->
                // A4 at 72dpi: 595 x 842
                val pageWidth = 595
                val pageHeight = 842

                val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, index + 1).create()
                val page = pdfDocument.startPage(pageInfo)

                val canvas: Canvas = page.canvas
                val paint = Paint(Paint.ANTI_ALIAS_FLAG)

                // Scale bitmap to fit page with margins
                val margin = 20f
                val availW = pageWidth - margin * 2
                val availH = pageHeight - margin * 2
                val scale = minOf(availW / bitmap.width, availH / bitmap.height)
                val drawW = bitmap.width * scale
                val drawH = bitmap.height * scale
                val left = margin + (availW - drawW) / 2
                val top = margin + (availH - drawH) / 2

                canvas.drawBitmap(
                    Bitmap.createScaledBitmap(bitmap, drawW.toInt(), drawH.toInt(), true),
                    left, top, paint
                )

                pdfDocument.finishPage(page)
            }

            val dir = File(context.getExternalFilesDir(null), "DocScanner/PDFs")
            dir.mkdirs()
            val file = File(dir, "${name}_${System.currentTimeMillis()}.pdf")
            FileOutputStream(file).use { pdfDocument.writeTo(it) }
            pdfDocument.close()
            file
        } catch (e: Exception) {
            null
        }
    }
}
